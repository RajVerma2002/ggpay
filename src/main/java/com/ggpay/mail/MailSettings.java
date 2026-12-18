package com.ggpay.mail;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Email through Brevo (ggpay.mail.*). While no API key is set, no email is sent
 * and the login works with the password alone.
 */
@Component
@ConfigurationProperties(prefix = "ggpay.mail")
public class MailSettings {

    private String brevoApiKey = "";
    private String from = "verify@ggpay.co.in";
    private String fromName = "GGPAY";
    private String apiUrl = "https://api.brevo.com/v3/smtp/email";

    public boolean isEnabled() {
        return !brevoApiKey.isBlank();
    }

    public String getBrevoApiKey() { return brevoApiKey; }
    public void setBrevoApiKey(String brevoApiKey) { this.brevoApiKey = brevoApiKey.trim(); }
    public String getFrom() { return from; }
    public void setFrom(String from) { this.from = from.trim(); }
    public String getFromName() { return fromName; }
    public void setFromName(String fromName) { this.fromName = fromName.trim(); }
    public String getApiUrl() { return apiUrl; }
    public void setApiUrl(String apiUrl) { this.apiUrl = apiUrl.trim(); }
}
