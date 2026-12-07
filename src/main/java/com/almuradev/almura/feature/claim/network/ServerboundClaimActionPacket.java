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
 * Asks for one of the Claim Manager's other windows or tabs, for the claim (or wilderness) the player stands in.
 */
public final class ServerboundClaimActionPacket implements Message {

    // Opens the Claim Builder (from the wilderness)
    public static final int BUILDER = 0;
    // Asks for what the Resize and Trust tabs show
    public static final int RESIZE_INFO = 1;
    public static final int TRUST_INFO = 2;

    public int action;

    public ServerboundClaimActionPacket() {
    }

    public ServerboundClaimActionPacket(final int action) {
        this.action = action;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.action = buf.readInteger();
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeInteger(this.action);
    }
}
