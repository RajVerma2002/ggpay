package com.ggpay.bbps;

import static com.ggpay.bbps.FakeEko.ANSWERS;
import static com.ggpay.bbps.FakeEko.CALLS;
import static com.ggpay.bbps.FakeEko.FETCH;
import static com.ggpay.bbps.FakeEko.INQUIRY;
import static com.ggpay.bbps.FakeEko.NO_ANSWER;
import static com.ggpay.bbps.FakeEko.PAY;
import static com.ggpay.bbps.FakeEko.billOf;
import static com.ggpay.bbps.FakeEko.calls;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ggpay.bbps.BbpsPayment.Status;

/** Runs the whole bill payment flow against a small fake Eko server. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:bbps;DB_CLOSE_DELAY=-1",
        "ggpay.admin.password=test-password",
        "ggpay.mail.brevo-api-key=", // no real emails, even with a key in config/
        "ggpay.eko.developer-key=dev", "ggpay.eko.access-key=secret",
        "ggpay.eko.initiator-id=9000000000", "ggpay.eko.user-code=100"})
@AutoConfigureMockMvc
class BbpsTests {

    @Autowired MockMvc mvc;
    @Autowired BbpsPaymentRepository repository;
    @Autowired ObjectMapper json;

    @DynamicPropertySource
    static void ekoServer(DynamicPropertyRegistry registry) {
        registry.add("ggpay.eko.base-url", FakeEko::url);
    }

    @BeforeEach
    void ekoAnswersNormally() {
        repository.deleteAll();
        FakeEko.reset();
    }

    private ResultActions getBill(int category, int biller, String amount, Map<String, String> fields) throws Exception {
        Map<String, Object> bill = new java.util.HashMap<>(Map.of("category", category, "billerId", biller,
                "name", "Ravi Shah", "mobile", "9876543210", "fields", fields));
        bill.put("amount", amount);
        // A new visitor each time, so the lookup limit does not affect the other tests
        String ip = "10.0." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250);
        return mvc.perform(post("/api/bbps/bills").with(csrf()).with(r -> { r.setRemoteAddr(ip); return r; })
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(bill)));
    }

    /** A customer's confirmed request, ready for staff to pay. */
    private BbpsPayment requested() throws Exception {
        JsonNode bill = json.readTree(getBill(8, 53, null, Map.of("utility_acc_no", "7635540315"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        mvc.perform(post("/api/bbps/bills/" + bill.path("reference").asText() + "/confirm").with(csrf()))
                .andExpect(status().isOk());
        CALLS.clear();
        return repository.findAll().get(0);
    }

    private void admin(BbpsPayment p, String action, String amount) throws Exception {
        mvc.perform(post("/admin/bbps/" + p.getId() + "/" + action).with(csrf()).with(user("admin").roles("ADMIN"))
                .param("amount", amount)).andExpect(status().is3xxRedirection());
    }

    private BbpsPayment reload(BbpsPayment p) {
        return repository.findById(p.getId()).orElseThrow();
    }

    @Test
    void signatureMatchesEkosPublishedExample() {
        assertThat(EkoClient.sign("test-access-key-123", "1700000000000"))
                .isEqualTo("88lqTf9ew69XbVbeczjxVL8/B4vibfp1MvTi1mIj2Xo=");
    }

    @Test
    void brokenConnectionRepeatsLookupsButNeverPayments() throws Exception {
        BbpsPayment p = requested();
        ANSWERS.put(PAY, NO_ANSWER);
        admin(p, "pay", "2870.00");
        assertThat(calls(PAY)).isEqualTo(1);
        ANSWERS.put(INQUIRY, NO_ANSWER);
        admin(p, "check", "");
        assertThat(calls(INQUIRY)).isGreaterThan(1);
        assertThat(reload(p).getStatus()).isEqualTo(Status.PENDING);
    }

    @Test
    void paymentThatCouldNotBeSentIsCertainlyNotPaid() throws Exception {
        EkoProperties nobodyThere = new EkoProperties();
        try (var socket = new java.net.ServerSocket(0)) {
            nobodyThere.setBaseUrl("http://localhost:" + socket.getLocalPort());
        } // closed again: connecting fails
        nobodyThere.setAccessKey("secret");
        EkoClient client = new EkoClient(nobodyThere, json);
        assertThatThrownBy(() -> client.post("/pay", Map.of())).isInstanceOf(EkoClient.RejectedException.class)
                .hasMessageContaining("nothing was paid");
        assertThatThrownBy(() -> client.get("/look", Map.of())).isInstanceOf(EkoClient.NoAnswerException.class);
    }

    @Test
    void customerSeesTheBillWithAMaskedNameAndNothingIsPaid() throws Exception {
        getBill(8, 53, "1", Map.of("utility_acc_no", "7635540315"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(2870.0)) // the biller's amount, not the visitor's
                .andExpect(jsonPath("$.nameOnBill").value("A*** K***"))
                .andExpect(jsonPath("$.dueDate").value("28 Jul 2026"));
        assertThat(repository.findAll().get(0).getStatus()).isEqualTo(Status.DRAFT);
        assertThat(calls(PAY)).isZero();
    }

    @Test
    void visitorsCannotPay() throws Exception {
        BbpsPayment p = requested();
        mvc.perform(post("/admin/bbps/" + p.getId() + "/pay").with(csrf()).param("amount", "2870"))
                .andExpect(redirectedUrlPattern("**/login"));
        mvc.perform(get("/admin/bbps")).andExpect(redirectedUrlPattern("**/login"));
        assertThat(calls(PAY)).isZero();
        assertThat(reload(p).getStatus()).isEqualTo(Status.REQUESTED);
    }

    @Test
    void billerFieldsDecideTheForm() throws Exception {
        mvc.perform(get("/api/bbps/categories")).andExpect(jsonPath("$.length()").value(2)); // prepaid is hidden
        mvc.perform(get("/api/bbps/billers/5").param("category", "4"))
                .andExpect(jsonPath("$.fetchBill").value(false))
                .andExpect(jsonPath("$.fields.length()").value(3)) // the mobile number is already on the form
                .andExpect(jsonPath("$.fields[1].options[1].value").value("3"))
                .andExpect(jsonPath("$.fields[2].options").isEmpty()); // a pattern, not a list of choices
        mvc.perform(get("/api/bbps/billers/190").param("category", "8"))
                .andExpect(jsonPath("$.fields[1].name").value("district_discome"))
                .andExpect(jsonPath("$.fields[1].options[0].value").value("Lucknow-MVVNL"));
        mvc.perform(get("/api/bbps/billers/999").param("category", "8")).andExpect(status().isBadRequest());
    }

    @Test
    void wrongDetailsAreRejectedBeforeAskingEko() throws Exception {
        getBill(8, 53, null, Map.of("utility_acc_no", "12")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Please enter a valid 10 digit Consumer Number"));
        getBill(4, 5, "0", Map.of("utility_acc_no", "9876543210", "Recharge Type", "1", "plan_name", "12345678"))
                .andExpect(status().isBadRequest());
        getBill(4, 5, "199", Map.of("utility_acc_no", "9876543210", "Recharge Type", "2", "plan_name", "12345678"))
                .andExpect(status().isBadRequest());
        assertThat(calls(FETCH)).isZero();
        assertThat(repository.count()).isZero();
    }

    @Test
    void failedOrEmptyBillIsNotSaved() throws Exception {
        ANSWERS.put(FETCH, """
                {"status":1468,"response_type_id":1468,"message":"Unable to fetch bill",
                 "data":{"reason":"Please try again after some time."}}""");
        getBill(8, 53, null, Map.of("utility_acc_no", "7635540315")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("Please try again after some time.")));
        billOf("0.0");
        getBill(8, 53, null, Map.of("utility_acc_no", "7635540315")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("no bill due")));
        assertThat(repository.count()).isZero();
    }

    @Test
    void staffPaysTheExactBillWithOneNewReference() throws Exception {
        BbpsPayment p = requested();
        admin(p, "pay", "2870.00");

        BbpsPayment paid = reload(p);
        assertThat(paid.getStatus()).isEqualTo(Status.SUCCESS);
        assertThat(paid.getTid()).isEqualTo("3570553488");
        assertThat(calls(PAY)).isEqualTo(1);
        JsonNode sent = json.readTree(CALLS.stream().filter(c -> c.endpoint().equals(PAY)).findFirst().orElseThrow().body());
        assertThat(sent.path("amount").decimalValue()).isEqualByComparingTo("2870");
        assertThat(sent.path("utilitycustomername").asText()).isEqualTo("Amit Kumar");
        assertThat(sent.path("utility_acc_no").asText()).isEqualTo("7635540315");
        assertThat(sent.path("phone_operator_code").asText()).isEqualTo("53");
        assertThat(sent.path("initiator_id").asText()).isEqualTo("9000000000");
        // Eko wants the same client_ref_id on the bill and its payment, at most 20 characters
        assertThat(sent.path("client_ref_id").asText()).isEqualTo(paid.getClientRefId()).hasSizeLessThanOrEqualTo(20);
        assertThat(CALLS.stream().filter(c -> c.endpoint().equals(FETCH)).findFirst().orElseThrow().query())
                .contains("client_ref_id=" + paid.getClientRefId());

        admin(p, "pay", "2870.00"); // paying again must do nothing
        assertThat(calls(PAY)).isEqualTo(1);
    }

    @Test
    void changedBillIsNotPaidUntilStaffConfirmsTheNewAmount() throws Exception {
        BbpsPayment p = requested();
        billOf("3000.0");
        admin(p, "pay", "2870.00");
        assertThat(calls(PAY)).isZero();
        assertThat(reload(p).getStatus()).isEqualTo(Status.REQUESTED);
        assertThat(reload(p).getAmount()).isEqualByComparingTo("3000");

        admin(p, "pay", "2870.00"); // an old page still showing the old amount
        assertThat(calls(PAY)).isZero();
        admin(p, "pay", "3000.00");
        assertThat(calls(PAY)).isEqualTo(1);
        assertThat(reload(p).getStatus()).isEqualTo(Status.SUCCESS);
    }

    @Test
    void twoClicksAtTheSameTimePayOnce() throws Exception {
        BbpsPayment p = requested();
        Callable<Void> click = () -> { admin(p, "pay", "2870.00"); return null; };
        try (var threads = Executors.newFixedThreadPool(6)) {
            for (var done : threads.invokeAll(java.util.Collections.nCopies(6, click))) {
                done.get();
            }
        }
        assertThat(calls(PAY)).isEqualTo(1);
        assertThat(reload(p).getStatus()).isEqualTo(Status.SUCCESS);
    }

    @Test
    void lostAnswerIsNeverPaidAgainAndNotFoundIsNotAFailure() throws Exception {
        for (String lost : new String[] {NO_ANSWER, "<html>504 Gateway Timeout</html>"}) {
            repository.deleteAll();
            BbpsPayment p = requested();
            ANSWERS.put(PAY, lost);
            admin(p, "pay", "2870.00");
            assertThat(reload(p).getStatus()).isEqualTo(Status.PENDING);
            admin(p, "pay", "2870.00");
            assertThat(calls(PAY)).isEqualTo(1);

            // This is what Eko really answers for an unknown reference
            ANSWERS.put(INQUIRY, """
                    {"status":69,"response_status_id":1,"message":"failed!inquired.tx.not.found",
                     "data":{"tx_status":"1","txstatus_desc":"Failed"}}""");
            admin(p, "check", "");
            assertThat(reload(p).getStatus()).isEqualTo(Status.PENDING);

            ANSWERS.put(INQUIRY, """
                    {"status":0,"message":"ok","data":{"tx_status":"0","txstatus_desc":"Success","tid":"77"}}""");
            admin(p, "check", "");
            assertThat(reload(p).getStatus()).isEqualTo(Status.SUCCESS);
            assertThat(reload(p).getTid()).isEqualTo("77");
            assertThat(CALLS.stream().filter(c -> c.endpoint().equals(INQUIRY)).findFirst().orElseThrow().query())
                    .contains("client_ref_id=" + reload(p).getClientRefId());
        }
    }

    @Test
    void rejectedPaymentCanBeTriedAgainWithANewReference() throws Exception {
        BbpsPayment p = requested();
        ANSWERS.put(PAY, """
                {"status":347,"message":"Insufficient balance","data":{"tid":"11"}}""");
        admin(p, "pay", "2870.00");
        String firstRef = reload(p).getClientRefId();
        assertThat(reload(p).getStatus()).isEqualTo(Status.FAILED);

        ANSWERS.put(PAY, """
                {"status":0,"message":"Awaited","data":{"tx_status":"2","tid":"12"}}""");
        admin(p, "pay", "2870.00");
        BbpsPayment second = reload(p);
        assertThat(second.getStatus()).isEqualTo(Status.PENDING);
        assertThat(second.getClientRefId()).isNotEqualTo(firstRef);
        assertThat(second.getLog()).contains(firstRef, "tid 11", "out of balance"); // history is kept
    }

    @Test
    void paymentInterruptedByARestartCanBeChecked() throws Exception {
        BbpsPayment p = requested();
        repository.startPayment(p.getId(), p.getAmount(), "GBRESTART", List.of(Status.REQUESTED), LocalDateTime.now());
        admin(p, "check", "");
        assertThat(calls(INQUIRY)).isZero(); // it may still be running
        repository.changeStatus(p.getId(), List.of(Status.PROCESSING), Status.PROCESSING, LocalDateTime.now().minusMinutes(5));
        ANSWERS.put(INQUIRY, """
                {"status":0,"data":{"tx_status":"1","txstatus_desc":"Failed"}}""");
        admin(p, "check", "");
        assertThat(reload(p).getStatus()).isEqualTo(Status.FAILED);
    }

    @Test
    void cancelledRequestCannotBePaid() throws Exception {
        BbpsPayment p = requested();
        admin(p, "cancel", "");
        admin(p, "pay", "2870.00");
        assertThat(reload(p).getStatus()).isEqualTo(Status.CANCELLED);
        assertThat(calls(PAY)).isZero();
    }

    @Test
    void lookupsAreLimitedPerVisitor() throws Exception {
        for (int i = 0; i < 16; i++) {
            mvc.perform(post("/api/bbps/bills").with(csrf()).with(r -> { r.setRemoteAddr("192.0.2.1"); return r; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"category\":8,\"billerId\":53,\"name\":\"A B\",\"mobile\":\"1\"}"))
                    .andExpect(jsonPath("$.error").value(i < 15 ? not(containsString("Too many")) : containsString("Too many")));
        }
    }

    @Test
    void pagesShowTheLiveFormAndTheRequest() throws Exception {
        mvc.perform(get("/mobile-recharge")).andExpect(status().isOk())
                .andExpect(content().string(containsString("bbps-form")))
                .andExpect(content().string(containsString("/assets/js/bbps.js")))
                .andExpect(content().string(not(containsString("form-electricity"))));
        BbpsPayment p = requested();
        mvc.perform(get("/admin/bbps").with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(content().string(containsString(p.getReference())))
                .andExpect(content().string(containsString("Consumer Number: 7635540315")))
                .andExpect(content().string(containsString("Test mode")));
        mvc.perform(get("/admin").with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(content().string(containsString("/admin/bbps")));
    }
}
