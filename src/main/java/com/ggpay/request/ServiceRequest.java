package com.ggpay.request;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

/** A form submitted on the website (service request, quote, partner application, order...). */
@Entity
@Table(name = "service_request", indexes = @Index(columnList = "createdAt"))
public class ServiceRequest {

    public enum Status { NEW, IN_PROGRESS, DONE, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20)
    private String reference;

    @Column(nullable = false, length = 60)
    private String form;

    @Column(length = 120)
    private String page;

    @Column(length = 120)
    private String name;

    @Column(length = 15)
    private String mobile;

    @Column(length = 160)
    private String email;

    @Column(length = 160)
    private String service;

    @Column(length = 8000)
    private String details;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.NEW;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public String getReference() { return reference; }
    public void setReference(String reference) { this.reference = reference; }
    public String getForm() { return form; }
    public void setForm(String form) { this.form = form; }
    public String getPage() { return page; }
    public void setPage(String page) { this.page = page; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getMobile() { return mobile; }
    public void setMobile(String mobile) { this.mobile = mobile; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getService() { return service; }
    public void setService(String service) { this.service = service; }
    public String getDetails() { return details; }
    public void setDetails(String details) { this.details = details; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
