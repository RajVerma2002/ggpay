package com.ggpay.request;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Receives every form on the website (posted by assets/js/allinone.js). */
@RestController
public class RequestApiController {

    private final ServiceRequestService service;

    public RequestApiController(ServiceRequestService service) {
        this.service = service;
    }

    @PostMapping("/api/requests")
    public Map<String, String> submit(@RequestParam MultiValueMap<String, String> params) {
        Map<String, String> fields = new LinkedHashMap<>();
        params.forEach((key, values) -> fields.put(key, String.join(", ", values)));
        ServiceRequest saved = service.create(fields.get("_form"), fields.get("_page"), fields);
        return Map.of("reference", saved.getReference());
    }

    @ExceptionHandler(ServiceRequestService.InvalidRequestException.class)
    public ResponseEntity<Map<String, String>> invalid(ServiceRequestService.InvalidRequestException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }
}
