/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.network;

import org.spongepowered.api.network.ChannelBuf;
import org.spongepowered.api.network.Message;

import java.util.ArrayList;
import java.util.List;

/**
 * What World Control shows: every world the server knows of, loaded or not, with what happened to the last thing asked for.
 */
public final class ClientboundWorldControlPacket implements Message {

    // The kinds of world, from their dimension type
    public static final byte OVERWORLD = 0, NETHER = 1, END = 2, OTHER = 3;
    // At most this many worlds are read, whatever the packet says
    private static final int MAX = 1024;

    public List<World> worlds;
    public boolean success;
    public String message;

    public ClientboundWorldControlPacket() {
    }

    public ClientboundWorldControlPacket(final List<World> worlds, final boolean success, final String message) {
        this.worlds = worlds;
        this.success = success;
        this.message = message;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        final int count = buf.readInteger();
        this.worlds = new ArrayList<>(Math.max(0, Math.min(count, MAX)));
        for (int i = 0; i < count; i++) {
            this.worlds.add(new World(buf.readString(), buf.readString(), buf.readByte(), buf.readString(), buf.readString(), buf.readBoolean(),
                buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readInteger()));
        }
        this.success = buf.readBoolean();
        this.message = buf.readString();
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeInteger(this.worlds.size());
        for (final World world : this.worlds) {
            buf.writeString(world.id);
            buf.writeString(world.name);
            buf.writeByte(world.kind);
            buf.writeString(world.dimension);
            buf.writeString(world.generator);
            buf.writeBoolean(world.terrainControl);
            buf.writeBoolean(world.loaded);
            buf.writeBoolean(world.enabled);
            buf.writeBoolean(world.loadOnStartup);
            buf.writeBoolean(world.isDefault);
            buf.writeInteger(world.players);
        }
        buf.writeBoolean(this.success);
        buf.writeString(this.message);
    }

    /**
     * A world: its UUID and name, its kind and dimension type's name, its generator's name, whether Terrain Control generates it, whether
     * it's loaded, enabled, loaded when the server starts and the server's default world, and how many players are in it.
     */
    public static final class World {

        public final String id, name, dimension, generator;
        public final byte kind;
        public final boolean terrainControl, loaded, enabled, loadOnStartup, isDefault;
        public final int players;

        public World(final String id, final String name, final byte kind, final String dimension, final String generator,
            final boolean terrainControl, final boolean loaded, final boolean enabled, final boolean loadOnStartup, final boolean isDefault,
            final int players) {
            this.id = id;
            this.name = name;
            this.kind = kind;
            this.dimension = dimension;
            this.generator = generator;
            this.terrainControl = terrainControl;
            this.loaded = loaded;
            this.enabled = enabled;
            this.loadOnStartup = loadOnStartup;
            this.isDefault = isDefault;
            this.players = players;
        }
    }
}
