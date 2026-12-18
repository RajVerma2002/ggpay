package com.ggpay.member;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import com.ggpay.ProblemException;
import com.ggpay.mail.BrevoMailer;
import com.ggpay.mail.MailSettings;

import jakarta.servlet.http.HttpSession;

/**
 * The second login step: after the right password, a 6-digit code goes to the member's email.
 * The code is kept only as a hash in the session of the browser that gave the password.
 */
@Service
public class LoginCodes {

    /** Waiting for the code; kept in the session. */
    public record Pending(String username, String email, String salt, String hash, Instant expires, Instant sentAt,
                          int attempts, int sends) implements Serializable {

        public long secondsUntilResend() {
            return Math.max(0, Duration.between(Instant.now(), sentAt.plus(RESEND_AFTER)).toSeconds());
        }

        /** "ra****@gmail.com" */
        public String maskedEmail() {
            int at = email.indexOf('@');
            return email.substring(0, Math.min(2, at)) + "****" + email.substring(at);
        }
    }

    private static final String KEY = "ggpay.loginCode";
    private static final Duration VALID_FOR = Duration.ofMinutes(10);
    private static final Duration RESEND_AFTER = Duration.ofSeconds(60);
    private static final int MAX_ATTEMPTS = 5;
    private static final int MAX_SENDS = 4;
    private static final int LOCK_AFTER = 5;
    private static final int LOCK_MINUTES = 15;
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a");

    private final MailSettings mail;
    private final BrevoMailer mailer;
    private final MemberRepository members;
    private final String brand;
    private final String phone;
    private final SecureRandom random = new SecureRandom();

    public LoginCodes(MailSettings mail, BrevoMailer mailer, MemberRepository members,
                      @Value("${ggpay.site.brand:GGPAY}") String brand,
                      @Value("${ggpay.site.phone}") String phone) {
        this.mail = mail;
        this.mailer = mailer;
        this.members = members;
        this.brand = brand;
        this.phone = phone;
    }

    public boolean isEnabled() {
        return mail.isEnabled();
    }

    /** Sends the first code after the right password. */
    public void start(HttpSession session, Member member) {
        session.removeAttribute(KEY);
        if (member.getEmail() == null) {
            throw new ProblemException(member.getRole() == Role.ADMIN
                    ? "No email is set for the admin login code. Set GGPAY_ADMIN_EMAIL on the server."
                    : "Your account has no email for the login code. Please ask " + member.getParent().getShopName()
                            + " to add your email.");
        }
        session.setAttribute(KEY, send(member.getUsername(), member.getEmail(), member.getOwnerName(), 0, 1));
    }

    /** A new code for the same login. */
    public void resend(HttpSession session) {
        Pending p = pending(session);
        if (p.secondsUntilResend() > 0) {
            throw new ProblemException("Please wait " + p.secondsUntilResend() + " seconds before asking for a new code.");
        }
        if (p.sends() >= MAX_SENDS) {
            session.removeAttribute(KEY);
            throw new ProblemException("Too many codes asked. Please log in again.");
        }
        Member m = members.findByUsername(p.username()).orElseThrow(() -> new ProblemException("Please log in again."));
        session.setAttribute(KEY, send(p.username(), p.email(), m.getOwnerName(), p.attempts(), p.sends() + 1));
    }

    /** Returns the username when the code is right. Wrong codes also count towards locking the login. */
    public String verify(HttpSession session, String code) {
        Pending p = pending(session);
        if (Instant.now().isAfter(p.expires())) {
            session.removeAttribute(KEY);
            throw new ProblemException("The code has expired. Please log in again.");
        }
        String typed = code == null ? "" : code.replaceAll("\\s", "");
        if (MessageDigest.isEqual(hash(p.salt(), typed).getBytes(StandardCharsets.UTF_8),
                p.hash().getBytes(StandardCharsets.UTF_8))) {
            session.removeAttribute(KEY);
            return p.username();
        }
        members.countFailedLogin(p.username());
        members.lockAfter(LOCK_AFTER, LocalDateTime.now().plusMinutes(LOCK_MINUTES));
        if (p.attempts() + 1 >= MAX_ATTEMPTS) {
            session.removeAttribute(KEY);
            throw new ProblemException("Too many wrong codes. Please log in again.");
        }
        session.setAttribute(KEY, new Pending(p.username(), p.email(), p.salt(), p.hash(), p.expires(), p.sentAt(),
                p.attempts() + 1, p.sends()));
        throw new ProblemException("This code is not right. Please check the latest email and try again.");
    }

    /** The login waiting for its code in this session, or null. */
    public Pending waiting(HttpSession session) {
        return session == null ? null : (Pending) session.getAttribute(KEY);
    }

    private Pending pending(HttpSession session) {
        Pending p = waiting(session);
        if (p == null) {
            throw new ProblemException("Please log in again.");
        }
        return p;
    }

    private Pending send(String username, String email, String name, int attempts, int sends) {
        String code = String.format("%06d", random.nextInt(1_000_000));
        String salt = Long.toHexString(random.nextLong());
        String when = LocalDateTime.now(ZoneId.of("Asia/Kolkata")).format(WHEN);
        String safeName = HtmlUtils.htmlEscape(name);
        mailer.send(email, name, "Your " + brand + " login code",
                """
                <div style="font-family:Arial,sans-serif;max-width:480px;margin:auto;border:1px solid #e1e7ef;border-radius:12px;overflow:hidden;color:#16243a">
                  <div style="background:#0c2340;color:#ffffff;padding:18px 24px;font-size:20px;font-weight:bold">%s</div>
                  <div style="padding:24px">
                    <p style="font-size:16px;margin:0 0 12px">Hello %s,</p>
                    <p style="font-size:16px;margin:0">Your login code is:</p>
                    <p style="font-size:34px;font-weight:bold;letter-spacing:8px;margin:18px 0;color:#0365d3">%s</p>
                    <p style="font-size:15px;color:#4c5b73;margin:0 0 12px">It works for 10 minutes. Login started on %s IST.</p>
                    <p style="font-size:15px;color:#4c5b73;margin:0">Never share this code. %s staff will never ask for it.
                    If you did not try to log in, change your password and tell the person who manages your account.</p>
                  </div>
                  <div style="background:#f4f7fb;border-top:1px solid #e1e7ef;padding:14px 24px;font-size:14px;color:#4c5b73">Need help? Call or WhatsApp %s</div>
                </div>""".formatted(brand, safeName, code, when, brand, HtmlUtils.htmlEscape(phone)),
                """
                Hello %s,

                Your %s login code is: %s

                It works for 10 minutes. Login started on %s IST.
                Never share this code. If you did not try to log in, change your password.

                Need help? Call or WhatsApp %s""".formatted(name, brand, code, when, phone));
        Instant now = Instant.now();
        return new Pending(username, email, salt, hash(salt, code), now.plus(VALID_FOR), now, attempts, sends);
    }

    private static String hash(String salt, String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest((salt + ":" + code).getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
