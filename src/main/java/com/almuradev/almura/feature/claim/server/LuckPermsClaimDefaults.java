/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.server;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.event.group.GroupDataRecalculateEvent;

/**
 * Only loaded with LuckPerms present; see {@link ClaimDefaults}.
 */
final class LuckPermsClaimDefaults {

    private static final String GROUP = "griefdefender_default";

    private LuckPermsClaimDefaults() {
    }

    static java.util.List<String> groups() {
        try {
            return LuckPermsProvider.get().getGroupManager().getLoadedGroups().stream()
                .map(net.luckperms.api.model.group.Group::getName)
                // GriefDefender's own groups hold its defaults, not players
                .filter(name -> !name.toLowerCase(java.util.Locale.ROOT).startsWith("griefdefender"))
                .sorted()
                .toList();
        } catch (final IllegalStateException e) {
            return java.util.List.of();
        }
    }

    static void hook(final Runnable changed) {
        final LuckPerms luckPerms;
        try {
            luckPerms = LuckPermsProvider.get();
        } catch (final IllegalStateException e) {
            return;
        }
        // Posted on LuckPerms' own thread; the change is only noted, and acted on by the server's tick
        luckPerms.getEventBus().subscribe(GroupDataRecalculateEvent.class, event -> {
            if (GROUP.equalsIgnoreCase(event.getGroup().getName())) {
                changed.run();
            }
        });
    }
}
