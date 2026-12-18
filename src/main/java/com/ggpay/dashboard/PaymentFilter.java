package com.ggpay.dashboard;

import java.time.LocalDate;
import java.util.EnumSet;

import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.ui.Model;

import com.ggpay.bbps.BbpsPayment.Status;
import com.ggpay.bbps.BbpsPaymentRepository;
import com.ggpay.member.Member;
import com.ggpay.member.Role;

/** The filter row above every list of payments. Empty fields mean "all". */
public record PaymentFilter(Status status, String q,
                            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                            Integer page) {

    private static final int PAGE_SIZE = 25;

    public PaymentFilter {
        q = q == null ? "" : q.trim();
        page = page == null || page < 0 ? 0 : page;
    }

    public boolean isUsed() {
        return status != null || !q.isEmpty() || from != null || to != null;
    }

    /** The customer's name and mobile are for the retailer who served them and for the admin. */
    static boolean showCustomer(Member me) {
        return me.getRole() == Role.RETAILER || me.getRole() == Role.ADMIN;
    }

    /** Adds the payments of everyone below "path" and their total to the page. */
    void addTo(Model model, BbpsPaymentRepository payments, String path, Member me) {
        var start = (from == null ? LocalDate.of(2000, 1, 1) : from).atStartOfDay();
        var end = (to == null ? LocalDate.now() : to).plusDays(1).atStartOfDay();
        boolean customers = showCustomer(me);
        model.addAttribute("payments", payments.search(path, status, q, customers, start, end, PageRequest.of(page, PAGE_SIZE)));
        model.addAttribute("paid", payments.searchPaid(path, status, q, customers, start, end));
        model.addAttribute("filter", this);
        model.addAttribute("showCustomer", customers);
        model.addAttribute("paymentStatuses", EnumSet.of(Status.SUCCESS, Status.PENDING, Status.FAILED, Status.REFUND_PENDING, Status.REFUNDED));
    }
}
