package com.ggpay.bbps;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Eko (EPS) account details from application.properties (ggpay.eko.*).
 * Bill payment stays switched off until every credential is set.
 * Templates read it as ${@eko.enabled}.
 */
@Component("eko")
@ConfigurationProperties(prefix = "ggpay.eko")
public class EkoProperties {

    private String baseUrl = "";
    private String developerKey = "";
    private String accessKey = "";
    private String initiatorId = "";
    private String userCode = "";

    public boolean isEnabled() {
        return !baseUrl.isBlank() && !developerKey.isBlank() && !accessKey.isBlank()
                && !initiatorId.isBlank() && !userCode.isBlank();
    }

    /** True on Eko's production server, where payments use real money. */
    public boolean isLive() {
        return baseUrl.contains("//api.eko.in/");
    }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl.trim(); }
    public String getDeveloperKey() { return developerKey; }
    public void setDeveloperKey(String developerKey) { this.developerKey = developerKey.trim(); }
    public String getAccessKey() { return accessKey; }
    public void setAccessKey(String accessKey) { this.accessKey = accessKey.trim(); }
    public String getInitiatorId() { return initiatorId; }
    public void setInitiatorId(String initiatorId) { this.initiatorId = initiatorId.trim(); }
    public String getUserCode() { return userCode; }
    public void setUserCode(String userCode) { this.userCode = userCode.trim(); }
}
