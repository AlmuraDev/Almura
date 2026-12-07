/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.network.handler;

import com.almuradev.almura.feature.servercontrol.WorldControl;
import com.almuradev.almura.feature.servercontrol.network.ServerboundWorldControlPacket;
import com.almuradev.almura.shared.util.PacketUtil;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.api.Platform;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.network.MessageHandler;
import org.spongepowered.api.network.PlayerConnection;
import org.spongepowered.api.network.RemoteConnection;

import javax.inject.Inject;

/**
 * World Control: lists the server's worlds, loads them and teleports to them.
 */
public final class ServerboundWorldControlPacketHandler implements MessageHandler<ServerboundWorldControlPacket> {

    private final WorldControl control;

    @Inject
    public ServerboundWorldControlPacketHandler(final WorldControl control) {
        this.control = control;
    }

    @Override
    public void handleMessage(final ServerboundWorldControlPacket message, final RemoteConnection connection, final Platform.Type side) {
        if (side.isServer() && connection instanceof PlayerConnection && PacketUtil
            .checkThreadAndEnqueue((MinecraftServer) Sponge.getServer(), message, this, connection, side)) {
            this.control.handle(((PlayerConnection) connection).getPlayer(), message);
        }
    }
}
