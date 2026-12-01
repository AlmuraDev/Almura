/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.machine.recipe;

import net.minecraft.world.item.ItemStack;

/**
 * One thing a processing machine can make from its input, as 3.5's: {@code inputCount} input items become a copy of the output.
 */
public final class ProcessingRecipe {

    private final int inputCount;
    private final ItemStack output;
    private final double chance;

    ProcessingRecipe(final int inputCount, final ItemStack output, final double chance) {
        this.inputCount = inputCount;
        this.output = output;
        this.chance = chance;
    }

    /**
     * @return how often an operation makes the output (1 for always); the input is used up either way (the wash plant's nuggets)
     */
    public double chance() {
        return this.chance;
    }

    public int inputCount() {
        return this.inputCount;
    }

    /**
     * @return a copy of what's made
     */
    public ItemStack output() {
        return this.output.copy();
    }

    ItemStack outputView() {
        return this.output;
    }
}
