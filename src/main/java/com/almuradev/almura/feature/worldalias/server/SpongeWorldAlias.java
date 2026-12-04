/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.worldalias.server;

import com.almuradev.almura.Almura;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.event.Listener;
import org.spongepowered.api.event.Order;
import org.spongepowered.api.event.command.ExecuteCommandEvent;
import org.spongepowered.plugin.PluginContainer;

import java.lang.invoke.MethodHandles;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Only loaded with Sponge present; see {@link WorldAlias}.
 */
final class SpongeWorldAlias {

    private static final Set<String> COMMANDS = Set.of("world", "nucleus:world");
    private static final String OVERWORLD = "minecraft:overworld";

    private final String levelName;

    private SpongeWorldAlias(final String levelName) {
        this.levelName = levelName;
    }

    @Listener(order = Order.FIRST)
    public void onCommand(final ExecuteCommandEvent.Pre event) {
        if (!COMMANDS.contains(event.command().toLowerCase(Locale.ROOT)) || event.arguments().isBlank()) {
            return;
        }
        final String[] arguments = event.arguments().split(" ", -1);
        boolean changed = false;
        for (int i = 0; i < arguments.length; i++) {
            if (arguments[i].equalsIgnoreCase(this.levelName)) {
                arguments[i] = OVERWORLD;
                changed = true;
            }
        }
        if (changed) {
            event.setArguments(String.join(" ", arguments));
        }
    }

    public static final class Hooks {

        @SubscribeEvent
        public void onServerStarted(final ServerStartedEvent event) {
            final MinecraftServer server = event.getServer();
            final String levelName = server.getWorldData().getLevelName();
            // A level name with a space can't be one argument; nor is there anything to do for one that already is a key
            if (levelName.isBlank() || levelName.contains(" ") || levelName.contains(":")) {
                return;
            }
            final Optional<PluginContainer> almura = Sponge.pluginManager().plugin(Almura.ID);
            if (almura.isEmpty()) {
                return;
            }
            Sponge.eventManager().registerListeners(almura.get(), new SpongeWorldAlias(levelName), MethodHandles.lookup());
            Almura.LOGGER.info("/world takes {} for {}", levelName, OVERWORLD);
        }
    }
}
