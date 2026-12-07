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
 * Opens the Claim Builder ("Stake your Claim") with what it needs to check a claim as it's shaped.
 */
public final class ClientboundClaimBuilderPacket implements Message {

    public ClaimBufs.BuilderData data;

    public ClientboundClaimBuilderPacket() {
    }

    public ClientboundClaimBuilderPacket(final ClaimBufs.BuilderData data) {
        this.data = data;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.data = ClaimBufs.BuilderData.readFrom(buf);
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        this.data.writeTo(buf);
    }
}
