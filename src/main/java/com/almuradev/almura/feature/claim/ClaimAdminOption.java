/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim;

import java.math.BigDecimal;

import javax.annotation.Nullable;

/**
 * The GriefDefender options the Admin Control window sets for a LuckPerms group, in display order, on its tabs. The server maps each to
 * GriefDefender's option of the same id; the client only needs the labels. Packets name them by {@link #id}.
 */
public enum ClaimAdminOption {
    // Economy
    BLOCK_COST(Tab.ECONOMY, "economy-block-cost", "Price per claim block", true, "What one claim block costs when a claim is staked or grown"),
    SELL_RETURN(Tab.ECONOMY, "economy-block-sell-return", "Sell-back per block", true, "What one claim block sells back for"),
    ABANDON_RETURN(Tab.ECONOMY, "abandon-return-ratio", "Abandon return (%%)", true,
        "Share of what the claim's blocks cost that's paid back when it's abandoned: 100%% for all, 0%% for none"),
    TAX_RATE(Tab.ECONOMY, "tax-rate", "Tax rate per block", true, "Tax charged per claim block each tax period"),
    TELEPORT_COST(Tab.ECONOMY, "player-teleport-cost", "Claim teleport cost", true, "What teleporting to a claim costs"),
    // Sizes
    MIN_SIZE_X(Tab.SIZES, "min-size-x", "Minimum width (X)", false, "Smallest a claim may be east to west"),
    MAX_SIZE_X(Tab.SIZES, "max-size-x", "Maximum width (X)", false, "Largest a claim may be east to west; 0 for no limit"),
    MIN_SIZE_Z(Tab.SIZES, "min-size-z", "Minimum length (Z)", false, "Smallest a claim may be north to south"),
    MAX_SIZE_Z(Tab.SIZES, "max-size-z", "Maximum length (Z)", false, "Largest a claim may be north to south; 0 for no limit"),
    MIN_SIZE_Y(Tab.SIZES, "min-size-y", "Minimum height (Y)", false, "Smallest a 3D claim may be top to bottom"),
    MAX_SIZE_Y(Tab.SIZES, "max-size-y", "Maximum height (Y)", false, "Largest a 3D claim may be top to bottom; 0 for no limit"),
    MIN_LEVEL(Tab.SIZES, "min-level", "Lowest level", false, "The lowest Y a claim may reach"),
    MAX_LEVEL(Tab.SIZES, "max-level", "Highest level", false, "The highest Y a claim may reach"),
    // Limits
    CREATE_LIMIT(Tab.LIMITS, "create-limit", "Claims per player", false, "How many claims of this type a player may own; -1 for no limit"),
    MAX_CLAIMABLE(Tab.LIMITS, "max-claimable-blocks", "Max blocks per claim", false,
        "The most blocks a single claim may cover; -1 for no limit"),
    INITIAL_BLOCKS(Tab.LIMITS, "initial-blocks", "Starting claim blocks", false, "Claim blocks a new player starts with"),
    ACCRUED_PER_HOUR(Tab.LIMITS, "blocks-accrued-per-hour", "Blocks earned per hour", false, "Claim blocks a player earns per hour played"),
    MAX_ACCRUED(Tab.LIMITS, "max-accrued-blocks", "Max earned blocks", false, "The most claim blocks a player can earn by playing"),
    EXPIRATION(Tab.LIMITS, "expiration", "Expires after (days)", false,
        "Days an owner may stay offline before their claim expires; 0 for never"),
    ABANDON_DELAY(Tab.LIMITS, "abandon-delay", "Abandon delay (days)", false, "Days after staking before a claim may be abandoned");

    public enum Tab {
        ECONOMY("Economy"), SIZES("Sizes"), LIMITS("Limits");

        public final String label;

        Tab(final String label) {
            this.label = label;
        }
    }

    // The claim types an option can be set for; ALL sets it whatever the claim (and for options about the player rather than a claim)
    public static final String ALL = "global";
    public static final String[] SCOPES = {ALL, "basic", "town", "subdivision", "admin"};
    public static final String[] SCOPE_LABELS = {"All claim types", "Basic claims", "Town claims", "Subdivisions", "Admin claims"};

    public final Tab tab;
    public final String id, label, tooltip;
    // Takes a decimal (money and ratios) rather than a whole number
    public final boolean decimal;

    ClaimAdminOption(final Tab tab, final String id, final String label, final boolean decimal, final String tooltip) {
        this.tab = tab;
        this.id = id;
        this.label = label;
        this.decimal = decimal;
        this.tooltip = tooltip;
    }

    /**
     * Whether the option is a ratio shown and typed as a percentage (GriefDefender's 1.0 is 100%).
     */
    public boolean percent() {
        return this == ABANDON_RETURN;
    }

    /**
     * The value as Admin Control shows it: a ratio as a percentage, anything else as GriefDefender holds it.
     */
    public String show(final String value) {
        if (!this.percent() || value.isEmpty()) {
            return value;
        }
        try {
            return new BigDecimal(value.trim()).movePointRight(2).stripTrailingZeros().toPlainString() + "%";
        } catch (final NumberFormatException e) {
            return value;
        }
    }

    /**
     * The value as typed into Admin Control, as GriefDefender holds it: a percentage (with or without its %) as a ratio.
     */
    public String store(final String typed) {
        final String value = typed.trim();
        if (!this.percent() || value.isEmpty()) {
            return value;
        }
        try {
            return new BigDecimal(value.endsWith("%") ? value.substring(0, value.length() - 1).trim() : value).movePointLeft(2)
                .stripTrailingZeros().toPlainString();
        } catch (final NumberFormatException e) {
            // Sent as it is, for the server to refuse
            return value;
        }
    }

    @Nullable
    public static ClaimAdminOption byId(final String id) {
        for (final ClaimAdminOption option : values()) {
            if (option.id.equals(id)) {
                return option;
            }
        }
        return null;
    }

    public static boolean isScope(final String scope) {
        for (final String known : SCOPES) {
            if (known.equals(scope)) {
                return true;
            }
        }
        return false;
    }

    public static String scopeLabel(final String scope) {
        for (int i = 0; i < SCOPES.length; i++) {
            if (SCOPES[i].equals(scope)) {
                return SCOPE_LABELS[i];
            }
        }
        return scope;
    }
}
