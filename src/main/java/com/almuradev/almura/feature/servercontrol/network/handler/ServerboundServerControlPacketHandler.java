/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.network.handler;

import com.almuradev.almura.feature.servercontrol.ServerControl;
import com.almuradev.almura.feature.servercontrol.network.ServerboundServerControlPacket;
import com.almuradev.almura.shared.util.PacketUtil;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.api.Platform;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.network.MessageHandler;
import org.spongepowered.api.network.PlayerConnection;
import org.spongepowered.api.network.RemoteConnection;

import javax.inject.Inject;

/**
 * Server Control: reads, and changes, the server's whitelist and MOTD.
 */
public final class ServerboundServerControlPacketHandler implements MessageHandler<ServerboundServerControlPacket> {

    private final ServerControl control;

    @Inject
    public ServerboundServerControlPacketHandler(final ServerControl control) {
        this.control = control;
    }

    @Override
    public void handleMessage(final ServerboundServerControlPacket message, final RemoteConnection connection, final Platform.Type side) {
        if (side.isServer() && connection instanceof PlayerConnection && PacketUtil
            .checkThreadAndEnqueue((MinecraftServer) Sponge.getServer(), message, this, connection, side)) {
            this.control.handle(((PlayerConnection) connection).getPlayer(), message);
        }
    }
}
