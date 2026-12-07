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
 * The Resize tab's Apply: the claim's new bounds, both corners inclusive.
 */
public final class ServerboundClaimResizePacket implements Message {

    public int minX, minY, minZ, maxX, maxY, maxZ;

    public ServerboundClaimResizePacket() {
    }

    public ServerboundClaimResizePacket(final int minX, final int minY, final int minZ, final int maxX, final int maxY, final int maxZ) {
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.minX = buf.readInteger();
        this.minY = buf.readInteger();
        this.minZ = buf.readInteger();
        this.maxX = buf.readInteger();
        this.maxY = buf.readInteger();
        this.maxZ = buf.readInteger();
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeInteger(this.minX);
        buf.writeInteger(this.minY);
        buf.writeInteger(this.minZ);
        buf.writeInteger(this.maxX);
        buf.writeInteger(this.maxY);
        buf.writeInteger(this.maxZ);
    }
}
