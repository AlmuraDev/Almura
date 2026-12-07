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
 * Whether the claim the Claim Builder sent was staked, and what to tell the player.
 */
public final class ClientboundClaimBuilderResultPacket implements Message {

    public boolean success;
    public String message;

    public ClientboundClaimBuilderResultPacket() {
    }

    public ClientboundClaimBuilderResultPacket(final boolean success, final String message) {
        this.success = success;
        this.message = message;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.success = buf.readBoolean();
        this.message = buf.readString();
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeBoolean(this.success);
        buf.writeString(this.message);
    }
}
