/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.treefeller;

import net.neoforged.neoforge.common.NeoForge;

/**
 * Makes grown trees natural: when a sapling grows, every log and leaf of the new tree loses the owner Sponge recorded for it.
 *
 * <p>A tree grown with bonemeal is built during the player's click, so Sponge makes the player the owner (creator) of every block of it.
 * Skills only gates blocks without an owner, so the logs of such a tree could be broken at any level, and the tree feller then felled the
 * whole tree. With the owner cleared, every log of a grown tree is gated like a wild one. Without Sponge, nothing is done.</p>
 */
public final class SaplingOwners {

    private SaplingOwners() {
    }

    public static void install() {
        try {
            Class.forName("org.spongepowered.api.event.block.ChangeBlockEvent", false, SaplingOwners.class.getClassLoader());
        } catch (final ClassNotFoundException e) {
            return;
        }
        NeoForge.EVENT_BUS.register(new SpongeSaplingOwners.Hooks());
    }
}
