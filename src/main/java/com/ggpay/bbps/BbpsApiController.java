package com.ggpay.bbps;

import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ggpay.ProblemException;

import jakarta.servlet.http.HttpServletRequest;

/** Bill lookup for the website (used by assets/js/bbps.js). Nothing here can pay a bill. */
@RestController
@RequestMapping("/api/bbps")
public class BbpsApiController {

    private final BbpsService service;
    private final BillLimiter limiter;

    BbpsApiController(BbpsService service, BillLimiter limiter) {
        this.service = service;
        this.limiter = limiter;
    }

    @GetMapping("/categories")
    public List<BbpsService.Category> categories() {
        return service.categories();
    }

    @GetMapping("/billers")
    public List<BbpsService.Biller> billers(@RequestParam int category) {
        return service.billers(category);
    }

    @GetMapping("/billers/{billerId}")
    public BbpsService.BillForm form(@PathVariable int billerId, @RequestParam int category) {
        return service.form(category, billerId);
    }

    @PostMapping("/bills")
    public BbpsService.BillView createBill(@RequestBody BbpsService.BillRequest bill, HttpServletRequest http) {
        if (!limiter.allow(http.getRemoteAddr())) {
            throw new ProblemException("Too many bill lookups. Please try again in 10 minutes.");
        }
        return service.createBill(bill, http.getRemoteAddr(), null);
    }

    @PostMapping("/bills/{reference}/confirm")
    public Map<String, String> confirm(@PathVariable String reference) {
        service.confirm(reference);
        return Map.of("reference", reference);
    }

    @ExceptionHandler(ProblemException.class)
    public ResponseEntity<Map<String, String>> problem(ProblemException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }
}
