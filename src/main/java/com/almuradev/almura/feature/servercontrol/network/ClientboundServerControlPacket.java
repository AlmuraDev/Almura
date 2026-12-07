/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.network;

import org.spongepowered.api.network.ChannelBuf;
import org.spongepowered.api.network.Message;

import java.util.ArrayList;
import java.util.List;

/**
 * Server Control's view of the server: whether the whitelist is on, who is on it, how many players may be online and how many are, the MOTD, Nucleus's login message (when
 * Nucleus is installed; its lines split by a newline) (its lines split by a newline, colours as
 * {@code &} codes), and what became of the last change (empty when there was none).
 */
public final class ClientboundServerControlPacket implements Message {

    public boolean whitelist;
    public List<Player> players;
    public int maxPlayers, online;
    public String motd, loginMessage, message;
    public boolean nucleus, success;

    public ClientboundServerControlPacket() {
    }

    public ClientboundServerControlPacket(final boolean whitelist, final List<Player> players, final int maxPlayers, final int online,
        final String motd, final boolean nucleus, final String loginMessage, final boolean success, final String message) {
        this.whitelist = whitelist;
        this.players = players;
        this.maxPlayers = maxPlayers;
        this.online = online;
        this.motd = motd;
        this.nucleus = nucleus;
        this.loginMessage = loginMessage;
        this.success = success;
        this.message = message;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.whitelist = buf.readBoolean();
        final int count = buf.readInteger();
        this.players = new ArrayList<>(Math.max(0, Math.min(count, 4096)));
        for (int i = 0; i < count; i++) {
            this.players.add(new Player(buf.readString(), buf.readString(), buf.readBoolean()));
        }
        this.maxPlayers = buf.readInteger();
        this.online = buf.readInteger();
        this.motd = buf.readString();
        this.nucleus = buf.readBoolean();
        this.loginMessage = buf.readString();
        this.success = buf.readBoolean();
        this.message = buf.readString();
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeBoolean(this.whitelist);
        buf.writeInteger(this.players.size());
        for (final Player player : this.players) {
            buf.writeString(player.id);
            buf.writeString(player.name);
            buf.writeBoolean(player.online);
        }
        buf.writeInteger(this.maxPlayers);
        buf.writeInteger(this.online);
        buf.writeString(this.motd);
        buf.writeBoolean(this.nucleus);
        buf.writeString(this.loginMessage);
        buf.writeBoolean(this.success);
        buf.writeString(this.message);
    }

    /**
     * A player on the whitelist: their UUID, their name, and whether they're online.
     */
    public static final class Player {

        public final String id, name;
        public final boolean online;

        public Player(final String id, final String name, final boolean online) {
            this.id = id;
            this.name = name;
            this.online = online;
        }
    }
}
