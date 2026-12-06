/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.treefeller;

import com.almuradev.core.event.Witness;
import com.flowpowered.math.vector.Vector3i;
import net.minecraft.block.BlockSapling;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import org.spongepowered.api.block.BlockSnapshot;
import org.spongepowered.api.block.BlockType;
import org.spongepowered.api.data.Transaction;
import org.spongepowered.api.event.Listener;
import org.spongepowered.api.event.Order;
import org.spongepowered.api.event.block.ChangeBlockEvent;
import org.spongepowered.api.plugin.PluginContainer;
import org.spongepowered.api.scheduler.Task;
import org.spongepowered.api.world.World;

import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

/**
 * Makes grown trees natural: when a sapling grows, every log and leaf of the new tree loses the owner Sponge recorded for it.
 *
 * <p>A tree that grows by itself keeps the planter as the owner of the sapling's position (its bottom log); one grown with bonemeal is
 * built during the player's click, so Sponge makes the player the owner of every block of it. Skills only gates natural blocks (the ones
 * without an owner), so owned logs could be broken at any level, and the tree feller then felled the whole tree. With the owner cleared,
 * every log of a grown tree is gated like a wild one.</p>
 */
public final class SaplingOwnerManager extends Witness.Impl {

    private final PluginContainer container;

    @Inject
    private SaplingOwnerManager(final PluginContainer container) {
        this.container = container;
    }

    @Listener(order = Order.POST)
    public void onChangeBlockPost(final ChangeBlockEvent.Post event) {
        if (event.isCancelled()) {
            return;
        }

        // A tree grew in this change: a sapling was replaced by something else (its bottom log)
        boolean saplingGrew = false;
        for (final Transaction<BlockSnapshot> transaction : event.getTransactions()) {
            if (transaction.isValid()
                    && transaction.getOriginal().getState().getType() instanceof BlockSapling
                    && !(transaction.getFinal().getState().getType() instanceof BlockSapling)) {
                saplingGrew = true;
                break;
            }
        }
        if (!saplingGrew) {
            return;
        }

        // Every log and leaf the growth placed (not the dirt it puts under the trunk)
        List<Grown> grown = null;
        for (final Transaction<BlockSnapshot> transaction : event.getTransactions()) {
            if (!transaction.isValid()) {
                continue;
            }
            final BlockType replacement = transaction.getFinal().getState().getType();
            final Material material = ((IBlockState) transaction.getFinal().getState()).getMaterial();
            if (material != Material.WOOD && material != Material.LEAVES) {
                continue;
            }
            final World world = transaction.getFinal().getLocation().map(location -> location.getExtent()).orElse(null);
            if (world == null) {
                continue;
            }
            if (grown == null) {
                grown = new ArrayList<>();
            }
            grown.add(new Grown(world, transaction.getFinal().getPosition(), replacement));
        }

        if (grown == null) {
            return;
        }

        // Next tick: Sponge records a block change's owner after the event, so clearing it now would be undone
        final List<Grown> toClear = grown;
        Task.builder()
                .delayTicks(1)
                .execute(() -> {
                    for (final Grown block : toClear) {
                        // Only if the tree is still there (not cut down or replaced in the meantime)
                        if (block.world.isLoaded() && block.world.getBlockType(block.position) == block.type) {
                            block.world.setCreator(block.position, null);
                            block.world.setNotifier(block.position, null);
                        }
                    }
                })
                .submit(this.container);
    }

    private static final class Grown {

        final World world;
        final Vector3i position;
        final BlockType type;

        Grown(final World world, final Vector3i position, final BlockType type) {
            this.world = world;
            this.position = position;
            this.type = type;
        }
    }
}
