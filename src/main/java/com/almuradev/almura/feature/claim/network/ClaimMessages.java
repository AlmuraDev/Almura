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
import java.util.Map;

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
     * empty when the claim has none. Money values are as GriefDefender keeps them; {@code size} is in claim blocks. {@code abandonRefund} is
     * what abandoning the claim pays its owner back, or {@link #NO_ECONOMY} when claims cost claim blocks rather than money.
     */
    public record ClientboundData(int kind, String name, String owner, String greeting, String farewell, String created, String claimType,
        int size, boolean forSale, double salePrice, boolean denyMessages, double taxRate, double taxes, double blockCost, double taxBalance,
        int flags, boolean killMonsters, double abandonRefund) implements CustomPacketPayload {

        // No claim (a world GriefDefender leaves alone)
        public static final int NONE = 0;
        public static final int WILDERNESS = 1;
        public static final int TOWN = 2;
        public static final int ADMIN = 3;
        public static final int BASIC = 4;
        public static final int SUBDIVISION = 5;
        public static final int OTHER = 6;
        public static final double NO_ECONOMY = -1;

        public static final ClientboundData EMPTY = new ClientboundData(NONE, "", "", "", "", "", "", 0, false, 0, true, 0, 0, 0, 0, 0, false, 0);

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
            buf.writeDouble(data.abandonRefund);
        }, buf -> new ClientboundData(buf.readVarInt(), buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readUtf(),
            buf.readUtf(), buf.readVarInt(), buf.readBoolean(), buf.readDouble(), buf.readBoolean(), buf.readDouble(), buf.readDouble(),
            buf.readDouble(), buf.readDouble(), buf.readVarInt(), buf.readBoolean(), buf.readDouble()));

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
        // Opens the Claim Builder (from the wilderness)
        public static final int BUILDER = 6;
        // Asks for what the Resize and Trust tabs show
        public static final int RESIZE_INFO = 7;
        public static final int TRUST_INFO = 8;
        // Administrators: changes the claim's type to {@code option} (basic, town or admin)
        public static final int CHANGE_TYPE = 9;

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

    // ---- The Claim Builder

    /**
     * What the player may stake as one claim type ({@code kind}, a {@link ClientboundData} kind): GriefDefender's size limits for them (0
     * for none), how many claims of the type they have and may have (0 or less for no limit), and what a block costs them.
     */
    public record TypeLimits(int kind, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int used, int limit, double blockCost) {

        public static final StreamCodec<FriendlyByteBuf, TypeLimits> CODEC = StreamCodec.of((buf, limits) -> {
            buf.writeVarInt(limits.kind);
            buf.writeVarInt(limits.minX);
            buf.writeVarInt(limits.minY);
            buf.writeVarInt(limits.minZ);
            buf.writeVarInt(limits.maxX);
            buf.writeVarInt(limits.maxY);
            buf.writeVarInt(limits.maxZ);
            buf.writeVarInt(limits.used);
            buf.writeVarInt(limits.limit);
            buf.writeDouble(limits.blockCost);
        }, buf -> new TypeLimits(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
            buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readDouble()));
    }

    /**
     * Opens the Claim Builder: whether claims cost money ({@code economy}) or claim blocks, the player's balance (negative when unknown) and
     * claim blocks left, the world's height, the types they may stake, the claims around them, and the gap GriefDefender keeps around other
     * players' claims ({@code unclaimable-block-radius}), so the window can check a claim as it's shaped. The server checks it again when it's
     * staked.
     */
    public record ClientboundBuilder(boolean economy, double balance, int remainingBlocks, int worldMinY, int worldMaxY, int gap,
        List<TypeLimits> types, List<Box> nearby) implements CustomPacketPayload {

        public static final Type<ClientboundBuilder> TYPE = AlmuraNetwork.type("claim_builder");
        public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundBuilder> CODEC = StreamCodec.of((buf, data) -> {
            buf.writeBoolean(data.economy);
            buf.writeDouble(data.balance);
            buf.writeVarInt(data.remainingBlocks);
            buf.writeInt(data.worldMinY);
            buf.writeInt(data.worldMaxY);
            buf.writeVarInt(data.gap);
            TypeLimits.CODEC.apply(ByteBufCodecs.list()).encode(buf, data.types);
            Box.CODEC.apply(ByteBufCodecs.list()).encode(buf, data.nearby);
        }, buf -> new ClientboundBuilder(buf.readBoolean(), buf.readDouble(), buf.readVarInt(), buf.readInt(), buf.readInt(), buf.readVarInt(),
            TypeLimits.CODEC.apply(ByteBufCodecs.list()).decode(buf), Box.CODEC.apply(ByteBufCodecs.list()).decode(buf)));

        @Override
        public Type<ClientboundBuilder> type() {
            return TYPE;
        }
    }

    /**
     * Whether the claim the Claim Builder sent was staked, and what to tell the player.
     */
    public record ClientboundBuilderResult(boolean success, String message) implements CustomPacketPayload {

        public static final Type<ClientboundBuilderResult> TYPE = AlmuraNetwork.type("claim_builder_result");
        public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundBuilderResult> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, ClientboundBuilderResult::success, ByteBufCodecs.stringUtf8(MAX_TEXT), ClientboundBuilderResult::message,
            ClientboundBuilderResult::new);

        @Override
        public Type<ClientboundBuilderResult> type() {
            return TYPE;
        }
    }

    /**
     * The Claim Builder's Stake: the claim's type (a {@link ClientboundData} kind), bounds (both corners inclusive; the height only counts
     * for cuboid claims) and name.
     */
    public record ServerboundStake(int kind, boolean cuboid, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, String name)
        implements CustomPacketPayload {

        public static final Type<ServerboundStake> TYPE = AlmuraNetwork.type("claim_stake");
        public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundStake> CODEC = StreamCodec.of((buf, stake) -> {
            buf.writeVarInt(stake.kind);
            buf.writeBoolean(stake.cuboid);
            buf.writeInt(stake.minX);
            buf.writeInt(stake.minY);
            buf.writeInt(stake.minZ);
            buf.writeInt(stake.maxX);
            buf.writeInt(stake.maxY);
            buf.writeInt(stake.maxZ);
            buf.writeUtf(stake.name, 64);
        }, buf -> new ServerboundStake(buf.readVarInt(), buf.readBoolean(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(),
            buf.readInt(), buf.readInt(), buf.readUtf(64)));

        @Override
        public Type<ServerboundStake> type() {
            return TYPE;
        }
    }

    // ---- The Claim Manager's Resize tab

    /**
     * The claim the player stands in (its top level, which Resize changes), its subdivisions (which it must keep inside it), and what the
     * Claim Builder is told about limits, cost and the claims around it (without this one).
     */
    public record ClientboundResize(Box claim, List<Box> children, ClientboundBuilder limits) implements CustomPacketPayload {

        public static final Type<ClientboundResize> TYPE = AlmuraNetwork.type("claim_resize_info");
        public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundResize> CODEC = StreamCodec.composite(
            Box.CODEC, ClientboundResize::claim, Box.CODEC.apply(ByteBufCodecs.list()), ClientboundResize::children,
            ClientboundBuilder.CODEC, ClientboundResize::limits, ClientboundResize::new);

        @Override
        public Type<ClientboundResize> type() {
            return TYPE;
        }
    }

    /**
     * Resize's Apply: the claim's new bounds, both corners inclusive.
     */
    public record ServerboundResize(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) implements CustomPacketPayload {

        public static final Type<ServerboundResize> TYPE = AlmuraNetwork.type("claim_resize");
        public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundResize> CODEC = StreamCodec.of((buf, resize) -> {
            buf.writeInt(resize.minX);
            buf.writeInt(resize.minY);
            buf.writeInt(resize.minZ);
            buf.writeInt(resize.maxX);
            buf.writeInt(resize.maxY);
            buf.writeInt(resize.maxZ);
        }, buf -> new ServerboundResize(buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt()));

        @Override
        public Type<ServerboundResize> type() {
            return TYPE;
        }
    }

    // ---- The Claim Manager's Trust tab

    /**
     * One trust on a claim: a player (by UUID) or a LuckPerms group (by name), and its level, one of {@link ServerboundTrust}'s.
     */
    public record TrustEntry(String id, String name, boolean group, int level) {

        public static final StreamCodec<FriendlyByteBuf, TrustEntry> CODEC = StreamCodec.of((buf, entry) -> {
            buf.writeUtf(entry.id);
            buf.writeUtf(entry.name);
            buf.writeBoolean(entry.group);
            buf.writeVarInt(entry.level);
        }, buf -> new TrustEntry(buf.readUtf(), buf.readUtf(), buf.readBoolean(), buf.readVarInt()));
    }

    /**
     * The trusts of the claim the player stands in, whether they may change them (and Manager trusts, which only the owner or an
     * administrator may), and the LuckPerms groups that can be trusted.
     */
    public record ClientboundTrust(boolean canChange, boolean canChangeManagers, List<TrustEntry> entries, List<String> groups)
        implements CustomPacketPayload {

        public static final Type<ClientboundTrust> TYPE = AlmuraNetwork.type("claim_trust");
        public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundTrust> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, ClientboundTrust::canChange, ByteBufCodecs.BOOL, ClientboundTrust::canChangeManagers,
            TrustEntry.CODEC.apply(ByteBufCodecs.list()), ClientboundTrust::entries,
            ByteBufCodecs.stringUtf8(64).apply(ByteBufCodecs.list()), ClientboundTrust::groups, ClientboundTrust::new);

        @Override
        public Type<ClientboundTrust> type() {
            return TYPE;
        }
    }

    /**
     * Adds or removes a trust: a player by name (or "everyone"), or a LuckPerms group, at a level.
     */
    public record ServerboundTrust(boolean add, boolean group, String name, int level) implements CustomPacketPayload {

        public static final int ACCESSOR = 0;
        public static final int CONTAINER = 1;
        public static final int BUILDER = 2;
        public static final int MANAGER = 3;

        public static final Type<ServerboundTrust> TYPE = AlmuraNetwork.type("claim_trust_change");
        public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundTrust> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, ServerboundTrust::add, ByteBufCodecs.BOOL, ServerboundTrust::group, ByteBufCodecs.stringUtf8(64),
            ServerboundTrust::name, ByteBufCodecs.VAR_INT, ServerboundTrust::level, ServerboundTrust::new);

        @Override
        public Type<ServerboundTrust> type() {
            return TYPE;
        }
    }

    // ---- Admin Control

    /**
     * One GriefDefender option as a group has it for a claim type: its {@link com.almuradev.almura.feature.claim.ClaimAdminOption} id, the
     * group's own value (empty when it has none), the value in effect for the group (empty when there is none) and where that comes from,
     * whether it can only be set for all claim types (an option about the player rather than a claim), for all claim types the values set
     * for single claim types ("Town 5, Basic 2"; empty for none), and a value the group keeps as {@code gd_claim_default=global}, which
     * GriefDefender ignores on any group but the default one (empty for none).
     */
    public record AdminValue(String id, String value, String effective, String source, boolean allTypesOnly, String byType, String ignored) {

        public static final StreamCodec<FriendlyByteBuf, AdminValue> CODEC = StreamCodec.of((buf, value) -> {
            buf.writeUtf(value.id, 64);
            buf.writeUtf(value.value, 64);
            buf.writeUtf(value.effective, 64);
            buf.writeUtf(value.source, 64);
            buf.writeBoolean(value.allTypesOnly);
            buf.writeUtf(value.byType, MAX_TEXT);
            buf.writeUtf(value.ignored, 64);
        }, buf -> new AdminValue(buf.readUtf(64), buf.readUtf(64), buf.readUtf(64), buf.readUtf(64), buf.readBoolean(), buf.readUtf(MAX_TEXT),
            buf.readUtf(64)));
    }

    /**
     * Opens (or refreshes) Admin Control: the LuckPerms groups, the group and claim type shown, their options, and what to tell the
     * administrator (empty for nothing; {@code error} for a failure).
     */
    public record ClientboundAdmin(List<String> groups, String group, String scope, List<AdminValue> values, String message, boolean error)
        implements CustomPacketPayload {

        public static final Type<ClientboundAdmin> TYPE = AlmuraNetwork.type("claim_admin");
        public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundAdmin> CODEC = StreamCodec.of((buf, data) -> {
            ByteBufCodecs.stringUtf8(64).apply(ByteBufCodecs.list()).encode(buf, data.groups);
            buf.writeUtf(data.group, 64);
            buf.writeUtf(data.scope, 64);
            AdminValue.CODEC.apply(ByteBufCodecs.list()).encode(buf, data.values);
            buf.writeUtf(data.message, MAX_TEXT);
            buf.writeBoolean(data.error);
        }, buf -> new ClientboundAdmin(ByteBufCodecs.stringUtf8(64).apply(ByteBufCodecs.list()).decode(buf), buf.readUtf(64), buf.readUtf(64),
            AdminValue.CODEC.apply(ByteBufCodecs.list()).decode(buf), buf.readUtf(MAX_TEXT), buf.readBoolean()));

        @Override
        public Type<ClientboundAdmin> type() {
            return TYPE;
        }
    }

    /**
     * Asks for a group's options for a claim type, after setting {@code changes} (option id to value; an empty value takes the group's own
     * value away, back to what it inherits). No changes only asks.
     */
    public record ServerboundAdmin(String group, String scope, Map<String, String> changes) implements CustomPacketPayload {

        public static final Type<ServerboundAdmin> TYPE = AlmuraNetwork.type("claim_admin_change");
        public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundAdmin> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(64), ServerboundAdmin::group, ByteBufCodecs.stringUtf8(64), ServerboundAdmin::scope,
            ByteBufCodecs.map(java.util.HashMap::new, ByteBufCodecs.stringUtf8(64), ByteBufCodecs.stringUtf8(64), 64),
            ServerboundAdmin::changes, ServerboundAdmin::new);

        @Override
        public Type<ServerboundAdmin> type() {
            return TYPE;
        }
    }
}
