package com.ggpay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ggpay.member.LoginCodes;
import com.ggpay.member.Member;
import com.ggpay.member.MemberRepository;
import com.ggpay.member.MemberService;
import com.ggpay.member.MemberService.Form;
import com.ggpay.member.Role;
import com.sun.net.httpserver.HttpServer;

/** Login with the password and then the code sent by email (Brevo is replaced by a small fake server). */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:codes;DB_CLOSE_DELAY=-1",
        "ggpay.admin.password=test-password", "ggpay.admin.email=owner@example.com",
        "ggpay.mail.brevo-api-key=test-key"})
@AutoConfigureMockMvc
class LoginCodeTests {

    private static final List<String> MAILS = new CopyOnWriteArrayList<>();
    private static final List<String> KEYS = new CopyOnWriteArrayList<>();
    private static volatile int brevoStatus = 201;
    private static final HttpServer BREVO = start();
    private static int nextMobile = 700000001;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MemberService memberService;
    @Autowired MemberRepository members;

    private Member distributor;
    private Member retailer;
    private String password;

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/v3/smtp/email", http -> {
                MAILS.add(new String(http.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                KEYS.add(http.getRequestHeaders().getFirst("api-key"));
                byte[] answer = (brevoStatus == 201 ? "{\"messageId\":\"<1@relay>\"}" : "{\"code\":\"unauthorized\",\"message\":\"Key not found\"}")
                        .getBytes(StandardCharsets.UTF_8);
                http.sendResponseHeaders(brevoStatus, answer.length);
                http.getResponseBody().write(answer);
                http.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void brevo(DynamicPropertyRegistry registry) {
        registry.add("ggpay.mail.api-url", () -> "http://localhost:" + BREVO.getAddress().getPort() + "/v3/smtp/email");
    }

    @BeforeEach
    void member() {
        MAILS.clear();
        KEYS.clear();
        brevoStatus = 201;
        Member admin = members.findFirstByRole(Role.ADMIN).orElseThrow();
        Member master = ready(memberService.create(admin, form("Area " + (char) ('a' + nextMobile % 26) + (char) ('a' + nextMobile / 26 % 26))).member());
        distributor = ready(memberService.create(master, form("")).member());
        MemberService.Created created = memberService.create(distributor, form(""));
        password = created.password();
        retailer = ready(created.member());
    }

    private static Form form(String district) {
        int mobile = nextMobile++;
        return new Form("Ravi Shah", "Shah Store", "9" + mobile, "ravi" + mobile + "@example.com", "Gujarat", district,
                "Adajan", "395009", "12 Main Road");
    }

    private Member ready(Member m) {
        m.setMustChangePassword(false);
        return members.save(m);
    }

    /** The right password: returns the session that now waits for the code. */
    private MockHttpSession password(String login, String secret) throws Exception {
        var result = mvc.perform(formLogin().user(login).password(secret)).andExpect(unauthenticated()).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private String lastCode() throws Exception {
        var mail = json.readTree(MAILS.get(MAILS.size() - 1));
        Matcher m = Pattern.compile("login code is: ([0-9]{6})").matcher(mail.path("textContent").asText());
        assertThat(m.find()).isTrue();
        assertThat(mail.path("textContent").asText()).contains("Call or WhatsApp +91 91630 04481");
        assertThat(mail.path("htmlContent").asText()).contains("Call or WhatsApp +91 91630 04481");
        return m.group(1);
    }

    private ResultActions code(MockHttpSession session, String code) throws Exception {
        return mvc.perform(post("/login/code").session(session).with(csrf()).param("code", code));
    }

    @Test
    void passwordAloneIsNotEnough() throws Exception {
        MockHttpSession session = password(retailer.getUsername(), password);
        mvc.perform(get("/dashboard").session(session)).andExpect(status().is3xxRedirection());
        mvc.perform(get("/login/code").session(session)).andExpect(status().isOk())
                .andExpect(content().string(containsString("ra****@example.com")));

        JsonNode mail = json.readTree(MAILS.get(0));
        assertThat(KEYS).containsExactly("test-key");
        assertThat(mail.path("sender").path("email").asText()).isEqualTo("verify@ggpay.co.in");
        assertThat(mail.path("to").get(0).path("email").asText()).isEqualTo(retailer.getEmail());
        assertThat(mail.path("subject").asText()).isEqualTo("Your GGPAY login code");
        assertThat(mail.path("htmlContent").asText()).contains(lastCode());

        code(session, lastCode()).andExpect(redirectedUrl("/dashboard"));
        mvc.perform(get("/dashboard").session(session)).andExpect(status().isOk());
        code(session, lastCode()).andExpect(redirectedUrl("/login?problem")); // a code works once
    }

    @Test
    void codeWorksOnlyInTheBrowserThatGaveThePassword() throws Exception {
        password(retailer.getUsername(), password);
        MockHttpSession other = (MockHttpSession) mvc.perform(get("/login")).andReturn().getRequest().getSession();
        code(other, lastCode()).andExpect(redirectedUrl("/login?problem"));
        mvc.perform(get("/dashboard").session(other)).andExpect(status().is3xxRedirection());
    }

    @Test
    void wrongCodesEndTheLoginAndLockTheAccount() throws Exception {
        MockHttpSession session = password(retailer.getUsername(), password);
        String right = lastCode();
        String wrong = right.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 4; i++) {
            code(session, wrong).andExpect(status().isOk()).andExpect(content().string(containsString("not right")));
        }
        code(session, wrong).andExpect(redirectedUrl("/login?problem"));
        code(session, right).andExpect(redirectedUrl("/login?problem")); // too late, also for the right code
        assertThat(members.findById(retailer.getId()).orElseThrow().getLockedUntil()).isAfter(java.time.LocalDateTime.now());
        mvc.perform(formLogin().user(retailer.getUsername()).password(password)).andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void aNewCodeReplacesTheOldOne() throws Exception {
        MockHttpSession session = password(retailer.getUsername(), password);
        String first = lastCode();
        mvc.perform(post("/login/code/resend").session(session).with(csrf())).andExpect(content().string(containsString("Please wait")));
        assertThat(MAILS).hasSize(1);

        LoginCodes.Pending p = (LoginCodes.Pending) session.getAttribute("ggpay.loginCode");
        session.setAttribute("ggpay.loginCode", new LoginCodes.Pending(p.username(), p.email(), p.salt(), p.hash(), p.expires(),
                Instant.now().minusSeconds(120), p.attempts(), p.sends())); // a minute has passed
        mvc.perform(post("/login/code/resend").session(session).with(csrf())).andExpect(content().string(containsString("new code is on its way")));
        assertThat(MAILS).hasSize(2);
        String second = lastCode();
        if (!second.equals(first)) {
            code(session, first).andExpect(content().string(containsString("not right")));
        }
        code(session, second).andExpect(redirectedUrl("/dashboard"));
    }

    @Test
    void expiredCodeDoesNotWork() throws Exception {
        MockHttpSession session = password(retailer.getUsername(), password);
        LoginCodes.Pending p = (LoginCodes.Pending) session.getAttribute("ggpay.loginCode");
        session.setAttribute("ggpay.loginCode", new LoginCodes.Pending(p.username(), p.email(), p.salt(), p.hash(),
                Instant.now().minusSeconds(1), p.sentAt(), p.attempts(), p.sends()));
        code(session, lastCode()).andExpect(redirectedUrl("/login?problem"));
        mvc.perform(get("/login").session(session)).andExpect(content().string(containsString("expired")));
    }

    @Test
    void noEmailOrMailProblemIsExplained() throws Exception {
        brevoStatus = 401;
        MockHttpSession session = password(retailer.getUsername(), password);
        mvc.perform(get("/login").session(session)).andExpect(content().string(containsString("could not send the email")));
        mvc.perform(get("/login/code").session(session)).andExpect(redirectedUrl("/login"));

        brevoStatus = 201;
        members.findById(retailer.getId()).ifPresent(m -> {
            m.setEmail(null);
            members.save(m);
        });
        session = password(retailer.getUsername(), password);
        mvc.perform(get("/login").session(session)).andExpect(content().string(containsString("ask " + distributor.getShopName())));
    }

    @Test
    void adminGetsTheCodeAtTheConfiguredEmail() throws Exception {
        MockHttpSession session = password("admin", "test-password");
        assertThat(json.readTree(MAILS.get(0)).path("to").get(0).path("email").asText()).isEqualTo("owner@example.com");
        code(session, lastCode()).andExpect(redirectedUrl("/dashboard"));
        mvc.perform(get("/admin").session(session)).andExpect(status().isOk());
    }
}
