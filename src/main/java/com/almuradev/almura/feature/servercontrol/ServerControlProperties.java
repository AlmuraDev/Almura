/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * Saves to {@code server.properties}. Only a dedicated server has the file, so this is only loaded once
 * {@link MinecraftServer#isDedicatedServer()} has said so.
 */
@SideOnly(Side.SERVER)
final class ServerControlProperties {

    private ServerControlProperties() {
    }

    static void saveMotd(final MinecraftServer server, final String motd) {
        final DedicatedServer dedicated = (DedicatedServer) server;
        dedicated.setProperty("motd", motd);
        dedicated.saveProperties();
    }

    static void saveMaxPlayers(final MinecraftServer server, final int maxPlayers) {
        final DedicatedServer dedicated = (DedicatedServer) server;
        dedicated.setProperty("max-players", maxPlayers);
        dedicated.saveProperties();
    }
}
