/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.server;

import com.almuradev.almura.Almura;
import org.spongepowered.api.Sponge;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Only loaded with Sponge present; see {@link NucleusLogin}.
 */
final class SpongeNucleusLogin {

    private static final String NUCLEUS = "nucleus", LOGIN_FILE = "motd.txt";

    private SpongeNucleusLogin() {
    }

    static Optional<Path> file() {
        if (!Sponge.isServerAvailable()) {
            return Optional.empty();
        }
        return Sponge.pluginManager().plugin(NUCLEUS)
            .map(nucleus -> Sponge.configManager().pluginConfig(nucleus).directory().resolve(LOGIN_FILE));
    }

    static void reload() {
        try {
            Sponge.server().commandManager().process("nucleus reload");
        } catch (final Exception e) {
            Almura.LOGGER.warn("Couldn't have Nucleus reload its login message", e);
        }
    }
}
