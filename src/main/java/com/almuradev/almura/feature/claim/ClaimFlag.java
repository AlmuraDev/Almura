/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim;

/**
 * The checkboxes in the Claim Manager's Flags section, in display order, as 3.5's. Checked means the claim is protected from it. The server
 * maps each to GriefDefender flags; the client only needs the labels. Messages carry them as a bitmask of {@link #bit()}, so new ones go at
 * the end.
 */
public enum ClaimFlag {
    PREVENT_MONSTERS("Prevent Monsters", "Stops monsters spawning in this claim or hurting players in it"),
    PREVENT_PVP("Prevent PvP", "Stops players fighting each other in this claim"),
    PREVENT_EXPLOSIONS("Prevent Explosions", "Stops explosions breaking blocks in this claim"),
    PREVENT_FIRE_SPREAD("Prevent Fire Spread", "Stops fire spreading, and lava starting fires, in this claim"),
    PREVENT_ENDERMAN_GRIEF("Prevent Enderman Griefing", "Stops endermen picking up or placing blocks in this claim"),
    // Visitors: players the claim doesn't trust (anyone it trusts gets past these, as GriefDefender checks them)
    KEEP_OUT("Keep Visitors Out", "Stops players this claim doesn't trust walking into it"),
    NO_ITEM_PICKUP("No Item Pickup", "Stops players this claim doesn't trust picking up items in it"),
    PROTECT_ANIMALS("Protect Animals", "Stops players who aren't trusted to build here hurting animals in this claim"),
    // Environment
    STOP_LIQUID_FLOW("Stop Liquid Flow", "Stops water and lava flowing in this claim, unless a player trusted to build here placed it"),
    STOP_TRAMPLING("Stop Crop Trampling", "Stops farmland (and turtle eggs) being trampled by mobs or untrusted players"),
    STOP_MOB_GRIEF("Stop Mob Griefing", "Stops any monster breaking, changing or placing blocks in this claim");

    /** Where the first box of the Flags tab's second column, and its headings, go. */
    public static final ClaimFlag FIRST_VISITOR = KEEP_OUT, FIRST_ENVIRONMENT = STOP_LIQUID_FLOW;

    /** The Flags option that isn't a GriefDefender flag: Almura removes monsters from the claim itself. */
    public static final String KILL_MONSTERS = "KILL_MONSTERS";

    public final String label;
    public final String tooltip;

    ClaimFlag(final String label, final String tooltip) {
        this.label = label;
        this.tooltip = tooltip;
    }

    public int bit() {
        return 1 << this.ordinal();
    }

    public boolean in(final int flags) {
        return (flags & this.bit()) != 0;
    }
}
