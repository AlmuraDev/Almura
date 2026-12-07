/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.network.handler;

import com.almuradev.almura.feature.claim.gui.AdminControlScreen;
import com.almuradev.almura.feature.claim.network.ClientboundClaimAdminPacket;
import com.almuradev.almura.shared.util.PacketUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.spongepowered.api.Platform;
import org.spongepowered.api.network.MessageHandler;
import org.spongepowered.api.network.RemoteConnection;

/**
 * Opens Admin Control, or shows the open one the values the server sent (after a change, or for another group or claim type).
 */
public final class ClientboundClaimAdminPacketHandler implements MessageHandler<ClientboundClaimAdminPacket> {

    @SideOnly(Side.CLIENT)
    @Override
    public void handleMessage(final ClientboundClaimAdminPacket message, final RemoteConnection connection, final Platform.Type side) {
        if (side.isClient() && PacketUtil.checkThreadAndEnqueue(Minecraft.getMinecraft(), message, this, connection, side)) {
            final GuiScreen screen = Minecraft.getMinecraft().currentScreen;
            if (screen instanceof AdminControlScreen) {
                ((AdminControlScreen) screen).update(message);
            } else {
                new AdminControlScreen(screen, message).display();
            }
        }
    }
}
