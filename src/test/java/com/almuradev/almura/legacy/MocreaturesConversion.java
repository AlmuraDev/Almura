/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.legacy;

import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/**
 * Mo' Creatures' animals and monsters (3.5's 12.0.7) to its 26.3 port, when the port is loaded. 3.5 saved them by the port's own names
 * ({@code mocreatures:kitty}) with the fields the port still reads ({@code Tamed}, {@code OwnerUUID}, {@code PetId}, {@code Saddle},
 * {@code KittyState}…), but kept age, adulthood, name and type at the top of the entity, where most of the port's kinds now read them from
 * a {@code MoCData} compound: they are copied there, the top ones left for the kinds that still read them there. The game's upgrade does the
 * rest (UUID, position, attributes), as for any entity.
 * <p>
 * Entities saved under the much older {@code MoCreatures.<Name>} names weren't loaded by 3.5's Mo' Creatures either (nobody saw them) and
 * stay left out.
 */
final class MocreaturesConversion {

    private static final String NS = "mocreatures";
    private static final List<String> MOC_DATA = List.of("Adult", "Edad", "Name", "TypeInt");
    // 1.12 names the port splits by type: scorpions by TypeInt (dirt, cave, nether, frost; the port has no frost scorpion)
    private static final Map<Integer, String> SCORPIONS = Map.of(1, "dirtscorpion", 2, "cavescorpion", 3, "firescorpion", 4, "cavescorpion");

    private final boolean active = BuiltInRegistries.ENTITY_TYPE.containsKey(Identifier.fromNamespaceAndPath(NS, "kitty"));
    // 1.12's blocks (each with a wyvern and an ogre lair kind by metadata) as the port's: it has only the Wyvern Lair's
    private static final Map<String, String> BLOCKS = Map.of(
        "mocstone", "wyvstone",
        "mocgrass", "wyvgrass",
        "mocdirt", "wyvdirt",
        "mocleaves", "wyvwood_leaves",
        "moclog", "wyvwood_log",
        "moctallgrass", "tall_wyvgrass",
        "mocwoodplank", "wyvwood_planks");

    boolean handlesBlock(final String name) {
        return this.active && name.startsWith(NS + ":");
    }

    /**
     * Renames the 1.12 blocks' item stacks anywhere in a tag (chests, players) to the port's before the game's upgrade.
     */
    void preItems(final @Nullable Tag tag) {
        if (!this.active || tag == null) {
            return;
        }
        if (tag instanceof final CompoundTag compound) {
            final String id = compound.getStringOr("id", "");
            if (id.startsWith(NS + ":") && compound.contains("Count")) {
                final String path = BLOCKS.get(id.substring(NS.length() + 1));
                if (path != null) {
                    compound.putString("id", NS + ":" + path);
                    compound.putShort("Damage", (short) 0);
                }
            }
            for (final String key : List.copyOf(compound.keySet())) {
                this.preItems(compound.get(key));
            }
        } else if (tag instanceof final ListTag list) {
            list.forEach(this::preItems);
        }
    }

    /**
     * A 1.12 Mo' Creatures block as the port's, or null when the port has none.
     */
    @Nullable BlockState state(final String name, final int meta) {
        final String path = BLOCKS.get(name.substring(NS.length() + 1));
        final Identifier id = path == null ? null : Identifier.fromNamespaceAndPath(NS, path);
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) {
            return null;
        }
        BlockState state = BuiltInRegistries.BLOCK.getValue(id).defaultBlockState();
        // Logs keep their direction (1.12's metadata bits 4 and 8)
        if (state.hasProperty(BlockStateProperties.AXIS)) {
            state = state.setValue(BlockStateProperties.AXIS, switch (meta & 12) {
                case 4 -> Direction.Axis.X;
                case 8 -> Direction.Axis.Z;
                default -> Direction.Axis.Y;
            });
        }
        // Leaves stay: 26.3 would count them all too far from a log until the game rechecked them, and let them decay
        if (state.hasProperty(BlockStateProperties.PERSISTENT)) {
            state = state.setValue(BlockStateProperties.PERSISTENT, true);
        }
        return state;
    }

    boolean handlesEntity(final String id) {
        return this.active && id.startsWith(NS + ":");
    }

    /**
     * Readies a 1.12 entity for the game's upgrade: its 26.3 name and its {@code MoCData}.
     *
     * @return false when the port has no such entity
     */
    boolean convert(final CompoundTag entity) {
        String path = entity.getStringOr("id", "").substring(NS.length() + 1);
        if (path.equals("scorpion")) {
            path = SCORPIONS.getOrDefault(entity.getIntOr("TypeInt", 1), "dirtscorpion");
        }
        final Identifier id = Identifier.fromNamespaceAndPath(NS, path);
        if (!BuiltInRegistries.ENTITY_TYPE.containsKey(id)) {
            return false;
        }
        entity.putString("id", id.toString());
        final CompoundTag data = entity.getCompoundOrEmpty("MoCData").copy();
        for (final String key : MOC_DATA) {
            final @Nullable Tag value = entity.get(key);
            if (value != null && !data.contains(key)) {
                data.put(key, value.copy());
            }
        }
        if (!data.isEmpty()) {
            entity.put("MoCData", data);
        }
        return true;
    }
}
