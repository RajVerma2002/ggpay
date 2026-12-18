package com.ggpay.dashboard;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.ggpay.ProblemException;
import com.ggpay.bbps.BbpsPayment;
import com.ggpay.bbps.BbpsPayment.Status;
import com.ggpay.bbps.BbpsPaymentRepository;
import com.ggpay.bbps.BbpsService;
import com.ggpay.member.Member;
import com.ggpay.member.MemberRepository;
import com.ggpay.member.MemberService;
import com.ggpay.member.Role;

import jakarta.servlet.http.HttpServletRequest;

/** Retailers pay bills here. Everyone sees the payments of the own network. */
@Controller
@RequestMapping("/dashboard")
public class PaymentController extends PanelController {

    public record PayRequest(BigDecimal amount) {}

    private final BbpsPaymentRepository payments;
    private final BbpsService service;
    private final MemberRepository members;
    private final MemberService memberService;

    public PaymentController(BbpsPaymentRepository payments, BbpsService service, MemberRepository members,
                             MemberService memberService) {
        this.payments = payments;
        this.service = service;
        this.members = members;
        this.memberService = memberService;
    }

    // ---------- Pay a bill (retailer only, see SecurityConfig) ----------

    @GetMapping("/bills")
    public String bills() {
        return "dashboard/bills";
    }

    @PostMapping("/bills")
    @ResponseBody
    public ResponseEntity<?> getBill(@RequestAttribute Member me, @RequestBody BbpsService.BillRequest bill,
                                     HttpServletRequest http) {
        try {
            return ResponseEntity.ok(service.createBill(bill, http.getRemoteAddr(), me));
        } catch (ProblemException e) {
            return error(e);
        }
    }

    @PostMapping("/bills/{reference}/pay")
    @ResponseBody
    public ResponseEntity<?> pay(@RequestAttribute Member me, @PathVariable String reference,
                                 @RequestBody PayRequest request, HttpServletRequest http) {
        try {
            BbpsPayment p = service.payBill(me, reference, request.amount(), http.getRemoteAddr());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", p.getStatus());
            result.put("message", p.getMessage());
            result.put("amount", p.getAmount());
            result.put("balance", members.findById(me.getId()).orElseThrow().getBalance());
            return ResponseEntity.ok(result);
        } catch (ProblemException e) {
            return error(e);
        }
    }

    private static ResponseEntity<?> error(ProblemException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    // ---------- Transactions ----------

    /** "under" narrows the list to one of the partners I created. */
    @GetMapping("/payments")
    public String list(@RequestAttribute Member me, @ModelAttribute PaymentFilter filter,
                       @RequestParam(required = false) Long under, Model model) {
        filter.addTo(model, payments, under == null ? me.getPath() : memberService.find(me, under).getPath(), me);
        model.addAttribute("under", under);
        if (me.getRole() != Role.RETAILER) {
            model.addAttribute("direct", members.findByParentIdOrderByShopName(me.getId()));
        }
        return "dashboard/payments";
    }

    @GetMapping("/payments/{reference}")
    public String show(@RequestAttribute Member me, @PathVariable String reference, Model model) {
        model.addAttribute("p", payments.findInNetwork(me.getPath(), reference)
                .orElseThrow(() -> new ProblemException("This payment does not exist.")));
        model.addAttribute("showCustomer", PaymentFilter.showCustomer(me));
        return "dashboard/payment";
    }

    @PostMapping("/payments/{id}/check")
    public String check(@RequestAttribute Member me, @PathVariable long id, RedirectAttributes redirect) {
        return result(service.checkStatus(id, me), redirect);
    }

    @PostMapping("/payments/{id}/failed")
    public String markFailed(@RequestAttribute Member me, @PathVariable long id, RedirectAttributes redirect) {
        if (me.getRole() != Role.ADMIN) {
            throw new ProblemException("Only the admin can do this.");
        }
        return result(service.markFailed(id), redirect);
    }

    private static String result(BbpsPayment p, RedirectAttributes redirect) {
        redirect.addFlashAttribute(p.getStatus() == Status.SUCCESS ? "notice" : "problem", p.getMessage());
        return "redirect:/dashboard/payments/" + p.getReference();
    }
}
