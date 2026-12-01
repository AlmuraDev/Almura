/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.legacy;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Energy Converters (3.5's 1.12 mod) to its 26.3 port, when the port is loaded: the energy bridge keeps its stored energy; the EU consumers
 * and producers keep their tier (1.12's metadata, the port's {@code tier} property) and are now NeoForge's energy (Tech Reborn's); the MJ
 * ones stay MJ. 1.12's Forge Energy, RF and Tesla converters, which 26.3 hasn't, become the EU (energy) ones of the top tier. The
 * converters' own 1.12 data (an EU producer's buffer) isn't carried over: the port keeps none.
 */
final class EnergyConvertersConversion {

    private static final String NS = "energyconverters";
    private static final String[] TIERS = {"lv", "mv", "hv", "ev", "iv"};
    private static final String TOP_TIER = "iv";

    private final boolean active = BuiltInRegistries.BLOCK.containsKey(Identifier.fromNamespaceAndPath(NS, "energy_bridge"));
    private final LegacyWorldConverter.Report report;

    EnergyConvertersConversion(final LegacyWorldConverter.Report report) {
        this.report = report;
    }

    boolean handles(final String name) {
        return this.active && name.startsWith(NS + ":");
    }

    boolean handlesTileEntity(final String id) {
        return this.active && id.startsWith(NS + ":tileentity_");
    }

    /**
     * @return the block's 26.3 state, or null when the port has none
     */
    @Nullable BlockState state(final String name, final int meta) {
        final String path = name.substring(NS.length() + 1);
        final @Nullable Target target = target(path, meta);
        if (target == null) {
            return null;
        }
        final @Nullable Block block = block(target.id());
        if (block == null) {
            return null;
        }
        BlockState state = block.defaultBlockState();
        if (target.tier() != null) {
            state = tier(state, target.tier());
        }
        return state;
    }

    /**
     * The converter's 26.3 block entity, made for its block: the bridge's stored energy, nothing for the converters.
     */
    @Nullable CompoundTag blockEntity(final CompoundTag tileEntity, final BlockState block) {
        final Identifier id = BuiltInRegistries.BLOCK.getKey(block.getBlock());
        if (!id.getNamespace().equals(NS)) {
            return null;
        }
        final CompoundTag blockEntity = new CompoundTag();
        blockEntity.putString("id", id.toString());
        blockEntity.putInt("x", tileEntity.getIntOr("x", 0));
        blockEntity.putInt("y", tileEntity.getIntOr("y", 0));
        blockEntity.putInt("z", tileEntity.getIntOr("z", 0));
        if (id.getPath().equals("energy_bridge")) {
            blockEntity.putDouble("energy", tileEntity.getDoubleOr("energy", 0));
        }
        return blockEntity;
    }

    /**
     * Renames the 1.12 converters' item stacks anywhere in a tag before the game's upgrade, an EU converter's tier (its damage) given as the
     * block state the upgrade makes its {@code minecraft:block_state}.
     */
    void preItems(final @Nullable Tag tag) {
        if (!this.active || tag == null) {
            return;
        }
        if (tag instanceof final CompoundTag compound) {
            if (compound.getStringOr("id", "").startsWith(NS + ":") && compound.contains("Count")) {
                this.preItem(compound);
            }
            for (final String key : List.copyOf(compound.keySet())) {
                this.preItems(compound.get(key));
            }
        } else if (tag instanceof final ListTag list) {
            list.forEach(this::preItems);
        }
    }

    private void preItem(final CompoundTag item) {
        final String path = item.getStringOr("id", "").substring(NS.length() + 1);
        final @Nullable Target target = target(path, item.getShortOr("Damage", (short) 0));
        if (target == null || BuiltInRegistries.ITEM.getOptional(Identifier.parse(target.id())).isEmpty()) {
            return;
        }
        item.putString("id", target.id());
        item.putShort("Damage", (short) 0);
        if (target.tier() != null) {
            final CompoundTag tag = item.getCompoundOrEmpty("tag");
            final CompoundTag blockState = new CompoundTag();
            blockState.putString("tier", target.tier());
            tag.put("BlockStateTag", blockState);
            item.put("tag", tag);
        }
        this.report.converted.merge(NS + " item " + path + " -> " + target.id() + (target.tier() == null ? "" : "[" + target.tier() + "]"),
            item.getByteOr("Count", (byte) 1) & 0xFF, Integer::sum);
    }

    /**
     * @return what a 1.12 block or item (by its path and metadata) is in the port, or null for none
     */
    private static @Nullable Target target(final String path, final int meta) {
        return switch (path) {
            case "energy_bridge", "energy_consumer_mj", "energy_producer_mj" -> new Target(NS + ":" + path, null);
            case "energy_consumer_eu", "energy_producer_eu" -> new Target(NS + ":" + path, TIERS[Math.min(Math.max(meta, 0), TIERS.length - 1)]);
            case "energy_consumer_fe", "energy_consumer_rf", "energy_consumer_tesla" -> new Target(NS + ":energy_consumer_eu", TOP_TIER);
            case "energy_producer_fe", "energy_producer_rf", "energy_producer_tesla" -> new Target(NS + ":energy_producer_eu", TOP_TIER);
            default -> null;
        };
    }

    private record Target(String id, @Nullable String tier) {
    }

    private static BlockState tier(final BlockState state, final String tier) {
        for (final Property<?> property : state.getProperties()) {
            if (property.getName().equals("tier")) {
                return value(state, property, tier);
            }
        }
        return state;
    }

    private static <T extends Comparable<T>> BlockState value(final BlockState state, final Property<?> property, final String name) {
        @SuppressWarnings("unchecked")
        final Property<T> typed = (Property<T>) property;
        return typed.getValue(name).map(value -> state.setValue(typed, value)).orElse(state);
    }

    private static @Nullable Block block(final String id) {
        final Identifier key = Identifier.tryParse(id);
        return key != null && BuiltInRegistries.BLOCK.containsKey(key) ? BuiltInRegistries.BLOCK.getValue(key) : null;
    }
}
