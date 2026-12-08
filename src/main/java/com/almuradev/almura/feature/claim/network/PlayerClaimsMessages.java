/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.network;

import com.almuradev.almura.network.AlmuraNetwork;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.List;

/**
 * The Player Claims and Admin Claims windows' messages, as 3.5's: the claims a player owns (or the server's admin claims), how many of each
 * type they may have, their money, and paying taxes and teleporting from the list.
 */
public final class PlayerClaimsMessages {

    private static final int MAX_TEXT = 256;

    private PlayerClaimsMessages() {
    }

    /**
     * How many claims of a type the player owns, and how many GriefDefender lets them have (0 for no limit).
     */
    public record Limit(String type, int count, int limit) {

        public static final StreamCodec<FriendlyByteBuf, Limit> CODEC = StreamCodec.of((buf, limit) -> {
            buf.writeUtf(limit.type, 64);
            buf.writeVarInt(limit.count);
            buf.writeVarInt(limit.limit);
        }, buf -> new Limit(buf.readUtf(64), buf.readVarInt(), buf.readVarInt()));
    }

    /**
     * One claim: where it is (its centre, at its lowest corner's height), its size in claim blocks, what its blocks cost, its taxes per day
     * and the taxes it owes, with the date they fell due ("" when none are owed), its sale, whether it has a spawn point and what teleporting
     * there costs (negative when unknown). {@code loaded} is false for a claim in a world that isn't loaded: GriefDefender hasn't read it, so
     * its value and taxes per day are unknown, its taxes can't be paid, and teleporting there loads the world.
     */
    public record Entry(String id, String name, String type, String world, int x, int y, int z, int blocks, double value, double taxPerDay,
        double taxOwed, String taxDue, boolean forSale, double salePrice, boolean hasSpawn, double teleportCost, boolean loaded) {

        public static final StreamCodec<FriendlyByteBuf, Entry> CODEC = StreamCodec.of((buf, entry) -> {
            buf.writeUtf(entry.id, 64);
            buf.writeUtf(entry.name, MAX_TEXT);
            buf.writeUtf(entry.type, 64);
            buf.writeUtf(entry.world, MAX_TEXT);
            buf.writeInt(entry.x);
            buf.writeInt(entry.y);
            buf.writeInt(entry.z);
            buf.writeVarInt(entry.blocks);
            buf.writeDouble(entry.value);
            buf.writeDouble(entry.taxPerDay);
            buf.writeDouble(entry.taxOwed);
            buf.writeUtf(entry.taxDue, 64);
            buf.writeBoolean(entry.forSale);
            buf.writeDouble(entry.salePrice);
            buf.writeBoolean(entry.hasSpawn);
            buf.writeDouble(entry.teleportCost);
            buf.writeBoolean(entry.loaded);
        }, buf -> new Entry(buf.readUtf(64), buf.readUtf(MAX_TEXT), buf.readUtf(64), buf.readUtf(MAX_TEXT), buf.readInt(), buf.readInt(),
            buf.readInt(), buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readUtf(64), buf.readBoolean(),
            buf.readDouble(), buf.readBoolean(), buf.readDouble(), buf.readBoolean()));
    }

    /**
     * Opens (or refreshes) the window: whether claims cost money, the player's balance, their limits, the claims, what happened to the last
     * thing they asked for, a claim to offer to teleport to (its id; "" for none), whether it lists the server's admin claims, and whether
     * the player is a GriefDefender administrator (who alone may teleport to a claim in a world that isn't loaded, which loads it).
     */
    public record ClientboundPlayerClaims(boolean economy, double balance, List<Limit> limits, List<Entry> claims, boolean success,
        String message, String teleportPrompt, boolean admin, boolean administrator) implements CustomPacketPayload {

        public static final Type<ClientboundPlayerClaims> TYPE = AlmuraNetwork.type("player_claims");
        public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundPlayerClaims> CODEC = StreamCodec.of((buf, data) -> {
            buf.writeBoolean(data.economy);
            buf.writeDouble(data.balance);
            Limit.CODEC.apply(ByteBufCodecs.list(16)).encode(buf, data.limits);
            Entry.CODEC.apply(ByteBufCodecs.list(4096)).encode(buf, data.claims);
            buf.writeBoolean(data.success);
            buf.writeUtf(data.message, MAX_TEXT);
            buf.writeUtf(data.teleportPrompt, 64);
            buf.writeBoolean(data.admin);
            buf.writeBoolean(data.administrator);
        }, buf -> new ClientboundPlayerClaims(buf.readBoolean(), buf.readDouble(), Limit.CODEC.apply(ByteBufCodecs.list(16)).decode(buf),
            Entry.CODEC.apply(ByteBufCodecs.list(4096)).decode(buf), buf.readBoolean(), buf.readUtf(MAX_TEXT), buf.readUtf(64),
            buf.readBoolean(), buf.readBoolean()));

        @Override
        public Type<ClientboundPlayerClaims> type() {
            return TYPE;
        }
    }

    /**
     * From the window: open it, pay the taxes one claim owes or all of them, teleport to a claim, or open a claim double-clicked in the
     * list. {@code claim} is its id; {@code admin} is from the Admin Claims window rather than Player Claims.
     */
    public record ServerboundPlayerClaims(int action, String claim, boolean admin) implements CustomPacketPayload {

        public static final int OPEN = 0;
        public static final int PAY = 1;
        public static final int PAY_ALL = 2;
        public static final int TELEPORT = 3;
        // A claim double-clicked in the list: Claim Management when the player stands in it, otherwise an offer to teleport there
        public static final int OPEN_CLAIM = 4;

        public static final Type<ServerboundPlayerClaims> TYPE = AlmuraNetwork.type("player_claims_action");
        public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundPlayerClaims> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ServerboundPlayerClaims::action, ByteBufCodecs.stringUtf8(64), ServerboundPlayerClaims::claim,
            ByteBufCodecs.BOOL, ServerboundPlayerClaims::admin, ServerboundPlayerClaims::new);

        @Override
        public Type<ServerboundPlayerClaims> type() {
            return TYPE;
        }
    }
}
