package com.ggpay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import com.ggpay.request.ServiceRequestRepository;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:test;DB_CLOSE_DELAY=-1",
        "ggpay.admin.password=test-password",
        "ggpay.mail.brevo-api-key=", // no real emails, even with a key in config/
        "ggpay.eko.access-key="})
@AutoConfigureMockMvc
class GgpayApplicationTests {

    @Autowired MockMvc mvc;
    @Autowired ServiceRequestRepository repository;

    @Test
    void everyPageRenders() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("GGPAY")));
        for (String page : new String[] {"about", "services", "partner", "devices", "contact", "banking-services",
                "mobile-recharge", "travel-booking", "insurance", "pan-card-services", "aadhaar-services",
                "kyc-services", "other-services", "food-order"}) {
            mvc.perform(get("/" + page)).andExpect(status().isOk());
        }
    }

    @Test
    void withoutEkoKeysTheSimpleBillFormIsUsed() throws Exception {
        mvc.perform(get("/mobile-recharge"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("form-electricity")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("bbps-form"))));
        mvc.perform(get("/api/bbps/categories")).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/bbps").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }

    @Test
    void unknownPageIs404AndOldLinksRedirect() throws Exception {
        mvc.perform(get("/no-such-page")).andExpect(status().isNotFound());
        mvc.perform(get("/insurance.html")).andExpect(redirectedUrl("/insurance"));
    }

    @Test
    void formSubmissionIsSaved() throws Exception {
        long before = repository.count();
        mvc.perform(post("/api/requests").with(csrf())
                        .param("_form", "pan").param("_page", "/pan-card-services")
                        .param("service", "New PAN Card (Indian Citizen)").param("name", "Test User")
                        .param("mobile", "9876543210"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reference").value(org.hamcrest.Matchers.startsWith("GG")));
        assertThat(repository.count()).isEqualTo(before + 1);
    }

    @Test
    void invalidMobileIsRejected() throws Exception {
        mvc.perform(post("/api/requests").with(csrf()).param("_form", "pan").param("mobile", "12345"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void submissionWithoutCsrfTokenIsBlocked() throws Exception {
        mvc.perform(post("/api/requests").param("_form", "pan").param("mobile", "9876543210"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminNeedsLogin() throws Exception {
        mvc.perform(get("/admin")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/admin").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }
}
