package com.ggpay.site;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Brand and contact details from application.properties (ggpay.site.*).
 * Templates read it as ${@site.brand}, ${@site.phone}, ...
 */
@Component("site")
@ConfigurationProperties(prefix = "ggpay.site")
public class SiteProperties {

    private String brand = "GGPAY";
    private String tagline = "";
    private String phone = "";
    private String phoneHref = "";
    private String whatsapp = "";
    private String email = "";
    private String address = "";
    private String hours = "";
    private String logoDark = "/assets/images/aio/ggpay-logo-dark.png";
    private String logoLight = "/assets/images/aio/ggpay-logo-light.png";

    public String getBrand() { return brand; }
    public void setBrand(String brand) { this.brand = brand; }
    public String getTagline() { return tagline; }
    public void setTagline(String tagline) { this.tagline = tagline; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getPhoneHref() { return phoneHref; }
    public void setPhoneHref(String phoneHref) { this.phoneHref = phoneHref; }
    public String getWhatsapp() { return whatsapp; }
    public void setWhatsapp(String whatsapp) { this.whatsapp = whatsapp; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getHours() { return hours; }
    public void setHours(String hours) { this.hours = hours; }
    public String getLogoDark() { return logoDark; }
    public void setLogoDark(String logoDark) { this.logoDark = logoDark; }
    public String getLogoLight() { return logoLight; }
    public void setLogoLight(String logoLight) { this.logoLight = logoLight; }
}
