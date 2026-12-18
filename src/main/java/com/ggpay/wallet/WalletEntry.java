package com.ggpay.wallet;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.ggpay.member.Member;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** One line in a member's wallet statement. Entries are only added, never changed. */
@Entity
@Table(name = "wallet_entry",
        uniqueConstraints = @UniqueConstraint(columnNames = {"member_id", "type", "reference"}))
public class WalletEntry {

    public enum Type {
        RECEIVED("Balance received"),
        SENT("Balance sent"),
        TAKEN_BACK("Balance taken back"),
        RETURNED("Balance returned"),
        BILL_PAYMENT("Bill payment"),
        REFUND("Refund");

        private final String label;

        Type(String label) {
            this.label = label;
        }

        public String getLabel() { return label; }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Member member;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Type type;

    /** Above zero when money came in, below zero when it went out. */
    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal balanceAfter;

    @Column(nullable = false, length = 20)
    private String reference;

    @Column(nullable = false, length = 250)
    private String note;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    protected WalletEntry() {}

    WalletEntry(Member member, Type type, BigDecimal amount, BigDecimal balanceAfter, String reference, String note) {
        this.member = member;
        this.type = type;
        this.amount = amount;
        this.balanceAfter = balanceAfter;
        this.reference = reference;
        this.note = note.length() <= 250 ? note : note.substring(0, 250);
    }

    public Long getId() { return id; }
    public Type getType() { return type; }
    public BigDecimal getAmount() { return amount; }
    public BigDecimal getBalanceAfter() { return balanceAfter; }
    public String getReference() { return reference; }
    public String getNote() { return note; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
