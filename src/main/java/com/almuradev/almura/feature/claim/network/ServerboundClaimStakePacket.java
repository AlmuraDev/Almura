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
 * The Claim Builder's Stake: the claim's type (a {@link ClientboundClaimVisualPacket} type), bounds (both corners inclusive; the height only
 * counts for cuboid claims) and name.
 */
public final class ServerboundClaimStakePacket implements Message {

    public byte kind;
    public boolean cuboid;
    public int minX, minY, minZ, maxX, maxY, maxZ;
    public String name;

    public ServerboundClaimStakePacket() {
    }

    public ServerboundClaimStakePacket(final byte kind, final boolean cuboid, final int minX, final int minY, final int minZ, final int maxX,
        final int maxY, final int maxZ, final String name) {
        this.kind = kind;
        this.cuboid = cuboid;
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
        this.name = name;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.kind = buf.readByte();
        this.cuboid = buf.readBoolean();
        this.minX = buf.readInteger();
        this.minY = buf.readInteger();
        this.minZ = buf.readInteger();
        this.maxX = buf.readInteger();
        this.maxY = buf.readInteger();
        this.maxZ = buf.readInteger();
        this.name = buf.readString();
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeByte(this.kind);
        buf.writeBoolean(this.cuboid);
        buf.writeInteger(this.minX);
        buf.writeInteger(this.minY);
        buf.writeInteger(this.minZ);
        buf.writeInteger(this.maxX);
        buf.writeInteger(this.maxY);
        buf.writeInteger(this.maxZ);
        buf.writeString(this.name);
    }
}
