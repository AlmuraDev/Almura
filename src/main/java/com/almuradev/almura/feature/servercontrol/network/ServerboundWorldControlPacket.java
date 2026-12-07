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
 * World Control: asks for the server's worlds ({@link #OPEN}), loads one, teleports to one, or turns on or off whether one loads when the
 * server starts.
 */
public final class ServerboundWorldControlPacket implements Message {

    public static final byte OPEN = 0, LOAD = 1, TELEPORT = 2, AUTOLOAD_ON = 3, AUTOLOAD_OFF = 4;

    public byte action;
    // The world's UUID, for every action but OPEN
    public String world;

    public ServerboundWorldControlPacket() {
    }

    public ServerboundWorldControlPacket(final byte action, final String world) {
        this.action = action;
        this.world = world;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.action = buf.readByte();
        this.world = buf.readString();
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeByte(this.action);
        buf.writeString(this.world);
    }
}
