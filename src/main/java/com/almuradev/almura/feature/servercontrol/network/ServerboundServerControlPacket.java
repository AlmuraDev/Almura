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

/**
 * Server Control: asks for the server's whitelist, MOTD and player limit ({@link #OPEN}), or changes one of them.
 */
public final class ServerboundServerControlPacket implements Message {

    public static final byte OPEN = 0, WHITELIST = 1, ADD = 2, REMOVE = 3, MOTD = 4, MAX_PLAYERS = 5, LOGIN_MESSAGE = 6;
    // From the F12 menu, for the world the administrator is in: clear weather, and 7 in the morning
    public static final byte CLEAR_WEATHER = 7, MORNING = 8;

    // Longer than a MOTD, a login message or a player name needs to be
    private static final int MAX_VALUE = 2048;

    public byte action;
    // WHITELIST: "true" or "false"; ADD: a player's name; REMOVE: their UUID; MOTD: the MOTD, its lines split by a newline;
    // MAX_PLAYERS: how many players may be online at once; LOGIN_MESSAGE: Nucleus's login message, its lines split by a newline
    public String value;

    public ServerboundServerControlPacket() {
    }

    public ServerboundServerControlPacket(final byte action, final String value) {
        this.action = action;
        this.value = value;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.action = buf.readByte();
        final String value = buf.readString();
        this.value = value.length() > MAX_VALUE ? value.substring(0, MAX_VALUE) : value;
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeByte(this.action);
        buf.writeString(this.value);
    }
}
