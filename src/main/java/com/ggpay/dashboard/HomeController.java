package com.ggpay.dashboard;

import java.time.LocalDate;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.ggpay.bbps.BbpsPayment.Status;
import com.ggpay.bbps.BbpsPaymentRepository;
import com.ggpay.member.Member;
import com.ggpay.member.MemberRepository;
import com.ggpay.member.MemberService;
import com.ggpay.member.Role;
import com.ggpay.request.ServiceRequest;
import com.ggpay.request.ServiceRequestRepository;
import com.ggpay.wallet.WalletService;

/** Login page, the first dashboard page for every role, wallet statement and profile. */
@Controller
public class HomeController extends PanelController {

    private static final int CHART_DAYS = 14;

    private final BbpsPaymentRepository payments;
    private final MemberRepository members;
    private final MemberService memberService;
    private final WalletService wallet;
    private final ServiceRequestRepository requests;
    private final NetworkStats stats;

    public HomeController(BbpsPaymentRepository payments, MemberRepository members, MemberService memberService,
                          WalletService wallet, ServiceRequestRepository requests,
                          NetworkStats stats) {
        this.payments = payments;
        this.members = members;
        this.memberService = memberService;
        this.wallet = wallet;
        this.requests = requests;
        this.stats = stats;
    }

    @GetMapping("/dashboard")
    public String home(@RequestAttribute Member me, Model model) {
        LocalDate today = LocalDate.now();
        LocalDate chartFrom = today.minusDays(CHART_DAYS - 1);
        String path = me.getPath();
        model.addAttribute("today", payments.paidSince(path, today.atStartOfDay()));
        model.addAttribute("month", payments.paidSince(path, today.withDayOfMonth(1).atStartOfDay()));
        model.addAttribute("chart", DayChart.of(payments.paidPerDay(path, chartFrom.atStartOfDay()), chartFrom, today));
        model.addAttribute("recent", payments.search(path, null, "", false, LocalDate.of(2000, 1, 1).atStartOfDay(),
                today.plusDays(1).atStartOfDay(), PageRequest.of(0, 6)).getContent());
        model.addAttribute("showCustomer", PaymentFilter.showCustomer(me));
        model.addAttribute("pending", payments.countByMemberPathStartingWithAndStatus(path, Status.PENDING));
        if (me.getRole() != Role.RETAILER) {
            var direct = members.findByParentIdOrderByShopName(me.getId());
            var rows = stats.of(path, direct);
            model.addAttribute("stats", rows);
            model.addAttribute("top", NetworkStats.top(direct, rows, 6));
            model.addAttribute("directCount", direct.size());
            model.addAttribute("distributors", members.countByPathStartingWithAndRole(path, Role.DISTRIBUTOR));
            model.addAttribute("retailers", members.countByPathStartingWithAndRole(path, Role.RETAILER));
            model.addAttribute("activeRetailers", members.countByPathStartingWithAndRoleAndActiveTrue(path, Role.RETAILER));
            model.addAttribute("lowBalance", members.findTop5ByParentIdAndActiveTrueAndBalanceLessThanOrderByBalance(
                    me.getId(), Member.LOW_BALANCE));
        }
        if (me.getRole() == Role.ADMIN) {
            model.addAttribute("masters", members.countByPathStartingWithAndRole(path, Role.MASTER_DISTRIBUTOR));
            model.addAttribute("networkBalance", members.balanceOfNetwork(path));
            model.addAttribute("billRequests", payments.countByMemberIsNullAndStatus(Status.REQUESTED));
            model.addAttribute("serviceRequests", requests.countByStatus(ServiceRequest.Status.NEW));
        }
        return "dashboard/home";
    }

    @GetMapping("/dashboard/wallet")
    public String wallet(@RequestAttribute Member me, @RequestParam(defaultValue = "0") int page, Model model) {
        model.addAttribute("entries", wallet.statement(me.getId(), page, 30));
        return "dashboard/wallet";
    }

    @GetMapping("/dashboard/profile")
    public String profile() {
        return "dashboard/profile";
    }

    @PostMapping("/dashboard/profile/password")
    public String changePassword(@RequestAttribute Member me, @RequestParam String current,
                                 @RequestParam String password, @RequestParam String repeat, RedirectAttributes redirect) {
        boolean first = me.isMustChangePassword();
        memberService.changePassword(me, current, password, repeat);
        redirect.addFlashAttribute("notice", "Your password is changed.");
        return first ? "redirect:/dashboard" : "redirect:/dashboard/profile";
    }
}
