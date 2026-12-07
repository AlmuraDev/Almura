/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.network.handler;

import com.almuradev.almura.feature.claim.ServerClaimEditor;
import com.almuradev.almura.feature.claim.network.ServerboundClaimTrustPacket;
import com.almuradev.almura.shared.util.PacketUtil;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.api.Platform;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.network.MessageHandler;
import org.spongepowered.api.network.PlayerConnection;
import org.spongepowered.api.network.RemoteConnection;

import javax.inject.Inject;

/**
 * Changes a trust on the claim the player stands in, from the Claim Manager's Trust tab.
 */
public final class ServerboundClaimTrustPacketHandler implements MessageHandler<ServerboundClaimTrustPacket> {

    private final ServerClaimEditor editor;

    @Inject
    public ServerboundClaimTrustPacketHandler(final ServerClaimEditor editor) {
        this.editor = editor;
    }

    @Override
    public void handleMessage(final ServerboundClaimTrustPacket message, final RemoteConnection connection, final Platform.Type side) {
        if (side.isServer() && connection instanceof PlayerConnection && PacketUtil
            .checkThreadAndEnqueue((MinecraftServer) Sponge.getServer(), message, this, connection, side)) {
            this.editor.trust(((PlayerConnection) connection).getPlayer(), message);
        }
    }
}
