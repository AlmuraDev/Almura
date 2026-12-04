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
 * The Claim Manager's messages, as 3.5's claim packets: the claim each player stands in (for the HUD and the window), opening the window,
 * claim outlines, and the window's changes. Changes act on the claim the player stands in, as 3.5's did. Only a server with GriefDefender
 * sends any.
 */
public final class ClaimMessages {

    private static final int MAX_TEXT = 256;

    private ClaimMessages() {
    }

    /**
     * The claim the player stands in, as 3.5's {@code ClientboundClaimDataPacket}. {@code kind} is one of the constants here; its name is
     * empty when the claim has none. Money values are as GriefDefender keeps them.
     */
    public record ClientboundData(int kind, String name, String owner, String greeting, String farewell, String created, String claimType,
        int size, boolean forSale, double salePrice, boolean denyMessages, double taxRate, double taxes, double blockCost, double taxBalance,
        int flags, boolean killMonsters) implements CustomPacketPayload {

        // No claim (a world GriefDefender leaves alone)
        public static final int NONE = 0;
        public static final int WILDERNESS = 1;
        public static final int TOWN = 2;
        public static final int ADMIN = 3;
        public static final int BASIC = 4;
        public static final int SUBDIVISION = 5;
        public static final int OTHER = 6;

        public static final ClientboundData EMPTY = new ClientboundData(NONE, "", "", "", "", "", "", 0, false, 0, true, 0, 0, 0, 0, 0, false);

        public static final Type<ClientboundData> TYPE = AlmuraNetwork.type("claim_data");
        public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundData> CODEC = StreamCodec.of((buf, data) -> {
            buf.writeVarInt(data.kind);
            buf.writeUtf(data.name);
            buf.writeUtf(data.owner);
            buf.writeUtf(data.greeting);
            buf.writeUtf(data.farewell);
            buf.writeUtf(data.created);
            buf.writeUtf(data.claimType);
            buf.writeVarInt(data.size);
            buf.writeBoolean(data.forSale);
            buf.writeDouble(data.salePrice);
            buf.writeBoolean(data.denyMessages);
            buf.writeDouble(data.taxRate);
            buf.writeDouble(data.taxes);
            buf.writeDouble(data.blockCost);
            buf.writeDouble(data.taxBalance);
            buf.writeVarInt(data.flags);
            buf.writeBoolean(data.killMonsters);
        }, buf -> new ClientboundData(buf.readVarInt(), buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readUtf(),
            buf.readUtf(), buf.readVarInt(), buf.readBoolean(), buf.readDouble(), buf.readBoolean(), buf.readDouble(), buf.readDouble(),
            buf.readDouble(), buf.readDouble(), buf.readVarInt(), buf.readBoolean()));

        public boolean wilderness() {
            return this.kind == WILDERNESS;
        }

        @Override
        public Type<ClientboundData> type() {
            return TYPE;
        }
    }

    /**
     * Opens the Claim Manager: whether the player owns the claim, is trusted to manage it, or is a GriefDefender administrator.
     */
    public record ClientboundOpen(boolean owner, boolean trusted, boolean admin) implements CustomPacketPayload {

        public static final Type<ClientboundOpen> TYPE = AlmuraNetwork.type("claim_open");
        public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundOpen> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, ClientboundOpen::owner, ByteBufCodecs.BOOL, ClientboundOpen::trusted, ByteBufCodecs.BOOL, ClientboundOpen::admin,
            ClientboundOpen::new);

        @Override
        public Type<ClientboundOpen> type() {
            return TYPE;
        }
    }

    /**
     * The claim outlines to draw, as 3.5's {@code ClientboundClaimVisualPacket}; none clears them.
     */
    public record ClientboundVisuals(List<Box> boxes) implements CustomPacketPayload {

        public static final Type<ClientboundVisuals> TYPE = AlmuraNetwork.type("claim_visuals");
        public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundVisuals> CODEC = StreamCodec.composite(
            Box.CODEC.apply(ByteBufCodecs.list()), ClientboundVisuals::boxes, ClientboundVisuals::new);

        @Override
        public Type<ClientboundVisuals> type() {
            return TYPE;
        }
    }

    /**
     * A claim's bounds in block coordinates, both corners inclusive; {@code type} is a {@link ClientboundData} kind.
     */
    public record Box(int type, boolean cuboid, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

        public static final StreamCodec<FriendlyByteBuf, Box> CODEC = StreamCodec.of((buf, box) -> {
            buf.writeVarInt(box.type);
            buf.writeBoolean(box.cuboid);
            buf.writeInt(box.minX);
            buf.writeInt(box.minY);
            buf.writeInt(box.minZ);
            buf.writeInt(box.maxX);
            buf.writeInt(box.maxY);
            buf.writeInt(box.maxZ);
        }, buf -> new Box(buf.readVarInt(), buf.readBoolean(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(),
            buf.readInt()));
    }

    /**
     * The player asks to open the Claim Manager (the Features menu).
     */
    public record ServerboundOpen() implements CustomPacketPayload {

        public static final Type<ServerboundOpen> TYPE = AlmuraNetwork.type("claim_open_request");
        public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundOpen> CODEC = StreamCodec.unit(new ServerboundOpen());

        @Override
        public Type<ServerboundOpen> type() {
            return TYPE;
        }
    }

    /**
     * The window's Save: the claim's name, greeting and farewell.
     */
    public record ServerboundSave(String name, String greeting, String farewell) implements CustomPacketPayload {

        public static final Type<ServerboundSave> TYPE = AlmuraNetwork.type("claim_save");
        public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundSave> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(MAX_TEXT), ServerboundSave::name, ByteBufCodecs.stringUtf8(MAX_TEXT), ServerboundSave::greeting,
            ByteBufCodecs.stringUtf8(MAX_TEXT), ServerboundSave::farewell, ServerboundSave::new);

        @Override
        public Type<ServerboundSave> type() {
            return TYPE;
        }
    }

    /**
     * One of the window's actions on the claim: {@code action} is one of the constants here, {@code value} and {@code price} what it takes.
     * {@code option} names a Flags checkbox for {@link #FLAG}.
     */
    public record ServerboundAction(int action, String option, boolean value, double price) implements CustomPacketPayload {

        public static final int FOR_SALE = 0;
        public static final int SET_SPAWN = 1;
        public static final int ABANDON = 2;
        public static final int FLAG = 3;
        public static final int DENY_MESSAGES = 4;
        public static final int VISUALS = 5;

        public static final Type<ServerboundAction> TYPE = AlmuraNetwork.type("claim_action");
        public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundAction> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ServerboundAction::action, ByteBufCodecs.stringUtf8(64), ServerboundAction::option,
            ByteBufCodecs.BOOL, ServerboundAction::value, ByteBufCodecs.DOUBLE, ServerboundAction::price, ServerboundAction::new);

        public static ServerboundAction of(final int action, final boolean value) {
            return new ServerboundAction(action, "", value, 0);
        }

        @Override
        public Type<ServerboundAction> type() {
            return TYPE;
        }
    }
}
