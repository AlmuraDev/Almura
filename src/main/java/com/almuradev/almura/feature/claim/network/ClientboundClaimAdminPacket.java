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

import java.util.ArrayList;
import java.util.List;

/**
 * Opens (or refreshes) Admin Control: the LuckPerms groups, the group and claim type shown, their options, and what to tell the
 * administrator (empty for nothing; {@code error} for a failure).
 */
public final class ClientboundClaimAdminPacket implements Message {

    public List<String> groups;
    public String group, scope;
    public List<Value> values;
    public String message;
    public boolean error;

    public ClientboundClaimAdminPacket() {
    }

    public ClientboundClaimAdminPacket(final List<String> groups, final String group, final String scope, final List<Value> values,
        final String message, final boolean error) {
        this.groups = groups;
        this.group = group;
        this.scope = scope;
        this.values = values;
        this.message = message;
        this.error = error;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.groups = ClaimBufs.readStrings(buf);
        this.group = buf.readString();
        this.scope = buf.readString();
        final int count = buf.readInteger();
        this.values = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            this.values.add(new Value(buf.readString(), buf.readString(), buf.readString(), buf.readString(), buf.readBoolean(),
                buf.readString(), buf.readString()));
        }
        this.message = buf.readString();
        this.error = buf.readBoolean();
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        ClaimBufs.writeStrings(buf, this.groups);
        buf.writeString(this.group);
        buf.writeString(this.scope);
        buf.writeInteger(this.values.size());
        for (final Value value : this.values) {
            buf.writeString(value.id);
            buf.writeString(value.value);
            buf.writeString(value.effective);
            buf.writeString(value.source);
            buf.writeBoolean(value.allTypesOnly);
            buf.writeString(value.byType);
            buf.writeString(value.ignored);
        }
        buf.writeString(this.message);
        buf.writeBoolean(this.error);
    }

    /**
     * One GriefDefender option as a group has it for a claim type: its {@link com.almuradev.almura.feature.claim.ClaimAdminOption} id, the
     * group's own value (empty when it has none), the value in effect for the group (empty when there is none) and where that comes from,
     * and whether it can only be set for all claim types (an option about the player rather than a claim). For all claim types, also the
     * values set for single claim types, which win for those claims (`Basic 0.03, Town 0.05`; empty for none), and a
     * value the group keeps as {@code gd_claim_default=global}, which GriefDefender 3.0 doesn't read for it (empty for none).
     */
    public static final class Value {

        public final String id, value, effective, source, byType, ignored;
        public final boolean allTypesOnly;

        public Value(final String id, final String value, final String effective, final String source, final boolean allTypesOnly,
            final String byType, final String ignored) {
            this.id = id;
            this.value = value;
            this.effective = effective;
            this.source = source;
            this.allTypesOnly = allTypesOnly;
            this.byType = byType;
            this.ignored = ignored;
        }
    }
}
