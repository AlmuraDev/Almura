/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.network.handler;

import com.almuradev.almura.feature.claim.ServerClaimBuilder;
import com.almuradev.almura.feature.claim.network.ServerboundClaimStakePacket;
import com.almuradev.almura.shared.util.PacketUtil;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.api.Platform;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.network.MessageHandler;
import org.spongepowered.api.network.PlayerConnection;
import org.spongepowered.api.network.RemoteConnection;

import javax.inject.Inject;

/**
 * Stakes the claim the Claim Builder sent.
 */
public final class ServerboundClaimStakePacketHandler implements MessageHandler<ServerboundClaimStakePacket> {

    private final ServerClaimBuilder builder;

    @Inject
    public ServerboundClaimStakePacketHandler(final ServerClaimBuilder builder) {
        this.builder = builder;
    }

    @Override
    public void handleMessage(final ServerboundClaimStakePacket message, final RemoteConnection connection, final Platform.Type side) {
        if (side.isServer() && connection instanceof PlayerConnection && PacketUtil
            .checkThreadAndEnqueue((MinecraftServer) Sponge.getServer(), message, this, connection, side)) {
            this.builder.stake(((PlayerConnection) connection).getPlayer(), message);
        }
    }
}
