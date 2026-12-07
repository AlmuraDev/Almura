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

/**
 * Asks to change the type (basic, town or admin) of the claim the player stands in; for GriefDefender administrators only.
 */
public final class ServerboundClaimTypePacket implements Message {

    public double x, y, z;
    public String worldName;
    public String type;

    public ServerboundClaimTypePacket() {
    }

    public ServerboundClaimTypePacket(final double x, final double y, final double z, final String worldName, final String type) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.worldName = worldName;
        this.type = type;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.x = buf.readDouble();
        this.y = buf.readDouble();
        this.z = buf.readDouble();
        this.worldName = buf.readString();
        this.type = buf.readString();
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeDouble(this.x);
        buf.writeDouble(this.y);
        buf.writeDouble(this.z);
        buf.writeString(this.worldName);
        buf.writeString(this.type);
    }
}
