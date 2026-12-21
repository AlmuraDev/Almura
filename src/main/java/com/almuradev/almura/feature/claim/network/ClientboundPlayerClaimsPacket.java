/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.network;

import org.spongepowered.api.network.ChannelBuf;
import org.spongepowered.api.network.Message;

import java.util.ArrayList;
import java.util.List;

/**
 * What the Player Claims window shows: the claims the player owns, how many of each type they may have, and their money, with what
 * happened to the last thing they asked for.
 */
public final class ClientboundPlayerClaimsPacket implements Message {

    // At most this many claims or limits are read, whatever the packet says
    private static final int MAX = 4096;

    public boolean economy;
    public double balance;
    public List<Limit> limits;
    public List<Entry> claims;
    public boolean success;
    public String message;
    // A claim to offer to teleport to (its id), after it was double-clicked while the player wasn't in it; "" for none
    public String teleportPrompt = "";
    // The server's admin claims, for the Admin Claims window, rather than the player's own
    public boolean admin;
    // Whether the player may load a world by teleporting to a claim in it (server administrators only)
    public boolean canLoadWorlds;

    public ClientboundPlayerClaimsPacket() {
    }

    public ClientboundPlayerClaimsPacket(final boolean economy, final double balance, final List<Limit> limits, final List<Entry> claims,
        final boolean success, final String message) {
        this.economy = economy;
        this.balance = balance;
        this.limits = limits;
        this.claims = claims;
        this.success = success;
        this.message = message;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.economy = buf.readBoolean();
        this.balance = buf.readDouble();
        int count = buf.readInteger();
        this.limits = new ArrayList<>(Math.max(0, Math.min(count, MAX)));
        for (int i = 0; i < count; i++) {
            this.limits.add(new Limit(buf.readString(), buf.readInteger(), buf.readInteger()));
        }
        count = buf.readInteger();
        this.claims = new ArrayList<>(Math.max(0, Math.min(count, MAX)));
        for (int i = 0; i < count; i++) {
            this.claims.add(new Entry(buf.readString(), buf.readString(), buf.readString(), buf.readString(), buf.readInteger(),
                buf.readInteger(), buf.readInteger(), buf.readInteger(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readString(), buf.readBoolean(), buf.readDouble(), buf.readBoolean(), buf.readDouble()));
            this.claims.get(i).loaded = buf.readBoolean();
        }
        this.success = buf.readBoolean();
        this.message = buf.readString();
        this.teleportPrompt = buf.readString();
        this.admin = buf.readBoolean();
        this.canLoadWorlds = buf.readBoolean();
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeBoolean(this.economy);
        buf.writeDouble(this.balance);
        buf.writeInteger(this.limits.size());
        for (final Limit limit : this.limits) {
            buf.writeString(limit.type);
            buf.writeInteger(limit.count);
            buf.writeInteger(limit.limit);
        }
        buf.writeInteger(this.claims.size());
        for (final Entry claim : this.claims) {
            buf.writeString(claim.id);
            buf.writeString(claim.name);
            buf.writeString(claim.type);
            buf.writeString(claim.world);
            buf.writeInteger(claim.x);
            buf.writeInteger(claim.y);
            buf.writeInteger(claim.z);
            buf.writeInteger(claim.blocks);
            buf.writeDouble(claim.value);
            buf.writeDouble(claim.taxPerDay);
            buf.writeDouble(claim.taxOwed);
            buf.writeString(claim.taxDue);
            buf.writeBoolean(claim.forSale);
            buf.writeDouble(claim.salePrice);
            buf.writeBoolean(claim.hasSpawn);
            buf.writeDouble(claim.teleportCost);
            buf.writeBoolean(claim.loaded);
        }
        buf.writeBoolean(this.success);
        buf.writeString(this.message);
        buf.writeString(this.teleportPrompt);
        buf.writeBoolean(this.admin);
        buf.writeBoolean(this.canLoadWorlds);
    }

    /**
     * How many claims of a type the player owns, and how many GriefDefender lets them have (0 for no limit).
     */
    public static final class Limit {

        public final String type;
        public final int count, limit;

        public Limit(final String type, final int count, final int limit) {
            this.type = type;
            this.count = count;
            this.limit = limit;
        }
    }

    /**
     * One of the player's claims: where it is (its centre), its size in claim blocks, what its blocks cost, its taxes per day and the taxes
     * it owes, with the date they fell due ("" when none are owed).
     */
    public static final class Entry {

        public final String id, name, type, world, taxDue;
        public final int x, y, z, blocks;
        public final double value, taxPerDay, taxOwed, salePrice;
        public final boolean forSale;
        // Whether the claim has a spawn point to teleport to, and what teleporting there costs (negative when unknown)
        public final boolean hasSpawn;
        public final double teleportCost;
        // Whether the claim's world is loaded: until it is, GriefDefender hasn't read the claim, so its value and taxes per day are unknown,
        // its taxes can't be paid, and teleporting there loads the world
        public boolean loaded = true;

        public Entry(final String id, final String name, final String type, final String world, final int x, final int y, final int z,
            final int blocks, final double value, final double taxPerDay, final double taxOwed, final String taxDue, final boolean forSale,
            final double salePrice, final boolean hasSpawn, final double teleportCost) {
            this.id = id;
            this.name = name;
            this.type = type;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.blocks = blocks;
            this.value = value;
            this.taxPerDay = taxPerDay;
            this.taxOwed = taxOwed;
            this.taxDue = taxDue;
            this.forSale = forSale;
            this.salePrice = salePrice;
            this.hasSpawn = hasSpawn;
            this.teleportCost = teleportCost;
        }
    }
}
