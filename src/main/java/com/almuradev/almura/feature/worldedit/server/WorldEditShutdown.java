/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.worldedit.server;

import com.almuradev.almura.Almura;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.lang.reflect.Field;
import java.util.Timer;

/**
 * Lets a dedicated server's JVM exit after WorldEdit ran a long task. WorldEdit's {@code FutureProgressListener} (the "still working"
 * messages of e.g. {@code //schem save}) starts a static {@code new Timer()}, a non-daemon thread it never cancels, so the server hung after
 * "Clearing ModLoader" until it was killed. The timer is cancelled once the server stopped.
 *
 * <p>Only on a dedicated server: a client starts new singleplayer worlds in the same JVM, where WorldEdit still needs its timer, and the
 * client's exit doesn't wait for it. Reached by reflection, so Almura builds and runs without WorldEdit.</p>
 */
@EventBusSubscriber(modid = Almura.ID)
public final class WorldEditShutdown {

    private static final String PROGRESS_LISTENER = "com.sk89q.worldedit.command.util.FutureProgressListener";

    private WorldEditShutdown() {
    }

    @SubscribeEvent
    public static void onServerStopped(final ServerStoppedEvent event) {
        if (!event.getServer().isDedicatedServer() || !ModList.get().isLoaded("worldedit")) {
            return;
        }
        try {
            final Class<?> type = Class.forName(PROGRESS_LISTENER, true, WorldEditShutdown.class.getClassLoader());
            final Field field = type.getDeclaredField("timer");
            field.setAccessible(true);
            if (field.get(null) instanceof final Timer timer) {
                timer.cancel();
            }
        } catch (final ReflectiveOperationException | RuntimeException | LinkageError e) {
            Almura.LOGGER.warn("Couldn't stop WorldEdit's progress timer; if the server doesn't exit after stopping, end its process", e);
        }
    }
}
