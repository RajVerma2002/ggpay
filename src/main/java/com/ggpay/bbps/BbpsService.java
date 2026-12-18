package com.ggpay.bbps;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ggpay.Codes;
import com.ggpay.ProblemException;
import com.ggpay.bbps.BbpsPayment.Status;
import com.ggpay.member.Member;
import com.ggpay.member.Role;
import com.ggpay.wallet.WalletService;

/**
 * Bill payment through Eko BBPS.
 * A retailer gets the customer's bill, collects the money and pays from the retailer's GGPAY wallet.
 * A website visitor can only send a request, which the admin pays. Both use our one Eko wallet in the end.
 */
@Service
public class BbpsService {

    public record Category(int id, String name) {}

    public record Biller(int id, String name) {}

    public record Option(String value, String label) {}

    /** One input the biller needs. Options are filled only when the customer must choose from a list. */
    public record Field(String name, String label, String regex, String error, List<Option> options) {}

    public record BillForm(String billerName, boolean fetchBill, List<Field> fields) {}

    public record BillRequest(int category, int billerId, String name, String mobile, BigDecimal amount,
                              Map<String, String> fields) {}

    public record BillView(String reference, String billerName, BigDecimal amount, String nameOnBill, String dueDate) {}

    private record Bill(BigDecimal amount, String name, String dueDate) {}

    private record Cached(Object value, Instant expires) {}

    private static final Logger log = LoggerFactory.getLogger(BbpsService.class);

    private static final String BBPS = "/customer/payment/bbps";
    private static final String TRY_LATER = "Bill payment is not available right now. Please try again in a few minutes.";
    private static final int BILL_FETCHED = 1052;
    private static final int EKO_WALLET_EMPTY = 347;
    /** UPPCL needs a district code that Eko does not include in the biller's field list. */
    private static final int UPPCL = 190;
    private static final Duration CACHE_TIME = Duration.ofHours(6);
    /** Longer than a payment can take: reading the bill (at most 60 seconds) and paying it (70 seconds). */
    private static final Duration PAYMENT_TIME = Duration.ofMinutes(3);

    /** Eko accepts only letters in the customer name. */
    private static final Pattern NAME = Pattern.compile("[A-Za-z][A-Za-z ]{1,59}");
    private static final Pattern MOBILE = Pattern.compile("[6-9][0-9]{9}");
    private static final Pattern CHOICES = Pattern.compile("\\^?\\(?([\\w ]+(?:\\|[\\w ]+)+)\\)?\\$?");
    private static final int MAX_VALUE = 100;
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("200000");
    /** Fields the form always asks for, so the biller's own copy is not shown again. */
    private static final Set<String> COMMON_FIELDS = Set.of("confirmation_mobile_no", "sender_name");

    private final EkoProperties eko;
    private final EkoClient client;
    private final BbpsPaymentRepository repository;
    private final WalletService wallet;
    private final TransactionTemplate transaction;
    private final ObjectMapper json;
    private final Set<Integer> hiddenCategories;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public BbpsService(EkoProperties eko, EkoClient client, BbpsPaymentRepository repository, WalletService wallet,
                       TransactionTemplate transaction, ObjectMapper json,
                       @Value("${ggpay.eko.hidden-categories:}") Set<Integer> hiddenCategories) {
        this.eko = eko;
        this.client = client;
        this.repository = repository;
        this.wallet = wallet;
        this.transaction = transaction;
        this.json = json;
        this.hiddenCategories = hiddenCategories;
    }

    // ---------- Lookups ----------

    public List<Category> categories() {
        return cached("categories", () -> {
            List<Category> list = new ArrayList<>();
            for (JsonNode c : list(BBPS + "/categories", Map.of())) {
                int id = c.path("operator_category_id").asInt();
                if (c.path("status").asText().equals("1") && !hiddenCategories.contains(id)) {
                    list.add(new Category(id, c.path("operator_category_name").asText().trim()));
                }
            }
            return list;
        });
    }

    public List<Biller> billers(int category) {
        if (categories().stream().noneMatch(c -> c.id() == category)) {
            throw new ProblemException("Please choose a bill type from the list.");
        }
        return cached("billers-" + category, () -> {
            List<Biller> list = new ArrayList<>();
            for (JsonNode b : list(BBPS + "/operators", Map.of("category", category))) {
                list.add(new Biller(b.path("operator_id").asInt(), b.path("name").asText().trim()));
            }
            return list;
        });
    }

    public BillForm form(int category, int billerId) {
        Biller biller = billers(category).stream().filter(b -> b.id() == billerId).findFirst()
                .orElseThrow(() -> new ProblemException("Please choose a biller from the list."));
        return cached("form-" + billerId, () -> {
            JsonNode info = ask(BBPS + "/operator/" + billerId + "/parameters", Map.of()).path("param_attributes");
            List<Field> fields = new ArrayList<>();
            for (JsonNode f : info.path("list_elements")) {
                String name = f.path("param_name").asText();
                if (!COMMON_FIELDS.contains(name)) {
                    String regex = f.path("regex").asText("");
                    fields.add(new Field(name, f.path("param_label").asText(name).trim(), regex,
                            f.path("error_message").asText("Please check this field."),
                            f.path("param_type").asText().equals("List") ? choices(regex) : List.of()));
                }
            }
            if (fields.isEmpty()) {
                throw new ProblemException(TRY_LATER);
            }
            if (billerId == UPPCL && fields.stream().noneMatch(f -> f.name().equals("district_discome"))) {
                List<Option> districts = new ArrayList<>();
                for (JsonNode d : list(BBPS + "/operators/" + UPPCL + "/district-discome", Map.of())) {
                    districts.add(new Option(d.path("value").asText(), d.path("label").asText()));
                }
                fields.add(new Field("district_discome", "District", "", "Please choose your district.", districts));
            }
            // "fetchBill" here is the correct flag: "billFetchResponse" in the biller list is 0 even for
            // billers that do return a bill.
            return new BillForm(biller.name(), info.path("fetchBill").asInt() == 1, fields);
        });
    }

    // ---------- Get a bill ----------

    /** The member is the retailer serving the customer, or null for a website visitor. */
    public BillView createBill(BillRequest request, String ip, Member member) {
        if (member != null && eko.isLive() && member.getEkoUserCode() == null) {
            throw new ProblemException("Bill payment is not activated for your shop yet. Please contact support.");
        }
        BillForm form = form(request.category(), request.billerId());
        String name = request.name() == null ? "" : request.name().trim();
        String mobile = request.mobile() == null ? "" : request.mobile().trim();
        if (!NAME.matcher(name).matches()) {
            throw new ProblemException("Please enter your name using letters only.");
        }
        if (!MOBILE.matcher(mobile).matches()) {
            throw new ProblemException("Please enter a valid 10-digit mobile number.");
        }

        BbpsPayment payment = new BbpsPayment();
        payment.setReference(newReference());
        payment.setCategory(request.category());
        payment.setBillerId(request.billerId());
        payment.setBillerName(form.billerName());
        payment.setCustomerName(name);
        payment.setMobile(mobile);
        Map<String, String> fields = checkFields(form, request.fields());
        payment.setFields(writeFields(fields));
        Field account = form.fields().get(0);
        payment.setAccount(account.label(), fields.get(account.name()));
        if (member != null) {
            payment.setMember(member);
        }
        payment.setBillFetched(form.fetchBill());
        if (form.fetchBill()) {
            applyBill(payment, fetchBill(payment, payment.getReference(), ip));
        } else {
            payment.setAmount(checkAmount(request.amount()));
        }
        payment.record(Status.DRAFT, "Shown to customer");

        repository.deleteByStatusAndCreatedAtBefore(Status.DRAFT, LocalDateTime.now().minusDays(1));
        repository.save(payment);
        return new BillView(payment.getReference(), payment.getBillerName(), payment.getAmount(),
                member == null ? mask(payment.getNameOnBill()) : payment.getNameOnBill(), payment.getDueDate());
    }

    /** The website visitor asks us to pay this bill. */
    public void confirm(String reference) {
        // A repeated click on an already confirmed bill is fine.
        if (repository.confirm(reference, LocalDateTime.now()) == 0
                && !repository.existsByReferenceAndMemberIsNullAndStatusNot(reference, Status.DRAFT)) {
            throw new ProblemException("This bill has expired. Please get the bill again.");
        }
    }

    // ---------- Pay, check, cancel ----------

    /** The admin pays a website request. Returns the payment with its new status, which is not always SUCCESS. */
    public BbpsPayment payRequest(long id, BigDecimal confirmedAmount, String ip) {
        websiteRequest(id);
        return pay(id, confirmedAmount, ip, List.of(Status.REQUESTED, Status.FAILED), Status.REQUESTED);
    }

    /** A retailer pays the bill just shown to the customer. */
    public BbpsPayment payBill(Member retailer, String reference, BigDecimal confirmedAmount, String ip) {
        BbpsPayment payment = repository.findByReferenceAndMemberId(reference, retailer.getId())
                .orElseThrow(() -> new ProblemException("This bill has expired. Please get the bill again."));
        return pay(payment.getId(), confirmedAmount, ip, List.of(Status.DRAFT), Status.DRAFT);
    }

    /**
     * confirmedAmount is the amount shown on the page. When nothing was paid yet and the person can simply
     * try again, the payment goes back to the notPaid status.
     */
    private BbpsPayment pay(long id, BigDecimal confirmedAmount, String ip, List<Status> from, Status notPaid) {
        if (confirmedAmount == null
                || repository.startPayment(id, confirmedAmount, newReference(), from, LocalDateTime.now()) == 0) {
            throw new ProblemException("Not paid: this bill is already paid, being paid, or its amount has changed.");
        }
        BbpsPayment payment = find(id);
        payment.record(Status.PROCESSING, "Payment started");
        repository.save(payment);

        BigDecimal amount = payment.getAmount();
        if (payment.isBillFetched()) {
            // Eko rejects anything but the biller's current amount, so read the bill again first.
            Bill bill;
            try {
                bill = fetchBill(payment, payment.getClientRefId(), ip);
            } catch (RuntimeException e) {
                return save(payment, notPaid, "Not paid. " + (e instanceof ProblemException ? e.getMessage() : TRY_LATER));
            }
            amount = bill.amount();
            boolean changed = amount.compareTo(payment.getAmount()) != 0;
            applyBill(payment, bill);
            if (changed) {
                return save(payment, notPaid, "Not paid. The bill amount changed, please confirm the new amount.");
            }
        }
        if (payment.getMember() != null) {
            try {
                wallet.charge(payment.getMember().getId(), amount, payment.getClientRefId(),
                        payment.getBillerName() + " - " + payment.getAccount());
            } catch (ProblemException e) {
                return save(payment, notPaid, "Not paid. " + e.getMessage());
            }
        }

        Map<String, Object> params = billParams(payment, payment.getClientRefId(), ip);
        params.put("amount", amount);
        if (payment.getNameOnBill() != null) {
            params.put("utilitycustomername", payment.getNameOnBill());
        }
        try {
            return applyPaymentAnswer(payment, client.post(BBPS, params));
        } catch (EkoClient.RejectedException e) {
            return save(payment, Status.FAILED, e.getMessage());
        } catch (EkoClient.NoAnswerException e) {
            // The money may have moved. Only a status check may decide, never a second payment.
            log.error("BBPS payment {} has no confirmed result", payment.getReference(), e);
            return save(payment, Status.PENDING, "No answer from the payment network. Do not pay again: use Check status.");
        }
    }

    /** Asks Eko what happened to a payment whose result is not known. Retailers can check only their own. */
    public BbpsPayment checkStatus(long id, Member me) {
        BbpsPayment payment = find(id);
        if (me.getRole() != Role.ADMIN && (payment.getMember() == null || !payment.getMember().getId().equals(me.getId()))) {
            throw new ProblemException("This payment does not exist.");
        }
        boolean stuck = payment.getStatus() == Status.PROCESSING
                && payment.getUpdatedAt().isBefore(LocalDateTime.now().minus(PAYMENT_TIME));
        if (!stuck && payment.getStatus() != Status.PENDING && payment.getStatus() != Status.REFUND_PENDING) {
            throw new ProblemException("There is nothing to check for this payment right now.");
        }
        JsonNode answer;
        try {
            answer = client.get("/tools/reference/transaction", Map.of("client_ref_id", payment.getClientRefId()));
        } catch (EkoClient.RejectedException | EkoClient.NoAnswerException e) {
            log.warn("BBPS status check failed: {}", e.getMessage());
            throw new ProblemException("The payment network did not answer. Please try again in a few minutes.");
        }
        Status result = result(answer);
        if (answer.path("status").asInt() == 0 && result != null) {
            readTid(payment, answer);
            return save(payment, result, "Status check: " + answer.path("data").path("txstatus_desc").asText(result.name()));
        }
        // For an unknown reference Eko answers "not found" together with tx_status 1 (failed).
        // That does not prove the payment failed, so it stays open.
        return save(payment, payment.getStatus() == Status.PROCESSING ? Status.PENDING : payment.getStatus(),
                "No result for this payment yet (" + answer.path("message").asText("") + "). "
                        + "Do not pay again: if this stays for 30 minutes, contact support.");
    }

    /** The admin closes a payment as failed after Eko support confirmed it. A retailer gets the money back. */
    public BbpsPayment markFailed(long id) {
        BbpsPayment payment = find(id);
        if (payment.getStatus() != Status.PENDING) {
            throw new ProblemException("Only a pending payment can be marked as failed.");
        }
        return save(payment, Status.FAILED, "Marked as failed by the admin");
    }

    public void cancel(long id) {
        websiteRequest(id);
        if (repository.changeStatus(id, List.of(Status.REQUESTED, Status.FAILED), Status.CANCELLED,
                LocalDateTime.now()) == 0) {
            throw new ProblemException("Only a request that is not paid can be cancelled.");
        }
    }

    // ---------- Eko calls ----------

    private Bill fetchBill(BbpsPayment payment, String clientRefId, String ip) {
        JsonNode answer = ask(BBPS + "/bill", billParams(payment, clientRefId, ip));
        JsonNode data = answer.path("data");
        if (answer.path("status").asInt() != 0 || answer.path("response_type_id").asInt() != BILL_FETCHED) {
            String reason = data.path("reason").asText(answer.path("message").asText(""));
            throw new ProblemException("We could not get this bill. " + (reason.isBlank()
                    ? "Please check the details and try again." : reason));
        }
        BigDecimal amount;
        try {
            amount = new BigDecimal(data.path("amount").asText().trim());
        } catch (NumberFormatException e) {
            throw new ProblemException("The biller did not send a bill amount. Please try again later.");
        }
        if (amount.signum() <= 0) {
            throw new ProblemException("There is no bill due for this account right now.");
        }
        return new Bill(amount, text(data, "utilitycustomername"), date(text(data, "billDueDate")));
    }

    /** The biller's fields first, so they can never replace the ones we set. */
    private Map<String, Object> billParams(BbpsPayment payment, String clientRefId, String ip) {
        Map<String, Object> params = new LinkedHashMap<>(readFields(payment.getFields()));
        params.put("phone_operator_code", String.valueOf(payment.getBillerId()));
        params.put("category", payment.getCategory());
        params.put("sender_name", payment.getCustomerName());
        params.put("confirmation_mobile_no", payment.getMobile());
        params.put("client_ref_id", clientRefId);
        params.put("source_ip", ip);
        if (payment.getMember() != null && payment.getMember().getEkoUserCode() != null) {
            params.put("user_code", payment.getMember().getEkoUserCode());
        }
        return params;
    }

    /**
     * Saves the new status, but only when nobody else changed the payment meanwhile.
     * When the bill is certainly not paid, the retailer's money goes back in the same step.
     */
    private BbpsPayment save(BbpsPayment payment, Status status, String message) {
        Status before = payment.getStatus();
        payment.record(status, message);
        transaction.executeWithoutResult(t -> {
            if (repository.changeStatus(payment.getId(), List.of(before), status, payment.getUpdatedAt()) == 0) {
                throw new ProblemException("This payment was updated meanwhile. Please open the page again.");
            }
            repository.save(payment);
            if (payment.getMember() != null && (status == Status.FAILED || status == Status.REFUNDED)) {
                wallet.refund(payment.getMember().getId(), payment.getClientRefId());
            }
        });
        return payment;
    }

    private BbpsPayment applyPaymentAnswer(BbpsPayment payment, JsonNode answer) {
        readTid(payment, answer);
        Status result = result(answer);
        String message = answer.path("status").asInt() == EKO_WALLET_EMPTY
                ? "The company payment account is out of balance. Please contact support." : answer.path("message").asText("");
        if (answer.path("status").asInt() == 0) {
            return save(payment, result == null ? Status.PENDING : result, result == Status.SUCCESS ? "Bill paid" : message);
        }
        if (result == null || result == Status.FAILED) {
            return save(payment, Status.FAILED, message);
        }
        return save(payment, result == Status.SUCCESS ? Status.PENDING : result, message);
    }

    /** Eko's tx_status, or null when the answer has none. Unknown codes count as "not known yet". */
    private static Status result(JsonNode answer) {
        return switch (answer.path("data").path("tx_status").asText("")) {
            case "" -> null;
            case "0" -> Status.SUCCESS;
            case "1" -> Status.FAILED;
            case "3" -> Status.REFUND_PENDING;
            case "4" -> Status.REFUNDED;
            default -> Status.PENDING;
        };
    }

    private static void readTid(BbpsPayment payment, JsonNode answer) {
        String tid = text(answer.path("data"), "tid");
        if (tid != null) {
            payment.setTid(tid);
        }
    }

    private JsonNode list(String path, Map<String, ?> params) {
        JsonNode answer = ask(path, params);
        JsonNode list = answer.path("param_attributes").path("list_elements");
        if (answer.path("status").asInt() != 0 || !list.isArray()) {
            log.warn("Eko returned no list for {}: {}", path, answer.path("message").asText());
            throw new ProblemException(TRY_LATER);
        }
        return list;
    }

    /** A read-only call: any technical problem becomes a "try later" message. */
    private JsonNode ask(String path, Map<String, ?> params) {
        if (!eko.isEnabled()) {
            throw new ProblemException(TRY_LATER);
        }
        try {
            return client.get(path, params);
        } catch (EkoClient.RejectedException | EkoClient.NoAnswerException e) {
            log.warn("Eko lookup failed: {}", e.getMessage());
            throw new ProblemException(TRY_LATER);
        }
    }

    // ---------- Helpers ----------

    private static Map<String, String> checkFields(BillForm form, Map<String, String> input) {
        Map<String, String> values = new LinkedHashMap<>();
        for (Field field : form.fields()) {
            String value = input == null ? null : input.get(field.name());
            value = value == null ? "" : value.trim();
            boolean ok = !value.isEmpty() && value.length() <= MAX_VALUE;
            if (ok && !field.options().isEmpty()) {
                String chosen = value;
                ok = field.options().stream().anyMatch(o -> o.value().equals(chosen));
            } else if (ok && !field.regex().isBlank()) {
                ok = matches(field.regex(), value);
            }
            if (!ok) {
                throw new ProblemException(field.error());
            }
            values.put(field.name(), value);
        }
        return values;
    }

    private static boolean matches(String regex, String value) {
        try {
            return Pattern.compile(regex).matcher(value).matches();
        } catch (PatternSyntaxException e) {
            return true; // Eko checks the value again anyway
        }
    }

    /** "1|3" is a list of choices; a normal pattern such as "^[0-9]{8}$" is not. */
    private static List<Option> choices(String regex) {
        var m = CHOICES.matcher(regex);
        return !m.matches() ? List.of()
                : Arrays.stream(m.group(1).split("\\|")).map(v -> new Option(v, v)).toList();
    }

    private static BigDecimal checkAmount(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ONE) < 0 || amount.compareTo(MAX_AMOUNT) > 0
                || amount.stripTrailingZeros().scale() > 2) {
            throw new ProblemException("Please enter a valid amount.");
        }
        return amount;
    }

    private static void applyBill(BbpsPayment payment, Bill bill) {
        payment.setAmount(bill.amount());
        if (bill.name() != null) {
            payment.setNameOnBill(bill.name());
        }
        if (bill.dueDate() != null) {
            payment.setDueDate(bill.dueDate());
        }
    }

    /** Eko writes missing values as "" or "null". */
    private static String text(JsonNode node, String field) {
        String value = node.path(field).asText("").trim();
        return value.isEmpty() || value.equalsIgnoreCase("null") ? null : value;
    }

    private static String date(String value) {
        try {
            return value == null ? null : LocalDate.parse(value, DateTimeFormatter.BASIC_ISO_DATE)
                    .format(DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH));
        } catch (DateTimeParseException e) {
            return value;
        }
    }

    /** "Amit Kumar" -> "A*** K***": enough to recognise your own bill, not enough to look up strangers. */
    private static String mask(String name) {
        return name == null ? null : Arrays.stream(name.split("\\s+"))
                .map(word -> word.charAt(0) + "***").collect(Collectors.joining(" "));
    }

    /** "GB" + date + 10 random characters: 18 in total, Eko allows 20. */
    private static String newReference() {
        return "GB" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyMMdd")) + Codes.random(10);
    }

    private BbpsPayment find(long id) {
        return repository.findWithMemberById(id).orElseThrow(() -> new ProblemException("This payment does not exist."));
    }

    /** Payments of retailers use the retailer's own wallet, so the admin must not pay or cancel them. */
    private void websiteRequest(long id) {
        if (find(id).getMember() != null) {
            throw new ProblemException("This payment belongs to a retailer.");
        }
    }

    private String writeFields(Map<String, String> fields) {
        try {
            return json.writeValueAsString(fields);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, String> readFields(String fields) {
        try {
            return json.readValue(fields, new TypeReference<LinkedHashMap<String, String>>() {});
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Billers rarely change, so lists are kept for a few hours. Failures are not kept. */
    @SuppressWarnings("unchecked")
    private <T> T cached(String key, Supplier<T> loader) {
        Cached hit = cache.get(key);
        if (hit == null || hit.expires().isBefore(Instant.now())) {
            hit = new Cached(loader.get(), Instant.now().plus(CACHE_TIME));
            cache.put(key, hit);
        }
        return (T) hit.value();
    }
}
