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
 * The Claim Manager's Trust tab: who the claim the player stands in trusts, whether they may change it (and Manager trusts, which only the
 * owner or an administrator may), and the LuckPerms groups that can be trusted.
 */
public final class ClientboundClaimTrustPacket implements Message {

    public boolean canChange, canChangeManagers;
    public List<Entry> entries;
    public List<String> groups;

    public ClientboundClaimTrustPacket() {
    }

    public ClientboundClaimTrustPacket(final boolean canChange, final boolean canChangeManagers, final List<Entry> entries,
        final List<String> groups) {
        this.canChange = canChange;
        this.canChangeManagers = canChangeManagers;
        this.entries = entries;
        this.groups = groups;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.canChange = buf.readBoolean();
        this.canChangeManagers = buf.readBoolean();
        final int count = buf.readInteger();
        this.entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            this.entries.add(new Entry(buf.readString(), buf.readString(), buf.readBoolean(), buf.readInteger()));
        }
        this.groups = ClaimBufs.readStrings(buf);
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeBoolean(this.canChange);
        buf.writeBoolean(this.canChangeManagers);
        buf.writeInteger(this.entries.size());
        for (final Entry entry : this.entries) {
            buf.writeString(entry.id);
            buf.writeString(entry.name);
            buf.writeBoolean(entry.group);
            buf.writeInteger(entry.level);
        }
        ClaimBufs.writeStrings(buf, this.groups);
    }

    /**
     * One trust on a claim: a player (by UUID) or a LuckPerms group (by name), and its level, one of {@link ServerboundClaimTrustPacket}'s.
     */
    public static final class Entry {

        public final String id, name;
        public final boolean group;
        public final int level;

        public Entry(final String id, final String name, final boolean group, final int level) {
            this.id = id;
            this.name = name;
            this.group = group;
            this.level = level;
        }
    }
}
