package com.ggpay.mail;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ggpay.ProblemException;

/** Sends one email through Brevo's transactional email API (https://developers.brevo.com/reference/sendtransacemail). */
@Component
public class BrevoMailer {

    private static final Logger log = LoggerFactory.getLogger(BrevoMailer.class);
    private static final String NOT_SENT = "We could not send the email. Please try again in a minute.";

    private final MailSettings settings;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public BrevoMailer(MailSettings settings, ObjectMapper json) {
        this.settings = settings;
        this.json = json;
    }

    /** Throws ProblemException when Brevo did not accept the email. The text is never logged: it may hold a code. */
    public void send(String toEmail, String toName, String subject, String html, String text) {
        String body;
        try {
            body = json.writeValueAsString(Map.of(
                    "sender", Map.of("name", settings.getFromName(), "email", settings.getFrom()),
                    "to", List.of(Map.of("email", toEmail, "name", toName)),
                    "subject", subject,
                    "htmlContent", html,
                    "textContent", text));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(settings.getApiUrl()))
                .timeout(Duration.ofSeconds(20))
                .header("api-key", settings.getBrevoApiKey())
                .header("accept", "application/json")
                .header("content-type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            log.error("Brevo could not be reached: {}", e.toString());
            throw new ProblemException(NOT_SENT);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProblemException(NOT_SENT);
        }
        if (response.statusCode() != 201 && response.statusCode() != 202) {
            // Brevo's answer says what is wrong, for example an invalid key or a sender that is not verified
            log.error("Brevo did not send the email (HTTP {}): {}", response.statusCode(),
                    response.body().length() > 300 ? response.body().substring(0, 300) : response.body());
            throw new ProblemException(NOT_SENT);
        }
    }
}
