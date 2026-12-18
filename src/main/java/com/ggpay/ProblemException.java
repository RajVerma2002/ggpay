package com.ggpay;

/** Something the person can understand or fix. The message is safe to show on the page. */
public class ProblemException extends RuntimeException {
    public ProblemException(String message) {
        super(message);
    }
}
