/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.network;

import org.spongepowered.api.network.ChannelBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * Reading and writing what several claim packets share: claim boxes, lists of names, and what the Claim Builder and the Resize tab are told
 * about a player's limits.
 */
public final class ClaimBufs {

    private ClaimBufs() {
    }

    public static void writeBox(final ChannelBuf buf, final ClientboundClaimVisualPacket.Box box) {
        buf.writeByte(box.type);
        buf.writeBoolean(box.cuboid);
        buf.writeInteger(box.minX);
        buf.writeInteger(box.minY);
        buf.writeInteger(box.minZ);
        buf.writeInteger(box.maxX);
        buf.writeInteger(box.maxY);
        buf.writeInteger(box.maxZ);
    }

    public static ClientboundClaimVisualPacket.Box readBox(final ChannelBuf buf) {
        return new ClientboundClaimVisualPacket.Box(buf.readByte(), buf.readBoolean(), buf.readInteger(), buf.readInteger(), buf.readInteger(),
            buf.readInteger(), buf.readInteger(), buf.readInteger());
    }

    public static void writeBoxes(final ChannelBuf buf, final List<ClientboundClaimVisualPacket.Box> boxes) {
        buf.writeInteger(boxes.size());
        for (final ClientboundClaimVisualPacket.Box box : boxes) {
            writeBox(buf, box);
        }
    }

    public static List<ClientboundClaimVisualPacket.Box> readBoxes(final ChannelBuf buf) {
        final int count = buf.readInteger();
        final List<ClientboundClaimVisualPacket.Box> boxes = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            boxes.add(readBox(buf));
        }
        return boxes;
    }

    public static void writeStrings(final ChannelBuf buf, final List<String> strings) {
        buf.writeInteger(strings.size());
        for (final String string : strings) {
            buf.writeString(string);
        }
    }

    public static List<String> readStrings(final ChannelBuf buf) {
        final int count = buf.readInteger();
        final List<String> strings = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            strings.add(buf.readString());
        }
        return strings;
    }

    /**
     * What a player may stake as one claim type ({@code kind}, a {@link ClientboundClaimVisualPacket} type): GriefDefender's size limits for
     * them (0 for none), how many claims of the type they have and may have (0 or less for no limit), what a block costs them and the tax
     * GriefDefender charges them for each block of the type.
     */
    public static final class TypeLimits {

        public final byte kind;
        public final int minX, minY, minZ, maxX, maxY, maxZ, used, limit;
        public final double blockCost, taxRate;

        public TypeLimits(final byte kind, final int minX, final int minY, final int minZ, final int maxX, final int maxY, final int maxZ,
            final int used, final int limit, final double blockCost, final double taxRate) {
            this.kind = kind;
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxY = maxY;
            this.maxZ = maxZ;
            this.used = used;
            this.limit = limit;
            this.blockCost = blockCost;
            this.taxRate = taxRate;
        }

        /**
         * An admin claim: no limits and no cost.
         */
        public static TypeLimits free() {
            return new TypeLimits(ClientboundClaimVisualPacket.ADMIN, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0);
        }

        void writeTo(final ChannelBuf buf) {
            buf.writeByte(this.kind);
            buf.writeInteger(this.minX);
            buf.writeInteger(this.minY);
            buf.writeInteger(this.minZ);
            buf.writeInteger(this.maxX);
            buf.writeInteger(this.maxY);
            buf.writeInteger(this.maxZ);
            buf.writeInteger(this.used);
            buf.writeInteger(this.limit);
            buf.writeDouble(this.blockCost);
            buf.writeDouble(this.taxRate);
        }

        static TypeLimits readFrom(final ChannelBuf buf) {
            return new TypeLimits(buf.readByte(), buf.readInteger(), buf.readInteger(), buf.readInteger(), buf.readInteger(), buf.readInteger(),
                buf.readInteger(), buf.readInteger(), buf.readInteger(), buf.readDouble(), buf.readDouble());
        }
    }

    /**
     * What the Claim Builder (and the Resize tab) need to check a claim as it's shaped: whether claims cost money ({@code economy}) or claim
     * blocks, whether GriefDefender counts a claim's blocks by its volume ({@code claim-block-system: VOLUME}) or its area, the player's
     * balance (negative when unknown) and claim blocks left, the world's height, the types they may stake, the claims around them, and the
     * gap GriefDefender keeps around other players' claims ({@code unclaimable-block-radius}). The server checks it all again when the claim
     * is staked or resized.
     */
    public static final class BuilderData {

        public final boolean economy, volume;
        public final double balance;
        public final int remainingBlocks, worldMinY, worldMaxY, gap;
        public final List<TypeLimits> types;
        public final List<ClientboundClaimVisualPacket.Box> nearby;

        public BuilderData(final boolean economy, final boolean volume, final double balance, final int remainingBlocks, final int worldMinY, final int worldMaxY,
            final int gap, final List<TypeLimits> types, final List<ClientboundClaimVisualPacket.Box> nearby) {
            this.economy = economy;
            this.volume = volume;
            this.balance = balance;
            this.remainingBlocks = remainingBlocks;
            this.worldMinY = worldMinY;
            this.worldMaxY = worldMaxY;
            this.gap = gap;
            this.types = types;
            this.nearby = nearby;
        }

        public void writeTo(final ChannelBuf buf) {
            buf.writeBoolean(this.economy);
            buf.writeBoolean(this.volume);
            buf.writeDouble(this.balance);
            buf.writeInteger(this.remainingBlocks);
            buf.writeInteger(this.worldMinY);
            buf.writeInteger(this.worldMaxY);
            buf.writeInteger(this.gap);
            buf.writeInteger(this.types.size());
            for (final TypeLimits type : this.types) {
                type.writeTo(buf);
            }
            writeBoxes(buf, this.nearby);
        }

        /**
         * The blocks GriefDefender charges and taxes for a claim of this size: its area, or with {@code claim-block-system: VOLUME} its
         * volume, where a 2D claim reaches from the bottom of the world to the top.
         */
        public long blocks(final int sizeX, final int sizeY, final int sizeZ) {
            return this.volume ? (long) sizeX * sizeY * sizeZ : (long) sizeX * sizeZ;
        }

        public static BuilderData readFrom(final ChannelBuf buf) {
            final boolean economy = buf.readBoolean(), volume = buf.readBoolean();
            final double balance = buf.readDouble();
            final int remaining = buf.readInteger(), minY = buf.readInteger(), maxY = buf.readInteger(), gap = buf.readInteger();
            final int count = buf.readInteger();
            final List<TypeLimits> types = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                types.add(TypeLimits.readFrom(buf));
            }
            return new BuilderData(economy, volume, balance, remaining, minY, maxY, gap, types, readBoxes(buf));
        }
    }
}
