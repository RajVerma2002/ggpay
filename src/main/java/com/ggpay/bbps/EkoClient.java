package com.ggpay.bbps;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.SSLHandshakeException;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Sends signed requests to Eko Platform Services (https://eps.eko.in/docs/how-auth-works).
 * A lookup is tried twice when the connection breaks. A payment is sent only once:
 * repeating it could pay the same bill twice.
 */
@Component
public class EkoClient {

    /** Nothing was processed: Eko refused the request (HTTP 4xx), or it could not even be sent. */
    public static class RejectedException extends RuntimeException {
        public RejectedException(String message) {
            super(message);
        }
    }

    /** No readable answer (timeout, network error, HTTP 5xx). The request may or may not have been processed. */
    public static class NoAnswerException extends RuntimeException {
        public NoAnswerException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static final Duration LOOKUP_TIME = Duration.ofSeconds(30);
    private static final Duration PAYMENT_TIME = Duration.ofSeconds(60);

    private final EkoProperties eko;
    private final ObjectMapper json;
    private final HttpClient lookups = newClient();

    public EkoClient(EkoProperties eko, ObjectMapper json) {
        this.eko = eko;
        this.json = json;
    }

    private static HttpClient newClient() {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    /** A lookup or status check. */
    public JsonNode get(String path, Map<String, ?> params) {
        String query = withAccount(params).entrySet().stream()
                .map(e -> encode(e.getKey()) + "=" + encode(String.valueOf(e.getValue())))
                .collect(Collectors.joining("&"));
        URI uri = URI.create(eko.getBaseUrl() + path + "?" + query);
        try {
            return answer(path, send(lookups, HttpRequest.newBuilder(uri).GET().timeout(LOOKUP_TIME)));
        } catch (HttpTimeoutException e) {
            throw new NoAnswerException("No answer from Eko for " + path, e);
        } catch (IOException first) {
            try {
                return answer(path, send(lookups, HttpRequest.newBuilder(uri).GET().timeout(LOOKUP_TIME)));
            } catch (IOException e) {
                throw new NoAnswerException("No answer from Eko for " + path, e);
            }
        }
    }

    /** A payment. */
    public JsonNode post(String path, Map<String, ?> params) {
        String body;
        try {
            body = json.writeValueAsString(withAccount(params));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Request could not be written as JSON", e);
        }
        // Always a new connection: an idle one may be closed on the other side without us knowing.
        try (HttpClient fresh = newClient()) {
            return answer(path, send(fresh, HttpRequest.newBuilder(URI.create(eko.getBaseUrl() + path))
                    .POST(HttpRequest.BodyPublishers.ofString(body)).timeout(PAYMENT_TIME)));
        } catch (ConnectException | HttpConnectTimeoutException | SSLHandshakeException e) {
            // The connection was never ready, so the payment cannot have left this server.
            throw new RejectedException("The payment network could not be reached, so nothing was paid. Please try again.");
        } catch (IOException e) {
            throw new NoAnswerException("No answer from Eko for " + path, e);
        }
    }

    /** secret-key = base64(HMAC-SHA256(timestamp, key = the base64 text of the access key)). */
    static String sign(String accessKey, String timestamp) {
        try {
            byte[] key = Base64.getEncoder().encode(accessKey.getBytes(StandardCharsets.UTF_8));
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(timestamp.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }

    private Map<String, Object> withAccount(Map<String, ?> params) {
        Map<String, Object> all = new LinkedHashMap<>(params);
        all.put("initiator_id", eko.getInitiatorId());
        all.putIfAbsent("user_code", eko.getUserCode()); // a retailer may have an own code
        return all;
    }

    private HttpResponse<String> send(HttpClient http, HttpRequest.Builder request) throws IOException {
        String timestamp = Long.toString(System.currentTimeMillis());
        request.header("developer_key", eko.getDeveloperKey())
                .header("secret-key", sign(eko.getAccessKey(), timestamp))
                .header("secret-key-timestamp", timestamp)
                .header("content-type", "application/json");
        try {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NoAnswerException("Interrupted while waiting for Eko", e);
        }
    }

    /** Messages name only the path: the full URL holds customer details and must not reach the logs. */
    private JsonNode answer(String path, HttpResponse<String> response) {
        int code = response.statusCode();
        JsonNode body = read(response.body());
        if (code >= 400 && code < 500 && code != 408 && code != 429) {
            String reason = body == null ? "" : body.path("message").asText("");
            throw new RejectedException("The payment network refused the request (HTTP " + code + ") " + reason);
        }
        if (code != 200 || body == null || !body.path("status").isNumber()) {
            throw new NoAnswerException("Unreadable answer from Eko for " + path + " (HTTP " + code + ")", null);
        }
        return body;
    }

    private JsonNode read(String body) {
        try {
            return json.readTree(body);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
