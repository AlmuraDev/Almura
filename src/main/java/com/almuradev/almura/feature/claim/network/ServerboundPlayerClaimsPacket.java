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
 * From the Player Claims window: open it, pay the taxes owed on one of the player's claims or on all of them, or teleport to one.
 */
public final class ServerboundPlayerClaimsPacket implements Message {

    public static final int OPEN = 0;
    public static final int PAY = 1;
    public static final int PAY_ALL = 2;
    public static final int TELEPORT = 3;
    // A claim double-clicked in the list: Claim Management when the player stands in it, otherwise an offer to teleport there
    public static final int OPEN_CLAIM = 4;

    public int action;
    // The claim's id, for PAY, TELEPORT and OPEN_CLAIM
    public String claim;
    // From the Admin Claims window (the server's admin claims) rather than Player Claims (the player's own)
    public boolean admin;

    public ServerboundPlayerClaimsPacket() {
    }

    public ServerboundPlayerClaimsPacket(final int action, final String claim) {
        this.action = action;
        this.claim = claim;
    }

    public ServerboundPlayerClaimsPacket(final int action, final String claim, final boolean admin) {
        this(action, claim);
        this.admin = admin;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.action = buf.readInteger();
        this.claim = buf.readString();
        this.admin = buf.readBoolean();
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeInteger(this.action);
        buf.writeString(this.claim);
        buf.writeBoolean(this.admin);
    }
}
