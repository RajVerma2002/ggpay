package com.ggpay.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.ggpay.bbps.BbpsPaymentRepository;
import com.ggpay.member.Member;
import com.ggpay.member.MemberRepository;
import com.ggpay.member.MemberRepository.ChildCount;

/** How many members each listed partner has below, and what their retailers paid this month. */
@Component
public class NetworkStats {

    public record Row(long distributors, long retailers, long payments, BigDecimal amount) {}

    private final MemberRepository members;
    private final BbpsPaymentRepository payments;

    public NetworkStats(MemberRepository members, BbpsPaymentRepository payments) {
        this.members = members;
        this.payments = payments;
    }

    /** One row per member id. "path" is the network all these members belong to. */
    public Map<Long, Row> of(String path, Collection<Member> list) {
        if (list.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = list.stream().map(Member::getId).toList();
        Map<Long, Long> children = count(members.countChildren(ids));
        Map<Long, Long> grandchildren = count(members.countGrandchildren(ids));
        var paid = payments.paidPerRetailer(path, LocalDate.now().withDayOfMonth(1).atStartOfDay());

        Map<Long, Row> rows = new HashMap<>();
        for (Member m : list) {
            long number = 0;
            BigDecimal amount = BigDecimal.ZERO;
            for (var p : paid) {
                if (p.getPath().startsWith(m.getPath())) {
                    number += p.getPayments();
                    amount = amount.add(p.getAmount());
                }
            }
            long below = children.getOrDefault(m.getId(), 0L);
            rows.put(m.getId(), switch (m.getRole()) {
                case MASTER_DISTRIBUTOR -> new Row(below, grandchildren.getOrDefault(m.getId(), 0L), number, amount);
                default -> new Row(0, below, number, amount);
            });
        }
        return rows;
    }

    /** The members with the most business this month first. */
    public static List<Member> top(List<Member> list, Map<Long, Row> rows, int limit) {
        return list.stream().sorted(Comparator.comparing((Member m) -> rows.get(m.getId()).amount()).reversed())
                .limit(limit).toList();
    }

    private static Map<Long, Long> count(List<ChildCount> counts) {
        return counts.stream().collect(Collectors.toMap(ChildCount::getId, ChildCount::getMembers));
    }
}
