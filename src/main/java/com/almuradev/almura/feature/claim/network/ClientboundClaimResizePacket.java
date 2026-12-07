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

import java.util.List;

/**
 * The Claim Manager's Resize tab: the claim the player stands in (its top level, which Resize changes), its subdivisions (which must stay
 * inside it), and what the Claim Builder is told about limits, cost and the claims around it (without this one).
 */
public final class ClientboundClaimResizePacket implements Message {

    public ClientboundClaimVisualPacket.Box claim;
    public List<ClientboundClaimVisualPacket.Box> children;
    public ClaimBufs.BuilderData limits;

    public ClientboundClaimResizePacket() {
    }

    public ClientboundClaimResizePacket(final ClientboundClaimVisualPacket.Box claim, final List<ClientboundClaimVisualPacket.Box> children,
        final ClaimBufs.BuilderData limits) {
        this.claim = claim;
        this.children = children;
        this.limits = limits;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.claim = ClaimBufs.readBox(buf);
        this.children = ClaimBufs.readBoxes(buf);
        this.limits = ClaimBufs.BuilderData.readFrom(buf);
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        ClaimBufs.writeBox(buf, this.claim);
        ClaimBufs.writeBoxes(buf, this.children);
        this.limits.writeTo(buf);
    }
}
