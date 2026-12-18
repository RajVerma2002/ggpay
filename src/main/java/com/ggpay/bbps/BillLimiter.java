package com.ggpay.bbps;

import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

/** Limits how many bills visitors can look up, because every lookup uses our Eko account. */
@Component
class BillLimiter {

    private static final long WINDOW_MS = 10 * 60 * 1000;
    private static final int PER_VISITOR = 15;
    private static final int ALL_VISITORS = 300;

    private final Map<String, Integer> counts = new HashMap<>();
    private long windowStart;
    private int total;

    synchronized boolean allow(String ip) {
        long now = System.currentTimeMillis();
        if (now - windowStart > WINDOW_MS) {
            windowStart = now;
            total = 0;
            counts.clear();
        }
        return ++total <= ALL_VISITORS && counts.merge(ip, 1, Integer::sum) <= PER_VISITOR;
    }
}
