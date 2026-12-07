/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol;

import com.almuradev.almura.feature.servercontrol.client.ServerControlScreen;
import com.almuradev.almura.feature.servercontrol.client.WorldControlScreen;
import com.almuradev.almura.feature.servercontrol.network.ClientboundServerControlPacket;
import com.almuradev.almura.feature.servercontrol.network.ServerboundServerControlPacket;
import com.almuradev.almura.feature.servercontrol.network.ClientboundWorldControlPacket;
import com.almuradev.almura.feature.servercontrol.network.ServerboundWorldControlPacket;
import com.almuradev.almura.feature.servercontrol.network.handler.ClientboundServerControlPacketHandler;
import com.almuradev.almura.feature.servercontrol.network.handler.ServerboundServerControlPacketHandler;
import com.almuradev.almura.feature.servercontrol.network.handler.ClientboundWorldControlPacketHandler;
import com.almuradev.almura.feature.servercontrol.network.handler.ServerboundWorldControlPacketHandler;
import com.almuradev.almura.shared.inject.ClientBinder;
import com.almuradev.almura.shared.inject.CommonBinder;
import net.kyori.violet.AbstractModule;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.spongepowered.api.Platform;

/**
 * Server Control, an administrator's window for the server's whitelist and MOTD, and World Control, one for its worlds.
 */
public final class ServerControlModule extends AbstractModule implements CommonBinder {

    @Override
    protected void configure() {
        // Bound in the same order on both sides
        this.packet()
            .bind(ServerboundServerControlPacket.class, binder -> binder.handler(ServerboundServerControlPacketHandler.class, Platform.Type.SERVER))
            .bind(ClientboundServerControlPacket.class, binder -> binder.handler(ClientboundServerControlPacketHandler.class, Platform.Type.CLIENT))
            .bind(ServerboundWorldControlPacket.class, binder -> binder.handler(ServerboundWorldControlPacketHandler.class, Platform.Type.SERVER))
            .bind(ClientboundWorldControlPacket.class, binder -> binder.handler(ClientboundWorldControlPacketHandler.class, Platform.Type.CLIENT));
        this.on(Platform.Type.CLIENT, () -> {
            final class ClientModule extends AbstractModule implements ClientBinder {

                @SideOnly(Side.CLIENT)
                @Override
                protected void configure() {
                    this.requestStaticInjection(ServerControlScreen.class);
                    this.requestStaticInjection(WorldControlScreen.class);
                }
            }
            this.install(new ClientModule());
        });
    }
}
