/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.machine;

import com.almuradev.almura.Almura;
import com.almuradev.almura.feature.machine.recipe.ProcessingRecipes;
import com.almuradev.almura.feature.machine.recipe.SeedProcessorRecipes;
import com.almuradev.almura.feature.machine.recipe.ToolRecipes;
import com.almuradev.almura.feature.machine.recipe.WashPlantRecipes;
import net.minecraft.resources.Identifier;
import net.neoforged.fml.ModList;
import org.jspecify.annotations.Nullable;

/**
 * Almura's processing machines, as 3.5's: they all share the same block, block entity, menu and screen; each only differs in which recipes it
 * runs, whether it waits for Start, and whether it needs water and power (the wash plant).
 */
public enum MachineType {

    /** Crops and ingredients into the seeds a crafting table would give. */
    SEED_PROCESSOR("machine/seed_processor", new SeedProcessorRecipes(), false, false),
    /** Replaces crafting with the knife and the grater. */
    KITCHEN_SLICER("machine/kitchen_slicer", new ToolRecipes("almura:normal/tool/knife", "almura:normal/tool/grater"), true, true),
    /** Replaces crafting with the grinder. */
    KITCHEN_GRINDER("machine/kitchen_grinder", new ToolRecipes("almura:normal/tool/grinder"), true, true),
    /**
     * Cobblestone, dirt and gravel washed for gold nuggets, as 3.5's Paydirt wash plant was set up (its paydirt.cfg): 15% a wash, 50 ticks,
     * 300 mB of water and 5,000 power a wash (Paydirt's EU); a 32,000 mB tank and a 100,000 power buffer, a tenth of Paydirt's, taking power
     * at high voltage (512 a tick; Paydirt's took low voltage, 32), so Tech Reborn's power keeps it going. Power from Tech Reborn (NeoForge's energy) or BuildCraft (MJ). Only there with Tech Reborn loaded.
     */
    WASHPLANT("machine/washplant", new WashPlantRecipes(), false, false, "techreborn", "machine.washplant", 50, 32_000, 300, 100_000, 100, 512);

    // About 1.65 seconds per operation, as 3.5's machines
    private static final int DEFAULT_PROCESS_TICKS = 33;

    private final Identifier id;
    private final ProcessingRecipes recipes;
    private final boolean startOnChoice;
    private final boolean customModel;
    // The mod the machine needs to exist at all (its block, item and recipe), or null
    private final @Nullable String requiredMod;
    private final @Nullable Identifier sound;
    // Water tank size and water used per operation, in mB; 0 for machines that don't use water
    private final int waterCapacity, waterPerOperation;
    // Ticks an operation takes
    private final int processTicks;
    // Energy buffer, energy used per tick of work and taken in per tick at most; 0 for machines that need no power
    private final int energyCapacity, energyPerTick, maxEnergyIn;

    MachineType(final String path, final ProcessingRecipes recipes, final boolean startOnChoice, final boolean customModel) {
        this(path, recipes, startOnChoice, customModel, null, null, DEFAULT_PROCESS_TICKS, 0, 0, 0, 0, 0);
    }

    MachineType(final String path, final ProcessingRecipes recipes, final boolean startOnChoice, final boolean customModel,
        final @Nullable String requiredMod, final @Nullable String sound, final int processTicks, final int waterCapacity,
        final int waterPerOperation, final int energyCapacity, final int energyPerTick, final int maxEnergyIn) {
        this.id = Identifier.fromNamespaceAndPath(Almura.ID, path);
        this.recipes = recipes;
        this.startOnChoice = startOnChoice;
        this.customModel = customModel;
        this.requiredMod = requiredMod;
        this.sound = sound == null ? null : Identifier.fromNamespaceAndPath(Almura.ID, sound);
        this.waterCapacity = waterCapacity;
        this.waterPerOperation = waterPerOperation;
        this.processTicks = processTicks;
        this.energyCapacity = energyCapacity;
        this.energyPerTick = energyPerTick;
        this.maxEnergyIn = maxEnergyIn;
    }

    /** The block's and item's id. */
    public Identifier id() {
        return this.id;
    }

    /** Server only. */
    public ProcessingRecipes recipes() {
        return this.recipes;
    }

    /**
     * Whether the machine waits for the player to press Start when its input has more than one recipe (so it doesn't begin making the first
     * output before they've picked one). Inputs with a single recipe always start on their own.
     */
    public boolean startOnChoice() {
        return this.startOnChoice;
    }

    /**
     * Whether the block is a shaped (OBJ) model rather than a full cube, so it isn't solid and its outline fits the model.
     */
    public boolean customModel() {
        return this.customModel;
    }

    /**
     * Whether the machine exists in this game: the mod it needs is loaded (the wash plant: Tech Reborn, whose power and parts it uses).
     */
    public boolean available() {
        return this.requiredMod == null || ModList.get().isLoaded(this.requiredMod);
    }

    /** The sound played now and then while it works, or null. */
    public @Nullable Identifier sound() {
        return this.sound;
    }

    public boolean usesWater() {
        return this.waterCapacity > 0;
    }

    public int waterCapacity() {
        return this.waterCapacity;
    }

    public int waterPerOperation() {
        return this.waterPerOperation;
    }

    public boolean usesEnergy() {
        return this.energyCapacity > 0;
    }

    public int energyCapacity() {
        return this.energyCapacity;
    }

    public int energyPerTick() {
        return this.energyPerTick;
    }

    /** Power taken in a tick at most. */
    public int maxEnergyIn() {
        return this.maxEnergyIn;
    }

    /** Ticks an operation takes. */
    public int processTicks() {
        return this.processTicks;
    }

    static MachineType byOrdinal(final int ordinal) {
        final MachineType[] types = values();
        return types[Math.floorMod(ordinal, types.length)];
    }
}
