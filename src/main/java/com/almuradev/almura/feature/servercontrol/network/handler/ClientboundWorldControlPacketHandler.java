/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.network.handler;

import com.almuradev.almura.feature.servercontrol.client.WorldControlScreen;
import com.almuradev.almura.feature.servercontrol.network.ClientboundWorldControlPacket;
import com.almuradev.almura.shared.util.PacketUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.spongepowered.api.Platform;
import org.spongepowered.api.network.MessageHandler;
import org.spongepowered.api.network.RemoteConnection;

/**
 * Opens World Control, or shows the open one what the server sent after a change.
 */
public final class ClientboundWorldControlPacketHandler implements MessageHandler<ClientboundWorldControlPacket> {

    @SideOnly(Side.CLIENT)
    @Override
    public void handleMessage(final ClientboundWorldControlPacket message, final RemoteConnection connection, final Platform.Type side) {
        if (side.isClient() && PacketUtil.checkThreadAndEnqueue(Minecraft.getMinecraft(), message, this, connection, side)) {
            final GuiScreen screen = Minecraft.getMinecraft().currentScreen;
            if (screen instanceof WorldControlScreen) {
                ((WorldControlScreen) screen).update(message);
            } else {
                new WorldControlScreen(screen, message).display();
            }
        }
    }
}
