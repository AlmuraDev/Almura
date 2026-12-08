/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.treefeller;

import com.almuradev.almura.Almura;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.SaplingBlock;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.spongepowered.api.ResourceKey;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.block.BlockSnapshot;
import org.spongepowered.api.block.BlockType;
import org.spongepowered.api.block.transaction.BlockTransactionReceipt;
import org.spongepowered.api.data.Keys;
import org.spongepowered.api.event.Listener;
import org.spongepowered.api.event.Order;
import org.spongepowered.api.event.block.ChangeBlockEvent;
import org.spongepowered.api.scheduler.Task;
import org.spongepowered.api.util.Ticks;
import org.spongepowered.api.world.server.ServerLocation;
import org.spongepowered.api.world.server.ServerWorld;
import org.spongepowered.math.vector.Vector3i;
import org.spongepowered.plugin.PluginContainer;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Only loaded with Sponge present; see {@link SaplingOwners}.
 */
final class SpongeSaplingOwners {

    private final PluginContainer plugin;

    private SpongeSaplingOwners(final PluginContainer plugin) {
        this.plugin = plugin;
    }

    @Listener(order = Order.POST)
    public void onChangeBlock(final ChangeBlockEvent.Post event) {
        // A tree grew in this change: a sapling was replaced by something else (its bottom log)
        boolean saplingGrew = false;
        for (final BlockTransactionReceipt receipt : event.receipts()) {
            if (minecraft(receipt.originalBlock()).getBlock() instanceof SaplingBlock
                && !(minecraft(receipt.finalBlock()).getBlock() instanceof SaplingBlock)) {
                saplingGrew = true;
                break;
            }
        }
        if (!saplingGrew) {
            return;
        }

        // Every log and leaf the growth placed (not the dirt it puts under the trunk)
        final List<Grown> grown = new ArrayList<>();
        for (final BlockTransactionReceipt receipt : event.receipts()) {
            final BlockSnapshot block = receipt.finalBlock();
            final net.minecraft.world.level.block.state.BlockState state = minecraft(block);
            if (state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES)) {
                grown.add(new Grown(block.world(), block.position(), block.state().type()));
            }
        }
        if (grown.isEmpty()) {
            return;
        }

        // Next tick: Sponge records a block change's owner after the event, so clearing it now would be undone
        Sponge.server().scheduler().submit(Task.builder()
            .plugin(this.plugin)
            .delay(Ticks.of(1))
            .execute(() -> {
                for (final Grown block : grown) {
                    final Optional<ServerWorld> world = Sponge.server().worldManager().world(block.world());
                    // Only if the tree is still there (not cut down or replaced in the meantime)
                    if (world.isPresent() && world.get().isLoaded() && world.get().block(block.position()).type().equals(block.type())) {
                        final ServerLocation location = world.get().location(block.position());
                        location.remove(Keys.CREATOR);
                        location.remove(Keys.NOTIFIER);
                    }
                }
            })
            .build());
    }

    private static net.minecraft.world.level.block.state.BlockState minecraft(final BlockSnapshot snapshot) {
        return (net.minecraft.world.level.block.state.BlockState) snapshot.state();
    }

    private record Grown(ResourceKey world, Vector3i position, BlockType type) {
    }

    public static final class Hooks {

        @SubscribeEvent
        public void onServerStarted(final ServerStartedEvent event) {
            final Optional<PluginContainer> almura = Sponge.pluginManager().plugin(Almura.ID);
            if (almura.isEmpty()) {
                return;
            }
            Sponge.eventManager().registerListeners(almura.get(), new SpongeSaplingOwners(almura.get()), MethodHandles.lookup());
        }
    }
}
