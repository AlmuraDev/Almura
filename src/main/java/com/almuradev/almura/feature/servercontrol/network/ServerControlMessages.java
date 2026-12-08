/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.network;

import com.almuradev.almura.network.AlmuraNetwork;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.List;

/**
 * Server Control's and World Control's messages, as 3.5's packets: an administrator's window for the server's whitelist, player limit,
 * MOTD and Nucleus login message, one for its worlds, and the F12 menu's clear weather and 7am buttons.
 */
public final class ServerControlMessages {

    // The longest value an action carries (the login message, all its lines)
    private static final int MAX_VALUE = 2048, MAX_TEXT = 256;

    private ServerControlMessages() {
    }

    /**
     * One of Server Control's actions: {@code action} is one of the constants here, {@code value} what it takes.
     */
    public record ServerboundServerControl(int action, String value) implements CustomPacketPayload {

        public static final int OPEN = 0, WHITELIST = 1, ADD = 2, REMOVE = 3, MOTD = 4, MAX_PLAYERS = 5, LOGIN_MESSAGE = 6;
        // The F12 menu's quick buttons, for the world the administrator is in; answered in chat
        public static final int CLEAR_WEATHER = 7, MORNING = 8;

        public static final Type<ServerboundServerControl> TYPE = AlmuraNetwork.type("server_control_action");
        public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundServerControl> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ServerboundServerControl::action, ByteBufCodecs.stringUtf8(MAX_VALUE), ServerboundServerControl::value,
            ServerboundServerControl::new);

        @Override
        public Type<ServerboundServerControl> type() {
            return TYPE;
        }
    }

    /**
     * A player on the whitelist: their UUID, name and whether they're online.
     */
    public record WhitelistEntry(String id, String name, boolean online) {

        public static final StreamCodec<FriendlyByteBuf, WhitelistEntry> CODEC = StreamCodec.of((buf, entry) -> {
            buf.writeUtf(entry.id, 64);
            buf.writeUtf(entry.name, 64);
            buf.writeBoolean(entry.online);
        }, buf -> new WhitelistEntry(buf.readUtf(64), buf.readUtf(64), buf.readBoolean()));
    }

    /**
     * Opens (or refreshes) Server Control: whether the whitelist is on and who is on it, the player limit and how many are online, the MOTD
     * (with {@code &} colour codes), Nucleus's login message when Nucleus is installed, and what to tell the administrator.
     */
    public record ClientboundServerControl(boolean whitelist, List<WhitelistEntry> players, int maxPlayers, int online, String motd,
        boolean nucleus, String loginMessage, boolean success, String message) implements CustomPacketPayload {

        public static final Type<ClientboundServerControl> TYPE = AlmuraNetwork.type("server_control");
        public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundServerControl> CODEC = StreamCodec.of((buf, data) -> {
            buf.writeBoolean(data.whitelist);
            WhitelistEntry.CODEC.apply(ByteBufCodecs.list()).encode(buf, data.players);
            buf.writeVarInt(data.maxPlayers);
            buf.writeVarInt(data.online);
            buf.writeUtf(data.motd, MAX_VALUE);
            buf.writeBoolean(data.nucleus);
            buf.writeUtf(data.loginMessage, MAX_VALUE * 4);
            buf.writeBoolean(data.success);
            buf.writeUtf(data.message, MAX_TEXT);
        }, buf -> new ClientboundServerControl(buf.readBoolean(), WhitelistEntry.CODEC.apply(ByteBufCodecs.list()).decode(buf), buf.readVarInt(),
            buf.readVarInt(), buf.readUtf(MAX_VALUE), buf.readBoolean(), buf.readUtf(MAX_VALUE * 4), buf.readBoolean(), buf.readUtf(MAX_TEXT)));

        @Override
        public Type<ClientboundServerControl> type() {
            return TYPE;
        }
    }

    /**
     * One of World Control's actions on a world (by its key, such as {@code minecraft:overworld}).
     */
    public record ServerboundWorldControl(int action, String world) implements CustomPacketPayload {

        public static final int OPEN = 0, LOAD = 1, TELEPORT = 2, AUTOLOAD_ON = 3, AUTOLOAD_OFF = 4;

        public static final Type<ServerboundWorldControl> TYPE = AlmuraNetwork.type("world_control_action");
        public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundWorldControl> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ServerboundWorldControl::action, ByteBufCodecs.stringUtf8(MAX_TEXT), ServerboundWorldControl::world,
            ServerboundWorldControl::new);

        @Override
        public Type<ServerboundWorldControl> type() {
            return TYPE;
        }
    }

    /**
     * A world the server knows of: its key and name, its kind (one of {@link ClientboundWorldControl}'s), its dimension type and generator,
     * whether Terrain Control generates it, whether it's loaded, loads when the server starts, is the default world, and its players.
     */
    public record WorldEntry(String id, String name, int kind, String dimension, String generator, boolean terrainControl, boolean loaded,
        boolean loadOnStartup, boolean isDefault, int players) {

        public static final StreamCodec<FriendlyByteBuf, WorldEntry> CODEC = StreamCodec.of((buf, world) -> {
            buf.writeUtf(world.id, MAX_TEXT);
            buf.writeUtf(world.name, MAX_TEXT);
            buf.writeVarInt(world.kind);
            buf.writeUtf(world.dimension, MAX_TEXT);
            buf.writeUtf(world.generator, MAX_TEXT);
            buf.writeBoolean(world.terrainControl);
            buf.writeBoolean(world.loaded);
            buf.writeBoolean(world.loadOnStartup);
            buf.writeBoolean(world.isDefault);
            buf.writeVarInt(world.players);
        }, buf -> new WorldEntry(buf.readUtf(MAX_TEXT), buf.readUtf(MAX_TEXT), buf.readVarInt(), buf.readUtf(MAX_TEXT), buf.readUtf(MAX_TEXT),
            buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readVarInt()));
    }

    /**
     * Opens (or refreshes) World Control: the server's worlds, and what to tell the administrator.
     */
    public record ClientboundWorldControl(List<WorldEntry> worlds, boolean success, String message) implements CustomPacketPayload {

        public static final int OVERWORLD = 0, NETHER = 1, END = 2, OTHER = 3;

        public static final Type<ClientboundWorldControl> TYPE = AlmuraNetwork.type("world_control");
        public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundWorldControl> CODEC = StreamCodec.composite(
            WorldEntry.CODEC.apply(ByteBufCodecs.list()), ClientboundWorldControl::worlds, ByteBufCodecs.BOOL, ClientboundWorldControl::success,
            ByteBufCodecs.stringUtf8(MAX_TEXT), ClientboundWorldControl::message, ClientboundWorldControl::new);

        @Override
        public Type<ClientboundWorldControl> type() {
            return TYPE;
        }
    }
}
