package com.ggpay.bbps;

import java.math.BigDecimal;
import java.util.EnumSet;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.ggpay.bbps.BbpsPayment.Status;
import com.ggpay.dashboard.PanelController;
import com.ggpay.member.Member;

import jakarta.servlet.http.HttpServletRequest;

/** The admin pays the bills that visitors asked for on the website. */
@Controller
@RequestMapping("/admin/bbps")
public class BbpsAdminController extends PanelController {

    private static final int PAGE_SIZE = 50;
    private final BbpsPaymentRepository repository;
    private final BbpsService service;

    public BbpsAdminController(BbpsPaymentRepository repository, BbpsService service) {
        this.repository = repository;
        this.service = service;
    }

    @GetMapping
    public String list(@RequestParam(required = false) Status status,
                       @RequestParam(defaultValue = "0") int page, Model model) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), PAGE_SIZE);
        Page<BbpsPayment> payments = status == null
                ? repository.findByMemberIsNullAndStatusNotOrderByCreatedAtDesc(Status.DRAFT, pageable)
                : repository.findByMemberIsNullAndStatusOrderByCreatedAtDesc(status, pageable);
        model.addAttribute("payments", payments);
        model.addAttribute("status", status);
        model.addAttribute("statuses", EnumSet.complementOf(EnumSet.of(Status.DRAFT, Status.PROCESSING)));
        return "admin/bbps";
    }

    @PostMapping("/{id}/pay")
    public String pay(@PathVariable long id, @RequestParam BigDecimal amount, HttpServletRequest http,
                      RedirectAttributes redirect) {
        return show(service.payRequest(id, amount, http.getRemoteAddr()), redirect);
    }

    @PostMapping("/{id}/check")
    public String check(@RequestAttribute Member me, @PathVariable long id, RedirectAttributes redirect) {
        return show(service.checkStatus(id, me), redirect);
    }

    @PostMapping("/{id}/cancel")
    public String cancel(@PathVariable long id) {
        service.cancel(id);
        return "redirect:/admin/bbps";
    }

    private static String show(BbpsPayment payment, RedirectAttributes redirect) {
        redirect.addFlashAttribute(payment.getStatus() == Status.SUCCESS ? "notice" : "problem",
                payment.getReference() + ": " + payment.getStatus().name().replace('_', ' ') + ". " + payment.getMessage());
        return "redirect:/admin/bbps";
    }
}
