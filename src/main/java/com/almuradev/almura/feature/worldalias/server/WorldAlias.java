/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.worldalias.server;

import net.neoforged.neoforge.common.NeoForge;

/**
 * Lets {@code /world} take the main world by its name, as 3.5's Sponge did: since SpongeAPI 8 the main world is only known as
 * {@code minecraft:overworld}, so {@code /world tp dakara} found nothing. Any argument of {@code /world} that is the save's level name
 * ({@code level-name}) becomes {@code minecraft:overworld}. Touches nothing of Sponge's itself; without Sponge, nothing is done.
 */
public final class WorldAlias {

    private WorldAlias() {
    }

    public static void install() {
        try {
            Class.forName("org.spongepowered.api.event.command.ExecuteCommandEvent", false, WorldAlias.class.getClassLoader());
        } catch (final ClassNotFoundException e) {
            return;
        }
        NeoForge.EVENT_BUS.register(new SpongeWorldAlias.Hooks());
    }
}
