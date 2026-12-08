/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.server;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Nucleus's login message, {@code motd.txt} in its config folder, for Server Control. Nucleus is a Sponge plugin; this touches nothing of
 * Sponge's itself, so a server without Sponge loads none of its classes and has no login message.
 */
final class NucleusLogin {

    private static final boolean SPONGE = present("org.spongepowered.api.Sponge");

    private NucleusLogin() {
    }

    private static boolean present(final String type) {
        try {
            Class.forName(type, false, NucleusLogin.class.getClassLoader());
            return true;
        } catch (final ClassNotFoundException e) {
            return false;
        }
    }

    /**
     * @return Nucleus's motd.txt, when Nucleus is installed
     */
    static Optional<Path> file() {
        return SPONGE ? SpongeNucleusLogin.file() : Optional.empty();
    }

    /**
     * Has Nucleus read motd.txt again.
     */
    static void reload() {
        if (SPONGE) {
            SpongeNucleusLogin.reload();
        }
    }
}
