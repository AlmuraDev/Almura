/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.network.handler;

import com.almuradev.almura.feature.claim.ServerClaimEditor;
import com.almuradev.almura.feature.claim.network.ServerboundClaimResizePacket;
import com.almuradev.almura.shared.util.PacketUtil;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.api.Platform;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.network.MessageHandler;
import org.spongepowered.api.network.PlayerConnection;
import org.spongepowered.api.network.RemoteConnection;

import javax.inject.Inject;

/**
 * Resizes the claim the player stands in, from the Claim Manager's Resize tab.
 */
public final class ServerboundClaimResizePacketHandler implements MessageHandler<ServerboundClaimResizePacket> {

    private final ServerClaimEditor editor;

    @Inject
    public ServerboundClaimResizePacketHandler(final ServerClaimEditor editor) {
        this.editor = editor;
    }

    @Override
    public void handleMessage(final ServerboundClaimResizePacket message, final RemoteConnection connection, final Platform.Type side) {
        if (side.isServer() && connection instanceof PlayerConnection && PacketUtil
            .checkThreadAndEnqueue((MinecraftServer) Sponge.getServer(), message, this, connection, side)) {
            this.editor.resize(((PlayerConnection) connection).getPlayer(), message);
        }
    }
}
