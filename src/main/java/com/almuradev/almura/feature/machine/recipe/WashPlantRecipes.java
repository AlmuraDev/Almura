/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.machine.recipe;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * What the wash plant makes, as 3.5's Paydirt wash plant was set up (its paydirt.cfg): cobblestone, dirt or gravel washed for a gold nugget,
 * 15% of the time; the input is used up either way.
 */
public final class WashPlantRecipes extends ProcessingRecipes {

    /** Chance of a gold nugget per cobblestone, dirt or gravel washed: Paydirt's "cobblestone/dirt/gravel percentage". */
    public static final double NUGGET_CHANCE = 0.15;

    @Override
    public boolean keepsSelection() {
        // One output, whatever goes in
        return true;
    }

    @Override
    protected @Nullable Entry entryFor(final List<Ingredient> ingredients, final ItemStack result) {
        // Nothing comes from crafting recipes
        return null;
    }

    @Override
    protected void addFixedEntries(final List<Entry> entries) {
        final Ingredient input = Ingredient.of(Items.COBBLESTONE, Items.DIRT, Items.GRAVEL);
        entries.add(new Entry(input, 1, new ItemStack(Items.GOLD_NUGGET), NUGGET_CHANCE));
    }
}
