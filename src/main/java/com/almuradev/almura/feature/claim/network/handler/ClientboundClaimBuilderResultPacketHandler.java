/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.network.handler;

import com.almuradev.almura.feature.claim.gui.ClaimBuilderScreen;
import com.almuradev.almura.feature.claim.network.ClientboundClaimBuilderResultPacket;
import com.almuradev.almura.shared.util.PacketUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.spongepowered.api.Platform;
import org.spongepowered.api.network.MessageHandler;
import org.spongepowered.api.network.RemoteConnection;

/**
 * Tells the open Claim Builder whether its claim was staked.
 */
public final class ClientboundClaimBuilderResultPacketHandler implements MessageHandler<ClientboundClaimBuilderResultPacket> {

    @SideOnly(Side.CLIENT)
    @Override
    public void handleMessage(final ClientboundClaimBuilderResultPacket message, final RemoteConnection connection, final Platform.Type side) {
        if (side.isClient() && PacketUtil.checkThreadAndEnqueue(Minecraft.getMinecraft(), message, this, connection, side)) {
            final GuiScreen screen = Minecraft.getMinecraft().currentScreen;
            if (screen instanceof ClaimBuilderScreen) {
                ((ClaimBuilderScreen) screen).result(message.success);
            }
        }
    }
}
