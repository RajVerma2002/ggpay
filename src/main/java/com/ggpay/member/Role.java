package com.ggpay.member;

/** The business chain, from top to bottom. Each level creates and funds only the level below it. */
public enum Role {

    ADMIN("Admin", "Admins", "AD"),
    MASTER_DISTRIBUTOR("Master Distributor", "Master Distributors", "MD"),
    DISTRIBUTOR("Distributor", "Distributors", "DT"),
    /** Serves the customer. */
    RETAILER("Retailer", "Retailers", "RT");

    private final String label;
    private final String plural;
    private final String prefix;

    Role(String label, String plural, String prefix) {
        this.label = label;
        this.plural = plural;
        this.prefix = prefix;
    }

    /** The level this one creates and funds, or null for a retailer. */
    public Role child() {
        return this == RETAILER ? null : values()[ordinal() + 1];
    }

    public boolean isAbove(Role other) {
        return ordinal() < other.ordinal();
    }

    public String getLabel() { return label; }
    public String getPlural() { return plural; }
    public String getPrefix() { return prefix; }
}
