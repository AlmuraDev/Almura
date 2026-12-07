/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.network.handler;

import com.almuradev.almura.feature.claim.gui.PlayerClaimsScreen;
import com.almuradev.almura.feature.claim.network.ClientboundPlayerClaimsPacket;
import com.almuradev.almura.shared.util.PacketUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.spongepowered.api.Platform;
import org.spongepowered.api.network.MessageHandler;
import org.spongepowered.api.network.RemoteConnection;

/**
 * Opens Player Claims, or shows the open one what the server sent after a payment.
 */
public final class ClientboundPlayerClaimsPacketHandler implements MessageHandler<ClientboundPlayerClaimsPacket> {

    @SideOnly(Side.CLIENT)
    @Override
    public void handleMessage(final ClientboundPlayerClaimsPacket message, final RemoteConnection connection, final Platform.Type side) {
        if (side.isClient() && PacketUtil.checkThreadAndEnqueue(Minecraft.getMinecraft(), message, this, connection, side)) {
            final GuiScreen screen = Minecraft.getMinecraft().currentScreen;
            // Player Claims and Admin Claims are the same window, listing different claims
            if (screen instanceof PlayerClaimsScreen && ((PlayerClaimsScreen) screen).isAdmin() == message.admin) {
                ((PlayerClaimsScreen) screen).update(message);
            } else {
                new PlayerClaimsScreen(screen, message).display();
            }
        }
    }
}
