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
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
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
