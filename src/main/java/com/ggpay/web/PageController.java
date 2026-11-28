package com.ggpay.web;

import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

/** Serves the public pages from templates/pages. */
@Controller
public class PageController {

    static final Set<String> PAGES = Set.of(
            "about", "services", "partner", "devices", "contact",
            "banking-services", "mobile-recharge", "travel-booking", "insurance",
            "pan-card-services", "aadhaar-services", "kyc-services", "other-services", "food-order");

    @GetMapping("/")
    public String home() {
        return "pages/index";
    }

    @GetMapping("/{page:[a-z0-9-]+}")
    public String page(@PathVariable String page) {
        if (!PAGES.contains(page)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return "pages/" + page;
    }

    /** Old static links (e.g. /insurance.html) keep working. */
    @GetMapping("/{page:[a-z0-9-]+}.html")
    public String legacy(@PathVariable String page) {
        if (page.equals("index")) {
            return "redirect:/";
        }
        if (!PAGES.contains(page)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return "redirect:/" + page;
    }
}
