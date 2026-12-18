package com.ggpay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ggpay.bbps.BbpsPayment;
import com.ggpay.bbps.BbpsPayment.Status;
import com.ggpay.bbps.BbpsPaymentRepository;
import com.ggpay.bbps.FakeEko;
import com.ggpay.dashboard.Money;
import com.ggpay.member.Member;
import com.ggpay.member.MemberRepository;
import com.ggpay.member.MemberService;
import com.ggpay.member.MemberService.Form;
import com.ggpay.member.Role;
import com.ggpay.wallet.WalletEntry;
import com.ggpay.wallet.WalletEntryRepository;
import com.ggpay.wallet.WalletService;

/** The partner chain: admin, master distributor, distributor, retailer, and the money moving through it. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:partners;DB_CLOSE_DELAY=-1",
        "ggpay.admin.password=test-password",
        "ggpay.mail.brevo-api-key=", // no real emails, even with a key in config/
        "ggpay.eko.developer-key=dev", "ggpay.eko.access-key=secret",
        "ggpay.eko.initiator-id=9000000000", "ggpay.eko.user-code=100"})
@AutoConfigureMockMvc
class PartnerTests {

    private static int nextMobile = 900000001;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MemberRepository members;
    @Autowired MemberService memberService;
    @Autowired WalletService wallet;
    @Autowired WalletEntryRepository entries;
    @Autowired BbpsPaymentRepository payments;
    @Autowired com.ggpay.dashboard.NetworkStats stats;

    private Member admin;
    private Member master;
    private Member distributor;
    private Member retailer;
    private String retailerPassword;

    @DynamicPropertySource
    static void ekoServer(DynamicPropertyRegistry registry) {
        registry.add("ggpay.eko.base-url", FakeEko::url);
    }

    /** A new chain for every test, with Rs 5,000 in the retailer's wallet. */
    @BeforeEach
    void chain() {
        FakeEko.reset();
        admin = members.findFirstByRole(Role.ADMIN).orElseThrow();
        master = ready(memberService.create(admin, person()).member());
        distributor = ready(memberService.create(master, person()).member());
        MemberService.Created created = memberService.create(distributor, person());
        retailerPassword = created.password();
        retailer = ready(created.member());
        send(admin, master, "10000");
        send(master, distributor, "8000");
        send(distributor, retailer, "5000");
    }

    /** A new person in a new district. Only a master distributor uses the district. */
    private static Form person() {
        return person("Shah Store", "Area " + Integer.toString(nextMobile, 10).chars()
                .mapToObj(c -> String.valueOf((char) (c - '0' + 'a'))).collect(java.util.stream.Collectors.joining()));
    }

    private static Form person(String shop, String district) {
        return new Form("Ravi Shah", shop, "9" + nextMobile, "ravi" + nextMobile++ + "@example.com", "Gujarat", district, "Adajan", "395009", "12 Main Road");
    }

    private Member ready(Member m) {
        m.setMustChangePassword(false);
        return members.save(m);
    }

    private void send(Member from, Member to, String amount) {
        wallet.transfer(from.getId(), to.getId(), new BigDecimal(amount), false, "", "TR" + Codes.random(14));
    }

    private BigDecimal balance(Member m) {
        return members.findById(m.getId()).orElseThrow().getBalance();
    }

    private static RequestPostProcessor as(Member m) {
        return user(m.getUsername()).roles(m.getRole().name());
    }

    private ResultActions call(Member m, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.with(csrf()).with(as(m)));
    }

    private String getBill(Member m) throws Exception {
        String answer = call(m, post("/dashboard/bills").contentType(MediaType.APPLICATION_JSON).content("""
                {"category":8,"billerId":53,"name":"Asha Patel","mobile":"9876543210","fields":{"utility_acc_no":"7635540315"}}"""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nameOnBill").value("Amit Kumar"))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(answer).path("reference").asText();
    }

    private ResultActions pay(Member m, String reference, String amount) throws Exception {
        return call(m, post("/dashboard/bills/" + reference + "/pay").contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":" + amount + "}"));
    }

    private BbpsPayment payment(String reference) {
        return payments.findByReferenceAndMemberId(reference, retailer.getId()).orElseThrow();
    }

    // ---------- Chain and access ----------

    @Test
    void everyLevelCreatesOnlyTheNextLevel() throws Exception {
        assertThat(List.of(master.getRole(), distributor.getRole(), retailer.getRole()))
                .containsExactly(Role.MASTER_DISTRIBUTOR, Role.DISTRIBUTOR, Role.RETAILER);
        assertThatThrownBy(() -> memberService.create(retailer, person())).isInstanceOf(ProblemException.class);
        call(retailer, get("/dashboard/network")).andExpect(status().isForbidden());
        for (Member m : List.of(admin, master, distributor)) {
            call(m, get("/dashboard/bills")).andExpect(status().isForbidden()); // only retailers serve customers
            if (m != admin) {
                call(m, get("/admin")).andExpect(status().isForbidden());
            }
        }
        mvc.perform(get("/dashboard")).andExpect(status().is3xxRedirection());
    }

    @Test
    void everyPageOpensForItsRoles() throws Exception {
        String reference = getBill(retailer);
        pay(retailer, reference, "2870").andExpect(status().isOk());
        for (Member m : List.of(admin, master, distributor, retailer)) {
            for (String page : new String[] {"", "/wallet", "/profile", "/payments", "/payments?status=&from=&to=&under=&q=", "/payments?status=SUCCESS&from=2026-01-01&q=x", "/payments/" + reference}) {
                call(m, get("/dashboard" + page)).andExpect(status().isOk()).andExpect(content().string(containsString("id=\"menu\"")));
            }
        }
        for (Member m : List.of(admin, master, distributor)) {
            call(m, get("/dashboard/network?role=RETAILER")).andExpect(content().string(containsString(retailer.getCode())));
            call(m, get("/dashboard/network/new")).andExpect(status().isOk());
            for (String tab : new String[] {"", "?tab=payments", "?tab=wallet", "?tab=profile", "/edit"}) {
                for (Member shown : List.of(master, distributor, retailer)) {
                    if (m.isAbove(shown)) {
                        call(m, get("/dashboard/network/" + shown.getId() + tab)).andExpect(status().isOk())
                                .andExpect(content().string(containsString(shown.getShopName())));
                    }
                }
            }
        }
        call(retailer, get("/dashboard/bills")).andExpect(content().string(containsString("data-pay")));
        // The menu offers only what the role may open
        call(master, get("/dashboard")).andExpect(content().string(not(containsString("role=MASTER_DISTRIBUTOR"))))
                .andExpect(content().string(containsString("role=DISTRIBUTOR")));
        call(distributor, get("/dashboard")).andExpect(content().string(not(containsString("role=DISTRIBUTOR"))))
                .andExpect(content().string(not(containsString("/admin/bbps"))));
        call(retailer, get("/dashboard")).andExpect(content().string(not(containsString("/dashboard/network"))));
        call(admin, get("/admin")).andExpect(status().isOk());
        call(admin, get("/admin/bbps")).andExpect(status().isOk());
        mvc.perform(get("/login")).andExpect(status().isOk()).andExpect(content().string(containsString("Partner login")));
    }

    @Test
    void nobodySeesAnotherNetwork() throws Exception {
        String reference = getBill(retailer);
        pay(retailer, reference, "2870");
        Member otherMaster = ready(memberService.create(admin, person()).member());
        Member otherDistributor = ready(memberService.create(otherMaster, person()).member());

        for (Member stranger : List.of(otherMaster, otherDistributor)) {
            call(stranger, get("/dashboard/network/" + retailer.getId())).andExpect(redirectedUrl("/dashboard"));
            call(stranger, get("/dashboard/payments/" + reference)).andExpect(redirectedUrl("/dashboard"));
            call(stranger, get("/dashboard/payments")).andExpect(content().string(not(containsString(reference))));
            call(stranger, post("/dashboard/network/" + retailer.getId() + "/password")).andExpect(flash().attributeExists("problem"));
        }
        // The levels above see the payment, but not who the customer is
        call(distributor, get("/dashboard/payments/" + reference)).andExpect(content().string(not(containsString("Asha Patel"))));
        call(retailer, get("/dashboard/payments/" + reference)).andExpect(content().string(containsString("Asha Patel")));
    }

    // ---------- Districts, structure and search ----------

    @Test
    void everyMasterDistributorHasAnOwnDistrict() {
        assertThat(master.getDistrict().getCode()).matches("GJ[0-9]{3}");
        assertThat(retailer.getDistrict().getCode()).isEqualTo(master.getDistrict().getCode());
        String taken = master.getDistrict().getName();
        assertThatThrownBy(() -> memberService.create(admin, person("Other Store", taken.toUpperCase())))
                .hasMessageContaining("already has a master distributor");
        Member other = memberService.create(admin, person()).member();
        assertThat(other.getDistrict().getCode()).isNotEqualTo(master.getDistrict().getCode());
        assertThat(memberService.create(admin, new Form("Asha Rao", "Rao Agency", "9" + nextMobile++, "asha@example.com", "Goa", "north goa",
                "Panaji", "403001", "1 Church Road")).member().getDistrict())
                .satisfies(d -> assertThat(d.getCode()).isEqualTo("GA001")).satisfies(d -> assertThat(d.getName()).isEqualTo("North Goa"));
    }

    @Test
    void changingTheDistrictMovesTheWholeNetworkButNoMoney() throws Exception {
        Form f = Form.of(memberService.find(admin, master.getId()));
        call(admin, post("/dashboard/network/" + master.getId() + "/edit").param("ownerName", f.ownerName()).param("shopName", "New Name")
                .param("mobile", f.mobile()).param("email", "member@example.com").param("state", "Maharashtra").param("district", "Pune")
                .param("city", "Kothrud").param("pincode", "411038").param("address", "7 Paud Road")).andExpect(flash().attributeExists("notice"));
        Member moved = memberService.find(admin, retailer.getId());
        assertThat(moved.getDistrict().getName()).isEqualTo("Pune");
        assertThat(moved.getDistrict().getCode()).startsWith("MH");
        assertThat(moved.getState()).isEqualTo("Maharashtra");
        assertThat(moved.getCity()).isEqualTo("Adajan");
        assertThat(balance(master)).isEqualByComparingTo("2000");
        call(master, post("/dashboard/network/" + retailer.getId() + "/edit").param("shopName", "Hacked"))
                .andExpect(content().string(containsString("can do this"))); // not the direct parent
    }

    @Test
    void structureShowsHowManyAreBelow() throws Exception {
        memberService.create(distributor, person());
        memberService.create(master, person());
        pay(retailer, getBill(retailer), "2870");
        var rows = stats.of(admin.getPath(), List.of(master, distributor, retailer));
        assertThat(rows.get(master.getId()).distributors()).isEqualTo(2);
        assertThat(rows.get(master.getId()).retailers()).isEqualTo(2);
        assertThat(rows.get(distributor.getId()).retailers()).isEqualTo(2);
        assertThat(List.of(master, distributor, retailer)).allSatisfy(m ->
                assertThat(rows.get(m.getId()).amount()).isEqualByComparingTo("2870"));
        call(admin, get("/dashboard/network/" + retailer.getId())).andExpect(content().string(containsString("/dashboard/network/" + master.getId())))
                .andExpect(content().string(containsString("/dashboard/network/" + distributor.getId())));
    }

    @Test
    void searchFindsPartnersOnlyInTheOwnNetwork() throws Exception {
        Member shop = memberService.create(distributor, person("Zenith Telecom", "")).member();
        for (String q : new String[] {"zenith", shop.getUsername(), shop.getCode().toLowerCase()}) {
            for (Member m : List.of(admin, master, distributor)) {
                call(m, get("/dashboard/network").param("q", q)).andExpect(redirectedUrl("/dashboard/network/" + shop.getId()));
            }
        }
        call(master, get("/dashboard/network").param("q", master.getDistrict().getCode()))
                .andExpect(content().string(containsString("Zenith Telecom"))).andExpect(content().string(containsString(distributor.getCode())));
        Member stranger = ready(memberService.create(admin, person()).member());
        call(stranger, get("/dashboard/network").param("q", "zenith")).andExpect(content().string(containsString("0 found")));
        call(stranger, get("/dashboard/network").param("role", "RETAILER").param("under", distributor.getId().toString()))
                .andExpect(redirectedUrl("/dashboard"));
        call(admin, get("/dashboard/network").param("role", "RETAILER").param("under", stranger.getId().toString()))
                .andExpect(content().string(not(containsString("Zenith Telecom"))));
        call(admin, get("/dashboard/network").param("role", "RETAILER").param("active", "false").param("under", master.getId().toString()))
                .andExpect(content().string(containsString("No match")));
    }

    @Test
    void retailerPageShowsWhoPaidWhat() throws Exception {
        pay(retailer, getBill(retailer), "2870");
        String page = "/dashboard/network/" + retailer.getId();
        call(admin, get(page)).andExpect(content().string(containsString("BEST Mumbai")))
                .andExpect(content().string(containsString("7635540315"))).andExpect(content().string(containsString("Asha Patel")));
        call(admin, get(page).param("tab", "payments").param("q", "asha")).andExpect(content().string(containsString("7635540315")));
        call(admin, get(page).param("tab", "payments").param("to", "2020-01-01")).andExpect(content().string(containsString("No payments found")));
        // A distributor sees the bill, but neither sees nor finds the customer
        call(distributor, get(page)).andExpect(content().string(containsString("7635540315")))
                .andExpect(content().string(not(containsString("Asha Patel"))));
        call(distributor, get(page).param("tab", "payments").param("q", "asha")).andExpect(content().string(containsString("No payments found")));
        call(distributor, get(page).param("tab", "wallet")).andExpect(content().string(containsString("Bill payment")));
        call(distributor, get(page).param("tab", "profile")).andExpect(content().string(containsString("12 Main Road")));
    }

    @Test
    void newMemberLogsInAndMustSetAPassword() throws Exception {
        String answer = call(distributor, post("/dashboard/network/new").param("ownerName", "Meena Joshi").param("shopName", "Joshi Telecom")
                        .param("mobile", "9" + nextMobile).param("email", "member@example.com").param("city", "Varachha").param("pincode", "395006").param("address", "5 Station Road"))
                .andExpect(flash().attributeExists("newPassword")).andReturn().getFlashMap().get("newPassword").toString();
        Member m = members.findByLogin("9" + nextMobile++).orElseThrow();
        mvc.perform(formLogin().user(m.getCode().toLowerCase()).password(answer)).andExpect(authenticated().withRoles("RETAILER"));
        call(m, get("/dashboard")).andExpect(redirectedUrl("/dashboard/profile"));
        call(m, post("/dashboard/bills").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(redirectedUrl("/dashboard/profile"));
        call(m, post("/dashboard/profile/password").param("current", answer).param("password", "my-own-secret").param("repeat", "my-own-secret"))
                .andExpect(redirectedUrl("/dashboard"));
        mvc.perform(formLogin().user(m.getUsername()).password("my-own-secret")).andExpect(authenticated());
        call(m, get("/dashboard")).andExpect(status().isOk());
    }

    @Test
    void wrongFormKeepsWhatWasTyped() throws Exception {
        call(distributor, post("/dashboard/network/new").param("ownerName", "Meena Joshi").param("shopName", "Joshi Telecom")
                        .param("mobile", retailer.getUsername()).param("email", "joshi@example.com").param("city", "Varachha").param("pincode", "395006").param("address", "5 Station Road"))
                .andExpect(content().string(containsString("already registered")))
                .andExpect(content().string(containsString("Joshi Telecom")));
    }

    @Test
    void blockedMemberIsLoggedOutAndCannotLogIn() throws Exception {
        call(distributor, post("/dashboard/network/" + retailer.getId() + "/active").param("active", "false"));
        call(retailer, get("/dashboard")).andExpect(redirectedUrl("/login?error"));
        mvc.perform(formLogin().user(retailer.getUsername()).password(retailerPassword)).andExpect(unauthenticated());
        // Master distributor is above, but did not create this retailer
        call(master, post("/dashboard/network/" + retailer.getId() + "/active").param("active", "true"))
                .andExpect(flash().attributeExists("problem"));
        call(admin, post("/dashboard/network/" + retailer.getId() + "/active").param("active", "true"));
        mvc.perform(formLogin().user(retailer.getUsername()).password(retailerPassword)).andExpect(authenticated());
    }

    @Test
    void fiveWrongPasswordsLockTheLogin() throws Exception {
        for (int i = 0; i < 5; i++) {
            mvc.perform(formLogin().user(retailer.getUsername()).password("wrong")).andExpect(unauthenticated());
        }
        mvc.perform(formLogin().user(retailer.getUsername()).password(retailerPassword)).andExpect(unauthenticated());
        mvc.perform(formLogin().user(distributor.getUsername()).password("wrong")).andExpect(unauthenticated());
        assertThat(members.findById(distributor.getId()).orElseThrow().getLockedUntil()).isNull(); // others are not affected
        memberService.resetPassword(distributor, retailer.getId()); // a new password opens it again
        assertThat(members.findById(retailer.getId()).orElseThrow().getLockedUntil()).isNull();
    }

    // ---------- Wallet ----------

    @Test
    void balanceMovesOnlyOneLevelAndNeverMoreThanThereIs() {
        assertThat(balance(master)).isEqualByComparingTo("2000");
        assertThat(balance(distributor)).isEqualByComparingTo("3000");
        assertThat(balance(retailer)).isEqualByComparingTo("5000");
        assertThatThrownBy(() -> send(distributor, retailer, "3000.01")).hasMessageContaining("too low");
        assertThatThrownBy(() -> send(master, retailer, "1")).hasMessageContaining("members you created");
        assertThatThrownBy(() -> send(retailer, distributor, "1")).hasMessageContaining("members you created");
        assertThatThrownBy(() -> send(distributor, retailer, "-5")).isInstanceOf(ProblemException.class);
        assertThatThrownBy(() -> send(distributor, retailer, "1.005")).isInstanceOf(ProblemException.class);
        assertThat(balance(retailer)).isEqualByComparingTo("5000");
    }

    @Test
    void sameTransferFormMovesMoneyOnceAndCanBeTakenBack() {
        String reference = "TR" + Codes.random(14);
        wallet.transfer(distributor.getId(), retailer.getId(), BigDecimal.TEN, false, "", reference);
        assertThatThrownBy(() -> wallet.transfer(distributor.getId(), retailer.getId(), BigDecimal.TEN, false, "", reference))
                .hasMessageContaining("already done");
        assertThat(balance(retailer)).isEqualByComparingTo("5010");
        wallet.transfer(distributor.getId(), retailer.getId(), new BigDecimal("5010"), true, "", "TR" + Codes.random(14));
        assertThat(balance(retailer)).isEqualByComparingTo("0");
        assertThat(balance(distributor)).isEqualByComparingTo("8000");
        assertThatThrownBy(() -> wallet.transfer(distributor.getId(), retailer.getId(), BigDecimal.ONE, true, "", "TR" + Codes.random(14)))
                .hasMessageContaining("does not have this much");
    }

    @Test
    void transfersAtTheSameTimeNeverLoseOrCreateMoney() throws Exception {
        Callable<Boolean> send = () -> {
            try {
                send(distributor, retailer, "1000");
                return true;
            } catch (ProblemException e) {
                return false;
            }
        };
        int done = 0;
        try (var threads = Executors.newFixedThreadPool(8)) {
            for (var result : threads.invokeAll(Collections.nCopies(8, send))) {
                done += result.get() ? 1 : 0;
            }
        }
        assertThat(done).isEqualTo(3); // the distributor had 3000
        assertThat(balance(distributor)).isEqualByComparingTo("0");
        assertThat(balance(retailer)).isEqualByComparingTo("8000");
    }

    @Test
    void savingAProfileNeverChangesTheBalance() {
        Member old = members.findById(retailer.getId()).orElseThrow();
        send(distributor, retailer, "100");
        old.setCity("Rajkot");
        members.save(old); // still holds the balance from before the transfer
        assertThat(balance(retailer)).isEqualByComparingTo("5100");
    }

    // ---------- Retailer pays a customer's bill ----------

    @Test
    void retailerPaysFromTheWallet() throws Exception {
        String reference = getBill(retailer);
        pay(retailer, reference, "2870").andExpect(jsonPath("$.status").value("SUCCESS")).andExpect(jsonPath("$.balance").value(2130.0));
        pay(retailer, reference, "2870").andExpect(status().isBadRequest());
        assertThat(FakeEko.calls(FakeEko.PAY)).isEqualTo(1);
        assertThat(balance(retailer)).isEqualByComparingTo("2130");
        assertThat(payments.paidSince(master.getPath(), java.time.LocalDate.now().atStartOfDay()).getAmount()).isEqualByComparingTo("2870");
    }

    @Test
    void tooLittleBalancePaysNothing() throws Exception {
        FakeEko.billOf("6000.0");
        String reference = getBill(retailer);
        pay(retailer, reference, "6000").andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.message").value(containsString("balance is too low")));
        assertThat(FakeEko.calls(FakeEko.PAY)).isZero();
        assertThat(balance(retailer)).isEqualByComparingTo("5000");
        send(distributor, retailer, "1000"); // after a top-up the same bill can be paid
        pay(retailer, reference, "6000").andExpect(jsonPath("$.status").value("SUCCESS"));
        assertThat(balance(retailer)).isEqualByComparingTo("0");
    }

    @Test
    void failedPaymentGoesBackToTheWalletOnce() throws Exception {
        FakeEko.ANSWERS.put(FakeEko.PAY, """
                {"status":347,"message":"Insufficient balance","data":{}}""");
        String reference = getBill(retailer);
        pay(retailer, reference, "2870").andExpect(jsonPath("$.status").value("FAILED")).andExpect(jsonPath("$.balance").value(5000.0))
                .andExpect(jsonPath("$.message").value(containsString("contact support"))); // it is not the retailer's balance
        wallet.refund(retailer.getId(), payment(reference).getClientRefId());
        assertThat(balance(retailer)).isEqualByComparingTo("5000");
    }

    @Test
    void unknownResultKeepsTheMoneyUntilItIsClear() throws Exception {
        FakeEko.ANSWERS.put(FakeEko.PAY, FakeEko.NO_ANSWER);
        String first = getBill(retailer);
        pay(retailer, first, "2870").andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.balance").value(2130.0));
        long id = payment(first).getId();

        call(distributor, post("/dashboard/payments/" + id + "/check")).andExpect(flash().attributeExists("problem"));
        call(retailer, post("/dashboard/payments/" + id + "/failed")).andExpect(flash().attribute("problem", containsString("Only the admin")));
        FakeEko.ANSWERS.put(FakeEko.INQUIRY, """
                {"status":69,"message":"failed!inquired.tx.not.found","data":{"tx_status":"1"}}""");
        call(retailer, post("/dashboard/payments/" + id + "/check"));
        assertThat(payment(first).getStatus()).isEqualTo(Status.PENDING);
        assertThat(balance(retailer)).isEqualByComparingTo("2130");

        call(admin, post("/dashboard/payments/" + id + "/failed"));
        call(admin, post("/dashboard/payments/" + id + "/failed"));
        assertThat(payment(first).getStatus()).isEqualTo(Status.FAILED);
        assertThat(balance(retailer)).isEqualByComparingTo("5000");

        String second = getBill(retailer);
        pay(retailer, second, "2870");
        FakeEko.ANSWERS.put(FakeEko.INQUIRY, """
                {"status":0,"data":{"tx_status":"4","txstatus_desc":"Refunded"}}""");
        call(retailer, post("/dashboard/payments/" + payment(second).getId() + "/check"));
        assertThat(payment(second).getStatus()).isEqualTo(Status.REFUNDED);
        assertThat(balance(retailer)).isEqualByComparingTo("5000");
    }

    @Test
    void anotherRetailerOrTheAdminCannotUseThisBill() throws Exception {
        String reference = getBill(retailer);
        Member other = ready(memberService.create(distributor, person()).member());
        send(distributor, other, "3000");
        pay(other, reference, "2870").andExpect(status().isBadRequest());
        call(admin, post("/admin/bbps/" + payment(reference).getId() + "/pay").param("amount", "2870"))
                .andExpect(flash().attributeExists("problem"));
        mvc.perform(post("/api/bbps/bills/" + reference + "/confirm").with(csrf())).andExpect(status().isBadRequest());
        assertThat(FakeEko.calls(FakeEko.PAY)).isZero();
        assertThat(balance(other)).isEqualByComparingTo("3000");
    }

    @Test
    void retailersOwnEkoCodeIsUsed() throws Exception {
        call(distributor, post("/dashboard/network/" + retailer.getId() + "/eko-code").param("ekoUserCode", "555"))
                .andExpect(flash().attributeExists("problem"));
        call(admin, post("/dashboard/network/" + retailer.getId() + "/eko-code").param("ekoUserCode", "20810999"));
        pay(retailer, getBill(retailer), "2870").andExpect(jsonPath("$.status").value("SUCCESS"));
        assertThat(FakeEko.CALLS.stream().filter(c -> c.endpoint().equals(FakeEko.PAY)).findFirst().orElseThrow().body())
                .contains("\"user_code\":\"20810999\"");
    }

    @Test
    void balanceAlwaysEqualsTheStatement() throws Exception {
        pay(retailer, getBill(retailer), "2870");
        FakeEko.ANSWERS.put(FakeEko.PAY, "{\"status\":1,\"message\":\"no\"}");
        pay(retailer, getBill(retailer), "2870"); // too little balance now
        send(distributor, retailer, "2000");
        pay(retailer, getBill(retailer), "2870"); // fails and is refunded
        for (Member m : List.of(master, distributor, retailer)) {
            BigDecimal sum = entries.findByMemberIdOrderByIdDesc(m.getId(), org.springframework.data.domain.Pageable.unpaged())
                    .stream().map(WalletEntry::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(balance(m)).isEqualByComparingTo(sum);
        }
        assertThat(balance(retailer)).isEqualByComparingTo("4130");
    }

    @Test
    void rupeesUseIndianGrouping() {
        Money money = new Money();
        assertThat(money.inr(new BigDecimal("1234567.5"))).isEqualTo("₹12,34,567.50");
        assertThat(money.inr(new BigDecimal("-999"))).isEqualTo("-₹999.00");
        assertThat(money.inr(new BigDecimal("100000"))).isEqualTo("₹1,00,000.00");
        assertThat(money.brief(150000)).isEqualTo("1.5L");
    }
}
