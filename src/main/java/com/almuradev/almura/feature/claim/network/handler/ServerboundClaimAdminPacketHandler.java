/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.network.handler;

import com.almuradev.almura.feature.claim.ServerClaimAdmin;
import com.almuradev.almura.feature.claim.network.ServerboundClaimAdminPacket;
import com.almuradev.almura.shared.util.PacketUtil;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.api.Platform;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.network.MessageHandler;
import org.spongepowered.api.network.PlayerConnection;
import org.spongepowered.api.network.RemoteConnection;

import javax.inject.Inject;

/**
 * Admin Control: reads, and sets, a group's GriefDefender options.
 */
public final class ServerboundClaimAdminPacketHandler implements MessageHandler<ServerboundClaimAdminPacket> {

    private final ServerClaimAdmin admin;

    @Inject
    public ServerboundClaimAdminPacketHandler(final ServerClaimAdmin admin) {
        this.admin = admin;
    }

    @Override
    public void handleMessage(final ServerboundClaimAdminPacket message, final RemoteConnection connection, final Platform.Type side) {
        if (side.isServer() && connection instanceof PlayerConnection && PacketUtil
            .checkThreadAndEnqueue((MinecraftServer) Sponge.getServer(), message, this, connection, side)) {
            this.admin.handle(((PlayerConnection) connection).getPlayer(), message);
        }
    }
}
