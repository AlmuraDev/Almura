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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Asks for a group's Admin Control options for a claim type, after setting {@code changes} (option id to value; an empty value takes the
 * group's own value away, back to what it inherits). No changes only asks.
 */
public final class ServerboundClaimAdminPacket implements Message {

    // More than Admin Control has options; a larger map is cut off
    private static final int MAX_CHANGES = 64;

    public String group, scope;
    public Map<String, String> changes;

    public ServerboundClaimAdminPacket() {
    }

    public ServerboundClaimAdminPacket(final String group, final String scope, final Map<String, String> changes) {
        this.group = group;
        this.scope = scope;
        this.changes = changes;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.group = buf.readString();
        this.scope = buf.readString();
        final int count = Math.min(buf.readInteger(), MAX_CHANGES);
        this.changes = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            this.changes.put(buf.readString(), buf.readString());
        }
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeString(this.group);
        buf.writeString(this.scope);
        buf.writeInteger(this.changes.size());
        for (final Map.Entry<String, String> change : this.changes.entrySet()) {
            buf.writeString(change.getKey());
            buf.writeString(change.getValue());
        }
    }
}
