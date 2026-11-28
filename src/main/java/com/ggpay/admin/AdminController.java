package com.ggpay.admin;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import com.ggpay.request.ServiceRequest;
import com.ggpay.request.ServiceRequestRepository;

/** Login-protected page listing all requests submitted on the website. */
@Controller
@RequestMapping("/admin")
public class AdminController {

    private static final int PAGE_SIZE = 50;
    private final ServiceRequestRepository repository;

    public AdminController(ServiceRequestRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public String list(@RequestParam(required = false) ServiceRequest.Status status,
                       @RequestParam(defaultValue = "0") int page, Model model) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), PAGE_SIZE);
        Page<ServiceRequest> requests = status == null
                ? repository.findAllByOrderByCreatedAtDesc(pageable)
                : repository.findByStatusOrderByCreatedAtDesc(status, pageable);
        model.addAttribute("requests", requests);
        model.addAttribute("status", status);
        model.addAttribute("statuses", ServiceRequest.Status.values());
        model.addAttribute("newCount", repository.countByStatus(ServiceRequest.Status.NEW));
        model.addAttribute("total", repository.count());
        return "admin/requests";
    }

    @PostMapping("/requests/{id}/status")
    @Transactional
    public String updateStatus(@PathVariable Long id, @RequestParam ServiceRequest.Status status,
                               @RequestParam(required = false) ServiceRequest.Status filter) {
        ServiceRequest request = repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        request.setStatus(status);
        return filter == null ? "redirect:/admin" : "redirect:/admin?status=" + filter;
    }
}
