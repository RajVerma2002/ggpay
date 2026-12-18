package com.ggpay;

import java.security.SecureRandom;
import java.util.stream.Collectors;

/** Random codes without look-alike characters (no 0/O, 1/I). */
public final class Codes {

    private static final String CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private Codes() {}

    public static String random(int length) {
        return RANDOM.ints(length, 0, CHARS.length()).mapToObj(i -> String.valueOf(CHARS.charAt(i)))
                .collect(Collectors.joining());
    }

    public static int digits(int count) {
        int first = (int) Math.pow(10, count - 1);
        return first + RANDOM.nextInt(9 * first);
    }
}
