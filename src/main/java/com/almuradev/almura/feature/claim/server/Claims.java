/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.server;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;

/**
 * GriefDefender's claims for the rest of Almura, when it's installed: everything here works without it (one claim covering every world),
 * and {@link GriefDefenderClaims}, which uses its API, is only loaded when it is.
 */
public final class Claims {

    private static final boolean GRIEF_DEFENDER = ModList.get().isLoaded("griefdefender");

    private Claims() {
    }

    public static boolean available() {
        return GRIEF_DEFENDER;
    }

    /**
     * @return an object equal for positions in the same claim (the wilderness counting as one), and the same for every position without
     *     GriefDefender
     */
    public static Object idAt(final ServerLevel level, final BlockPos pos) {
        return GRIEF_DEFENDER ? GriefDefenderClaims.idAt(level, pos) : Boolean.TRUE;
    }
}
