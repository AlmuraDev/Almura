/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.worldedit.server;

import com.almuradev.almura.Almura;
import com.almuradev.almura.mixin.WorldEditProgressListenerAccessor;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.Timer;

/**
 * Lets a dedicated server's JVM exit after WorldEdit ran a long task. WorldEdit's {@code FutureProgressListener} (the "still working"
 * messages of e.g. {@code //schem save}) starts a static {@code new Timer()}, a non-daemon thread it never cancels, so the server hung after
 * "Clearing ModLoader" until it was killed. The timer is cancelled once the server stopped.
 *
 * <p>Only on a dedicated server: a client starts new singleplayer worlds in the same JVM, where WorldEdit still needs its timer, and the
 * client's exit doesn't wait for it. Reached through a mixin accessor, so Almura builds and runs without WorldEdit.</p>
 */
@EventBusSubscriber(modid = Almura.ID)
public final class WorldEditShutdown {

    private WorldEditShutdown() {
    }

    @SubscribeEvent
    public static void onServerStopped(final ServerStoppedEvent event) {
        if (!event.getServer().isDedicatedServer() || !ModList.get().isLoaded("worldedit")) {
            return;
        }
        try {
            final Timer timer = WorldEditProgressListenerAccessor.almura$timer();
            if (timer != null) {
                timer.cancel();
            }
        } catch (final RuntimeException | LinkageError e) {
            Almura.LOGGER.warn("Couldn't stop WorldEdit's progress timer; if the server doesn't exit after stopping, end its process", e);
        }
    }
}
