package com.ggpay.request;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Validates and stores form submissions coming from the website. */
@Service
public class ServiceRequestService {

    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]{1,40}");
    private static final Pattern FORM = Pattern.compile("[a-z0-9-]{1,60}");
    private static final Pattern MOBILE = Pattern.compile("[6-9][0-9]{9}");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    private static final int MAX_FIELDS = 40;
    private static final int MAX_VALUE = 1000;
    /** Field names that describe what the customer wants, in order of preference. */
    private static final List<String> SERVICE_FIELDS = List.of(
            "service", "type", "device", "collection", "billtype", "operator", "issuer", "package", "accounttype");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyMMdd");

    private final ServiceRequestRepository repository;
    private final SecureRandom random = new SecureRandom();

    public ServiceRequestService(ServiceRequestRepository repository) {
        this.repository = repository;
    }

    /** Thrown when the submitted data is not acceptable; the message is shown to the visitor. */
    public static class InvalidRequestException extends RuntimeException {
        public InvalidRequestException(String message) {
            super(message);
        }
    }

    @Transactional
    public ServiceRequest create(String form, String page, Map<String, String> fields) {
        if (form == null || !FORM.matcher(form).matches()) {
            throw new InvalidRequestException("Unknown form.");
        }
        if (fields.size() > MAX_FIELDS) {
            throw new InvalidRequestException("Too many fields.");
        }

        StringBuilder details = new StringBuilder();
        for (Map.Entry<String, String> e : fields.entrySet()) {
            String key = e.getKey();
            String value = e.getValue() == null ? "" : e.getValue().trim();
            if (!KEY.matcher(key).matches() || key.startsWith("_")) {
                continue;
            }
            if (value.length() > MAX_VALUE) {
                throw new InvalidRequestException("Please shorten the text in \"" + key + "\".");
            }
            if (!value.isEmpty()) {
                details.append(key).append(": ").append(value).append('\n');
            }
        }

        String mobile = clean(fields.get("mobile"));
        String email = clean(fields.get("email"));
        if (mobile != null && !MOBILE.matcher(mobile).matches()) {
            throw new InvalidRequestException("Please enter a valid 10-digit mobile number.");
        }
        if (email != null && !EMAIL.matcher(email).matches()) {
            throw new InvalidRequestException("Please enter a valid email address.");
        }
        if (mobile == null && email == null) {
            throw new InvalidRequestException("Please enter your mobile number or email so we can contact you.");
        }

        ServiceRequest request = new ServiceRequest();
        request.setReference(newReference());
        request.setForm(form);
        request.setPage(limit(page, 120));
        request.setName(limit(clean(fields.get("name")), 120));
        request.setMobile(mobile);
        request.setEmail(limit(email, 160));
        request.setService(limit(SERVICE_FIELDS.stream().map(fields::get).map(ServiceRequestService::clean)
                .filter(v -> v != null).findFirst().orElse(label(form)), 160));
        request.setDetails(limit(details.toString(), 8000));
        return repository.save(request);
    }

    private String newReference() {
        String prefix = "GG" + LocalDate.now().format(DAY);
        String ref;
        do {
            ref = prefix + String.format("%05d", random.nextInt(100_000));
        } while (repository.existsByReference(ref));
        return ref;
    }

    /** "form-train" -> "Train", "partner-join" -> "Partner join". */
    private static String label(String form) {
        String s = form.replaceFirst("^form-", "").replace('-', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        return v.isEmpty() ? null : v;
    }

    private static String limit(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
