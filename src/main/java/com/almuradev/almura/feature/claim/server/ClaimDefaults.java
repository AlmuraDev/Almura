/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.server;

/**
 * Notices GriefDefender's defaults changing, as 3.5 did: they're kept in LuckPerms' {@code griefdefender_default} group, so a change to it
 * may change what every claim's flags resolve to. Touches nothing of LuckPerms' itself; without it, nothing is noticed.
 */
final class ClaimDefaults {

    private ClaimDefaults() {
    }

    static void hook(final Runnable changed) {
        try {
            Class.forName("net.luckperms.api.LuckPermsProvider", false, ClaimDefaults.class.getClassLoader());
        } catch (final ClassNotFoundException e) {
            return;
        }
        LuckPermsClaimDefaults.hook(changed);
    }
}
