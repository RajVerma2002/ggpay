package com.ggpay.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.ggpay.Codes;
import com.ggpay.ProblemException;
import com.ggpay.bbps.BbpsPaymentRepository;
import com.ggpay.member.Member;
import com.ggpay.member.MemberRepository;
import com.ggpay.member.MemberService;
import com.ggpay.member.MemberService.Created;
import com.ggpay.member.MemberService.Form;
import com.ggpay.member.Role;
import com.ggpay.wallet.WalletService;

/** The members below me: list, create, send balance, block. */
@Controller
@RequestMapping("/dashboard/network")
public class NetworkController extends PanelController {

    private static final int PAGE_SIZE = 30;

    private final MemberRepository members;
    private final MemberService service;
    private final WalletService wallet;
    private final BbpsPaymentRepository payments;
    private final NetworkStats stats;

    public NetworkController(MemberRepository members, MemberService service, WalletService wallet,
                             BbpsPaymentRepository payments, NetworkStats stats) {
        this.members = members;
        this.service = service;
        this.wallet = wallet;
        this.payments = payments;
        this.stats = stats;
    }

    /**
     * One level of my network, or every level when only a search text is given (the search box at the top).
     * "under" narrows the list to one of the partners I created.
     */
    @GetMapping
    public String list(@RequestAttribute Member me, @RequestParam(required = false) Role role,
                       @RequestParam(defaultValue = "") String q, @RequestParam(required = false) Boolean active,
                       @RequestParam(required = false) Long under, @RequestParam(defaultValue = "0") int page, Model model) {
        String text = q.trim();
        Role level = role != null && me.getRole().isAbove(role) ? role : text.isEmpty() ? me.getRole().child() : null;
        String path = under == null ? me.getPath() : service.find(me, under).getPath();
        var found = members.search(path, level, active, text, PageRequest.of(Math.max(page, 0), PAGE_SIZE));
        if (level == null && found.getTotalElements() == 1) {
            return "redirect:/dashboard/network/" + found.getContent().get(0).getId();
        }
        model.addAttribute("level", level);
        model.addAttribute("q", text);
        model.addAttribute("onlyActive", active);
        model.addAttribute("under", under);
        model.addAttribute("members", found);
        model.addAttribute("stats", stats.of(path, found.getContent()));
        if (level != me.getRole().child()) {
            model.addAttribute("direct", members.findByParentIdOrderByShopName(me.getId()));
        }
        return "dashboard/network";
    }

    @GetMapping("/new")
    public String newMember(@RequestAttribute Member me, Model model) {
        return form(null, me.getRole().child(), new Form("", "", "", "", "", "", "", "", ""), model);
    }

    @PostMapping("/new")
    public String create(@RequestAttribute Member me, @ModelAttribute("form") Form form, Model model,
                         RedirectAttributes redirect) {
        try {
            return showLogin(service.create(me, form), redirect);
        } catch (ProblemException e) {
            model.addAttribute("problem", e.getMessage());
            return form(null, me.getRole().child(), form, model); // keeps what was typed
        }
    }

    @GetMapping("/{id}/edit")
    public String edit(@RequestAttribute Member me, @PathVariable long id, Model model) {
        Member member = service.find(me, id);
        return form(member, member.getRole(), Form.of(member), model);
    }

    @PostMapping("/{id}/edit")
    public String save(@RequestAttribute Member me, @PathVariable long id, @ModelAttribute("form") Form form, Model model,
                       RedirectAttributes redirect) {
        try {
            service.update(me, id, form);
        } catch (ProblemException e) {
            Member member = service.find(me, id);
            model.addAttribute("problem", e.getMessage());
            return form(member, member.getRole(), form, model);
        }
        redirect.addFlashAttribute("notice", "The details are saved.");
        return "redirect:/dashboard/network/" + id + "?tab=profile";
    }

    /** The same form creates (member is null) and edits. */
    private static String form(Member member, Role level, Form form, Model model) {
        model.addAttribute("member", member);
        model.addAttribute("form", form);
        model.addAttribute("level", level);
        model.addAttribute("states", MemberService.STATES.keySet());
        return "dashboard/member-form";
    }

    /** Everything about one member. Tabs: members (the level below), payments, wallet, profile. */
    @GetMapping("/{id}")
    public String show(@RequestAttribute Member me, @PathVariable long id, @RequestParam(defaultValue = "") String tab,
                       @ModelAttribute PaymentFilter filter, Model model) {
        Member member = service.find(me, id);
        Role below = member.getRole().child();
        String open = switch (tab) {
            case "payments", "wallet", "profile" -> tab;
            default -> below == null ? "payments" : "members";
        };
        LocalDate today = LocalDate.now();
        var monthStart = today.withDayOfMonth(1).atStartOfDay();
        model.addAttribute("member", member);
        model.addAttribute("above", service.between(me, member));
        model.addAttribute("below", below);
        model.addAttribute("tab", open);
        model.addAttribute("mine", me.isParentOf(member));
        model.addAttribute("canManage", service.canManage(me, member));
        model.addAttribute("today", payments.paidSince(member.getPath(), today.atStartOfDay()));
        model.addAttribute("month", payments.paidSince(member.getPath(), monthStart));
        model.addAttribute("total", payments.paidSince(member.getPath(), LocalDate.of(2000, 1, 1).atStartOfDay()));
        model.addAttribute("counts", stats.of(member.getPath(), List.of(member)).get(id));
        switch (open) {
            case "members" -> {
                var found = members.search(member.getPath(), below, null, filter.q(), PageRequest.of(filter.page(), PAGE_SIZE));
                model.addAttribute("members", found);
                model.addAttribute("stats", stats.of(member.getPath(), found.getContent()));
                model.addAttribute("q", filter.q());
            }
            case "payments" -> {
                filter.addTo(model, payments, member.getPath(), me);
                model.addAttribute("billers", payments.paidPerBiller(member.getPath(), monthStart, PageRequest.of(0, 5)));
            }
            case "wallet" -> {
                model.addAttribute("entries", wallet.statement(id, filter.page(), PAGE_SIZE));
                model.addAttribute("transferReference", "TR" + Codes.random(14));
            }
            default -> { }
        }
        return "dashboard/member";
    }

    @PostMapping("/{id}/transfer")
    public String transfer(@RequestAttribute Member me, @PathVariable long id, @RequestParam BigDecimal amount,
                           @RequestParam(defaultValue = "false") boolean takeBack, @RequestParam(defaultValue = "") String note,
                           @RequestParam String reference, RedirectAttributes redirect) {
        wallet.transfer(me.getId(), id, amount, takeBack, note.length() > 80 ? note.substring(0, 80) : note, reference);
        redirect.addFlashAttribute("notice", takeBack ? "The balance was taken back." : "The balance was sent.");
        return "redirect:/dashboard/network/" + id + "?tab=wallet";
    }

    @PostMapping("/{id}/active")
    public String setActive(@RequestAttribute Member me, @PathVariable long id, @RequestParam boolean active,
                            RedirectAttributes redirect) {
        service.setActive(me, id, active);
        redirect.addFlashAttribute("notice", active ? "The member can log in again." : "The member is blocked and cannot log in.");
        return "redirect:/dashboard/network/" + id + "?tab=profile";
    }

    @PostMapping("/{id}/password")
    public String resetPassword(@RequestAttribute Member me, @PathVariable long id, RedirectAttributes redirect) {
        return showLogin(service.resetPassword(me, id), redirect);
    }

    @PostMapping("/{id}/eko-code")
    public String setEkoCode(@RequestAttribute Member me, @PathVariable long id, @RequestParam String ekoUserCode,
                             RedirectAttributes redirect) {
        service.setEkoUserCode(me, id, ekoUserCode);
        redirect.addFlashAttribute("notice", "The Eko user code is saved.");
        return "redirect:/dashboard/network/" + id + "?tab=profile";
    }

    /** The password is shown once on the next page and is not kept anywhere. */
    private static String showLogin(Created created, RedirectAttributes redirect) {
        redirect.addFlashAttribute("newPassword", created.password());
        return "redirect:/dashboard/network/" + created.member().getId();
    }
}
