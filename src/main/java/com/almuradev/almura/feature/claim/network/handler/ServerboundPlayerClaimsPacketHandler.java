/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.network.handler;

import com.almuradev.almura.feature.claim.ServerPlayerClaims;
import com.almuradev.almura.feature.claim.network.ServerboundPlayerClaimsPacket;
import com.almuradev.almura.shared.util.PacketUtil;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.api.Platform;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.network.MessageHandler;
import org.spongepowered.api.network.PlayerConnection;
import org.spongepowered.api.network.RemoteConnection;

import javax.inject.Inject;

/**
 * Opens the Player Claims window, or pays taxes from it.
 */
public final class ServerboundPlayerClaimsPacketHandler implements MessageHandler<ServerboundPlayerClaimsPacket> {

    private final ServerPlayerClaims claims;

    @Inject
    public ServerboundPlayerClaimsPacketHandler(final ServerPlayerClaims claims) {
        this.claims = claims;
    }

    @Override
    public void handleMessage(final ServerboundPlayerClaimsPacket message, final RemoteConnection connection, final Platform.Type side) {
        if (side.isServer() && connection instanceof PlayerConnection && PacketUtil
            .checkThreadAndEnqueue((MinecraftServer) Sponge.getServer(), message, this, connection, side)) {
            this.claims.handle(((PlayerConnection) connection).getPlayer(), message);
        }
    }
}
