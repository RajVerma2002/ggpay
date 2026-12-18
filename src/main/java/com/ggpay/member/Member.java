package com.ggpay.member;

import java.math.BigDecimal;
import java.time.LocalDateTime;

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

/** Anyone who can log in: the admin, master distributors, distributors and retailers. */
@Entity
@Table(name = "member", indexes = @Index(columnList = "path"))
public class Member {

    /** Below this a partner is shown as low on balance. */
    public static final BigDecimal LOW_BALANCE = new BigDecimal("1000");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Member ID such as RT482913. */
    @Column(nullable = false, unique = true, length = 12)
    private String code;

    /** Login name: the mobile number, or the configured name for the admin. */
    @Column(nullable = false, unique = true, length = 60)
    private String username;

    @Column(nullable = false, length = 100)
    private String passwordHash;

    @Column(nullable = false)
    private boolean mustChangePassword;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    /** The member who created and funds this one. Null only for the admin. */
    @ManyToOne(fetch = FetchType.LAZY)
    private Member parent;

    /** Codes from the admin down to this member ("ADMIN/MD1/DT1/RT1/"), so a network is found by its prefix. */
    @Column(nullable = false, length = 80)
    private String path;

    @Column(nullable = false, length = 60)
    private String ownerName;

    @Column(nullable = false, length = 100)
    private String shopName;

    @Column(length = 120)
    private String email;

    /** Same for a master distributor and everyone below. Shown with every member, so it is always loaded. */
    @ManyToOne(fetch = FetchType.EAGER)
    private District district;

    /** Town or area inside the district. */
    @Column(length = 60)
    private String city;

    @Column(length = 6)
    private String pincode;

    @Column(length = 200)
    private String address;

    @Column(length = 60)
    private String state;

    /** Eko's code for this retailer, needed for real payments. */
    @Column(length = 20)
    private String ekoUserCode;

    /**
     * Changed only by WalletService, through MemberRepository.setBalance. Saving a member never writes it
     * (updatable = false), so a profile change cannot bring back an old balance.
     * Below zero only for the admin, who issues the balance.
     */
    @Column(nullable = false, updatable = false, precision = 14, scale = 2)
    private BigDecimal balance = BigDecimal.ZERO;

    @Column(nullable = false)
    private boolean active = true;

    @Column(nullable = false)
    private int failedLogins;

    private LocalDateTime lockedUntil;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public boolean isLowOnBalance() {
        return balance.compareTo(LOW_BALANCE) < 0;
    }

    /** True when the other member is somewhere below this one. */
    public boolean isAbove(Member other) {
        return !path.equals(other.path) && other.path.startsWith(path);
    }

    public boolean isParentOf(Member other) {
        return other.parent != null && id.equals(other.parent.getId());
    }

    public Long getId() { return id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public boolean isMustChangePassword() { return mustChangePassword; }
    public void setMustChangePassword(boolean mustChangePassword) { this.mustChangePassword = mustChangePassword; }
    public Role getRole() { return role; }
    public void setRole(Role role) { this.role = role; }
    public Member getParent() { return parent; }
    public void setParent(Member parent) { this.parent = parent; }
    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public String getOwnerName() { return ownerName; }
    public void setOwnerName(String ownerName) { this.ownerName = ownerName; }
    public String getShopName() { return shopName; }
    public void setShopName(String shopName) { this.shopName = shopName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public District getDistrict() { return district; }
    public void setDistrict(District district) { this.district = district; }
    public String getPincode() { return pincode; }
    public void setPincode(String pincode) { this.pincode = pincode; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getEkoUserCode() { return ekoUserCode; }
    public void setEkoUserCode(String ekoUserCode) { this.ekoUserCode = ekoUserCode; }
    public BigDecimal getBalance() { return balance; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public int getFailedLogins() { return failedLogins; }
    public void setFailedLogins(int failedLogins) { this.failedLogins = failedLogins; }
    public LocalDateTime getLockedUntil() { return lockedUntil; }
    public void setLockedUntil(LocalDateTime lockedUntil) { this.lockedUntil = lockedUntil; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
