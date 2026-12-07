/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.network.handler;

import com.almuradev.almura.Almura;
import com.almuradev.almura.feature.claim.ServerClaimBuilder;
import com.almuradev.almura.feature.claim.ServerClaimEditor;
import com.almuradev.almura.feature.claim.ServerClaimManager;
import com.almuradev.almura.feature.claim.network.ServerboundClaimActionPacket;
import com.almuradev.almura.feature.notification.ServerNotificationManager;
import com.almuradev.almura.shared.util.PacketUtil;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.api.Platform;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.entity.living.player.Player;
import org.spongepowered.api.network.MessageHandler;
import org.spongepowered.api.network.PlayerConnection;
import org.spongepowered.api.network.RemoteConnection;
import org.spongepowered.api.text.Text;

import javax.inject.Inject;

/**
 * Opens the Claim Builder, or sends what the Claim Manager's Resize or Trust tab shows.
 */
public final class ServerboundClaimActionPacketHandler implements MessageHandler<ServerboundClaimActionPacket> {

    private final ServerClaimBuilder builder;
    private final ServerClaimEditor editor;
    private final ServerNotificationManager notificationManager;

    @Inject
    public ServerboundClaimActionPacketHandler(final ServerClaimBuilder builder, final ServerClaimEditor editor,
        final ServerNotificationManager notificationManager) {
        this.builder = builder;
        this.editor = editor;
        this.notificationManager = notificationManager;
    }

    @Override
    public void handleMessage(final ServerboundClaimActionPacket message, final RemoteConnection connection, final Platform.Type side) {
        if (side.isServer() && connection instanceof PlayerConnection && PacketUtil
            .checkThreadAndEnqueue((MinecraftServer) Sponge.getServer(), message, this, connection, side)) {
            final Player player = ((PlayerConnection) connection).getPlayer();
            if (!player.hasPermission(Almura.ID + ".claim.base")) {
                this.notificationManager.sendPopupNotification(player, ServerClaimManager.notificationTitle,
                    Text.of("Insufficient Permissions to Manage Claim!"), 3);
                return;
            }
            switch (message.action) {
                case ServerboundClaimActionPacket.BUILDER:
                    this.builder.open(player);
                    break;
                case ServerboundClaimActionPacket.RESIZE_INFO:
                    this.editor.sendResize(player);
                    break;
                case ServerboundClaimActionPacket.TRUST_INFO:
                    this.editor.sendTrust(player);
                    break;
                default:
            }
        }
    }
}
