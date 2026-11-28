package com.ggpay.site;

import java.util.List;

import org.springframework.stereotype.Component;

/**
 * The main service groups, used by the footer and the service-page sidebar.
 * Templates read it as ${@catalog.services}.
 */
@Component("catalog")
public class ServiceCatalog {

    public record ServiceInfo(String key, String name, String shortName, String path, String icon) {}

    private final List<ServiceInfo> services = List.of(
            new ServiceInfo("banking", "Banking Services", "Banking & AEPS", "/banking-services", "fas fa-university"),
            new ServiceInfo("recharge", "Recharge & Bill Payment", "Recharge & Bills", "/mobile-recharge", "fas fa-mobile-alt"),
            new ServiceInfo("travel", "Travel & Courier", "Travel & Courier", "/travel-booking", "fas fa-plane-departure"),
            new ServiceInfo("insurance", "Insurance", "Insurance", "/insurance", "fas fa-shield-alt"),
            new ServiceInfo("pan", "PAN Card Services", "PAN Card", "/pan-card-services", "far fa-id-card"),
            new ServiceInfo("aadhaar", "Aadhaar Services", "Aadhaar", "/aadhaar-services", "fas fa-fingerprint"),
            new ServiceInfo("kyc", "KYC Services", "KYC", "/kyc-services", "fas fa-user-check"),
            new ServiceInfo("more", "Gold, Gift Cards & More", "Gold, Gift Cards & More", "/other-services", "fas fa-coins"),
            new ServiceInfo("food", "Food Order", "Food Order", "/food-order", "fas fa-utensils"));

    public List<ServiceInfo> getServices() {
        return services;
    }
}
