package com.ggpay.dashboard;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.springframework.stereotype.Component;

/** Rupee amounts for the templates: ${@money.inr(amount)}. */
@Component("money")
public class Money {

    /** 1234567.5 -> "₹12,34,567.50" */
    public String inr(BigDecimal amount) {
        String[] parts = amount.abs().setScale(2, RoundingMode.HALF_UP).toPlainString().split("\\.");
        return (amount.signum() < 0 ? "-" : "") + "\u20B9" + group(parts[0]) + "." + parts[1];
    }

    /** Short form for a chart axis: 950, 12K, 1.5L, 2Cr. */
    public String brief(long amount) {
        if (amount >= 10_000_000) {
            return trim(amount / 10_000_000.0) + "Cr";
        }
        if (amount >= 100_000) {
            return trim(amount / 100_000.0) + "L";
        }
        return amount >= 10_000 ? trim(amount / 1000.0) + "K" : group(Long.toString(amount));
    }

    /** Indian grouping: the last three digits, then pairs. */
    private static String group(String digits) {
        return digits.replaceAll("(\\d)(?=(\\d\\d)+\\d$)", "$1,");
    }

    private static String trim(double value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
}
