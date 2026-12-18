package com.ggpay.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.ggpay.bbps.BbpsPaymentRepository.DayTotal;

/** Paid amount per day for the column chart. Days without payments are included. */
public record DayChart(List<Day> days, long top) {

    public record Day(LocalDate date, BigDecimal amount, long payments, double percent) {}

    static DayChart of(List<DayTotal> totals, LocalDate from, LocalDate to) {
        Map<LocalDate, DayTotal> byDay = totals.stream().collect(Collectors.toMap(DayTotal::getDay, Function.identity()));
        long top = roundUp(totals.stream().map(DayTotal::getAmount).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO).doubleValue());
        List<Day> days = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            DayTotal t = byDay.get(d);
            BigDecimal amount = t == null ? BigDecimal.ZERO : t.getAmount();
            days.add(new Day(d, amount, t == null ? 0 : t.getPayments(), amount.doubleValue() * 100 / top));
        }
        return new DayChart(days, top);
    }

    public boolean isEmpty() {
        return days.stream().allMatch(d -> d.payments() == 0);
    }

    /** The next clean axis value that halves well: 1,000, 2,000, 4,000, 5,000, 10,000 ... */
    private static long roundUp(double max) {
        long unit = 100;
        while (true) {
            for (int step : new int[] {1, 2, 4, 5}) {
                if (unit * step >= max) {
                    return unit * step;
                }
            }
            unit *= 10;
        }
    }
}
