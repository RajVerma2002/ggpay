package com.ggpay.dashboard;

import java.net.URI;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.ggpay.ProblemException;

import jakarta.servlet.http.HttpServletRequest;

/** Base for dashboard pages: a problem is shown on the page the person came from. */
public abstract class PanelController {

    @ExceptionHandler(ProblemException.class)
    public String problem(ProblemException e, HttpServletRequest request, RedirectAttributes redirect) {
        redirect.addFlashAttribute("problem", e.getMessage());
        return "redirect:" + (request.getMethod().equals("GET") ? "/dashboard" : previousPage(request));
    }

    /** Only the path of the previous page is used, so this cannot lead to another website. */
    private static String previousPage(HttpServletRequest request) {
        try {
            URI from = URI.create(String.valueOf(request.getHeader("Referer")));
            String path = from.getRawPath();
            if (path != null && (path.startsWith("/dashboard") || path.startsWith("/admin"))) {
                return path + (from.getRawQuery() == null ? "" : "?" + from.getRawQuery());
            }
        } catch (IllegalArgumentException e) {
            // not a usable address
        }
        return "/dashboard";
    }
}
