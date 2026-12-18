package com.ggpay.member;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** The area of one master distributor and everyone below. Created when the admin first uses it. */
@Entity
@Table(name = "district", uniqueConstraints = @UniqueConstraint(columnNames = {"state", "name"}))
public class District {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** State letters and a number, such as GJ001. Our own code, not a government one. */
    @Column(nullable = false, unique = true, length = 10)
    private String code;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(nullable = false, length = 60)
    private String state;

    protected District() {}

    District(String code, String name, String state) {
        this.code = code;
        this.name = name;
        this.state = state;
    }

    public Long getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getState() { return state; }
}
