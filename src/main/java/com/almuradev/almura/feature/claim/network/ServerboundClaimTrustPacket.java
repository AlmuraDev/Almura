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
 * Adds or removes a trust on the claim the player stands in: a player by name (or "everyone"), or a LuckPerms group, at a level.
 */
public final class ServerboundClaimTrustPacket implements Message {

    public static final int ACCESSOR = 0;
    public static final int CONTAINER = 1;
    public static final int BUILDER = 2;
    public static final int MANAGER = 3;

    public boolean add, group;
    public String name;
    public int level;

    public ServerboundClaimTrustPacket() {
    }

    public ServerboundClaimTrustPacket(final boolean add, final boolean group, final String name, final int level) {
        this.add = add;
        this.group = group;
        this.name = name;
        this.level = level;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.add = buf.readBoolean();
        this.group = buf.readBoolean();
        this.name = buf.readString();
        this.level = buf.readInteger();
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeBoolean(this.add);
        buf.writeBoolean(this.group);
        buf.writeString(this.name);
        buf.writeInteger(this.level);
    }
}
