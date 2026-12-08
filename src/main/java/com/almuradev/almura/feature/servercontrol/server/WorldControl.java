/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.server;

import com.almuradev.almura.core.permission.RuntimePermissions;
import com.almuradev.almura.feature.notification.server.ServerNotifications;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.ServerboundWorldControl;
import net.minecraft.server.level.ServerPlayer;

/**
 * World Control, as 3.5's: every world the server knows of, loaded or not, loading one, teleporting an administrator
 * ({@code almura.server.admin}) to a world's spawn, and whether a world loads when the server starts. Worlds besides the vanilla three come
 * from Sponge, whose world manager does the work; this touches nothing of Sponge's itself, and without it the window says it needs Sponge.
 */
public final class WorldControl {

    private static final boolean SPONGE = present("org.spongepowered.api.world.server.WorldManager");

    private WorldControl() {
    }

    private static boolean present(final String type) {
        try {
            Class.forName(type, false, WorldControl.class.getClassLoader());
            return true;
        } catch (final ClassNotFoundException e) {
            return false;
        }
    }

    public static void handle(final ServerPlayer player, final ServerboundWorldControl message) {
        if (!RuntimePermissions.has(player, ServerControl.PERMISSION)) {
            ServerControl.denied(player);
            return;
        }
        if (!SPONGE) {
            ServerNotifications.sendPopup(player, "World Control", "World Control needs Sponge, which this server doesn't have.", 4);
            return;
        }
        SpongeWorldControl.handle(player, message);
    }
}
