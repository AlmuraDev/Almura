/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.server;

import org.spongepowered.api.ResourceKey;
import org.spongepowered.api.Sponge;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

/**
 * The worlds Player Claims and Admin Claims list claims of while they aren't loaded, through Sponge's world manager. Only touched when the
 * server has Sponge (SpongeNeo); without it, worlds that aren't loaded can't be loaded, so their claims aren't listed.
 */
final class SpongeClaimWorlds {

    private SpongeClaimWorlds() {
    }

    /**
     * @param key a world's key, such as {@code terraincontrol:orilla}
     * @return whether the server has the world, loaded or not
     */
    static boolean exists(final String key) {
        final ResourceKey resourceKey = key(key);
        return resourceKey != null && Sponge.server().worldManager().worldExists(resourceKey);
    }

    /**
     * Loads the world. The future completes when it has loaded (true) or couldn't be (false); not necessarily on the server's thread.
     */
    static CompletableFuture<Boolean> load(final String key) {
        final ResourceKey resourceKey = key(key);
        if (resourceKey == null) {
            return CompletableFuture.completedFuture(false);
        }
        return Sponge.server().worldManager().loadWorld(resourceKey).thenApply(world -> world.isPresent());
    }

    private static @Nullable ResourceKey key(final String key) {
        final int colon = key.indexOf(':');
        if (colon <= 0 || colon == key.length() - 1) {
            return null;
        }
        return ResourceKey.of(key.substring(0, colon), key.substring(colon + 1));
    }
}
