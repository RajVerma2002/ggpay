package com.ggpay.bbps;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import com.ggpay.member.Member;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * A bill and what happened to its payment. It belongs to the retailer who served the customer,
 * or to nobody when the customer asked for it on the website (then the admin pays it).
 */
@Entity
@Table(name = "bbps_payment", indexes = {@Index(columnList = "createdAt"), @Index(columnList = "memberPath")})
public class BbpsPayment {

    public enum Status {
        /** Bill shown, not paid or confirmed yet. */
        DRAFT,
        /** Sent from the website, waiting for the admin to collect the money and pay. */
        REQUESTED,
        /** Payment is being sent to Eko right now. */
        PROCESSING,
        /** Sent, but the result is not known. Never pay again from here: check the status. */
        PENDING,
        SUCCESS, FAILED, REFUND_PENDING, REFUNDED, CANCELLED
    }

    private static final int LOG_LENGTH = 4000;
    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm:ss");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    private Member member;

    /** Copy of the retailer's path, so a whole network's payments are found by its prefix. */
    @Column(length = 80)
    private String memberPath;

    /** Our number, given to the customer. */
    @Column(nullable = false, unique = true, length = 20)
    private String reference;

    /** Sent to Eko as client_ref_id. Every payment attempt gets a new one. */
    @Column(unique = true, length = 20)
    private String clientRefId;

    /** Eko's transaction id. Not unique: the sandbox always returns the same one. */
    @Column(length = 40)
    private String tid;

    @Column(nullable = false)
    private int category;

    @Column(nullable = false)
    private int billerId;

    @Column(nullable = false, length = 200)
    private String billerName;

    /** The biller's own fields (account number and so on) as JSON: field name to value. */
    @Column(nullable = false, length = 4000)
    private String fields;

    /** What the customer's number is called by this biller, such as "Consumer Number", and the number itself. */
    @Column(length = 100)
    private String accountLabel;

    @Column(length = 100)
    private String account;

    @Column(nullable = false, length = 60)
    private String customerName;

    @Column(nullable = false, length = 10)
    private String mobile;

    /** True when the amount came from the biller, so it must be paid exactly. */
    @Column(nullable = false)
    private boolean billFetched;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(length = 200)
    private String nameOnBill;

    @Column(length = 40)
    private String dueDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;

    @Column(length = 500)
    private String message;

    /** Every step with its reference numbers, newest first. */
    @Column(length = LOG_LENGTH)
    private String log = "";

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    /** Moves to a new status and writes it to the log with the current reference numbers. */
    public void record(Status newStatus, String newMessage) {
        status = newStatus;
        message = cut(newMessage, 500);
        updatedAt = LocalDateTime.now();
        String line = updatedAt.format(LOG_TIME) + "  " + newStatus + "  Rs " + amount.toPlainString()
                + (clientRefId == null ? "" : "  ref " + clientRefId)
                + (tid == null ? "" : "  tid " + tid) + "  " + message + "\n";
        log = cut(line + log, LOG_LENGTH);
    }

    private static String cut(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    public Long getId() { return id; }
    public Member getMember() { return member; }
    public void setMember(Member member) {
        this.member = member;
        this.memberPath = member.getPath();
    }
    public String getAccountLabel() { return accountLabel; }
    public String getAccount() { return account; }
    public void setAccount(String label, String value) {
        this.accountLabel = cut(label, 100);
        this.account = value;
    }
    public String getReference() { return reference; }
    public void setReference(String reference) { this.reference = reference; }
    public String getClientRefId() { return clientRefId; }
    public String getTid() { return tid; }
    public void setTid(String tid) { this.tid = tid; }
    public int getCategory() { return category; }
    public void setCategory(int category) { this.category = category; }
    public int getBillerId() { return billerId; }
    public void setBillerId(int billerId) { this.billerId = billerId; }
    public String getBillerName() { return billerName; }
    public void setBillerName(String billerName) { this.billerName = cut(billerName, 200); }
    public String getFields() { return fields; }
    public void setFields(String fields) { this.fields = fields; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }
    public String getMobile() { return mobile; }
    public void setMobile(String mobile) { this.mobile = mobile; }
    public boolean isBillFetched() { return billFetched; }
    public void setBillFetched(boolean billFetched) { this.billFetched = billFetched; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public String getNameOnBill() { return nameOnBill; }
    public void setNameOnBill(String nameOnBill) { this.nameOnBill = cut(nameOnBill, 200); }
    public String getDueDate() { return dueDate; }
    public void setDueDate(String dueDate) { this.dueDate = cut(dueDate, 40); }
    public Status getStatus() { return status; }
    public String getMessage() { return message; }
    public String getLog() { return log; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
