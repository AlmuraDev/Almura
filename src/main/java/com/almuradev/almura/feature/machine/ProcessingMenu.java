/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.machine;

import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * A processing machine's menu, as 3.5's {@code ProcessingContainer}: the input slot above, the output slot below (laid out on 3.5's
 * screen), then the player's inventory. What the machine will make sits in a slot of its own that can't be touched (26.3's clients don't
 * have the recipes, so the server shows it). Progress, the selected output, Start and how many outputs there are come to the client as
 * the menu's data; the selector's and Start's buttons come back as vanilla's menu button clicks, as the enchanting table's.
 */
public final class ProcessingMenu extends AbstractContainerMenu {

    /** Previous output. */
    public static final int BUTTON_PREVIOUS = 0;
    /** Next output. */
    public static final int BUTTON_NEXT = 1;
    /** Start / Stop (when the input has a choice of outputs). */
    public static final int BUTTON_START_STOP = 2;
    // The machine's slots (two, or four with the water slots), then the preview, then the player's 36
    private static final int PLAYER_SLOTS = 36;
    // Where the preview sits: in the middle, or top left on machines that use water (their water gauge is in the middle), as 3.5's
    public static final int PREVIEW_X = 79, PREVIEW_Y = 26, WATER_PREVIEW_X = 26, WATER_PREVIEW_Y = 19;

    private final int machineSlots, previewSlot, playerStart;
    private final Container machine;
    private final ContainerData data;
    private final MachineType type;

    ProcessingMenu(final MenuType<ProcessingMenu> menuType, final int containerId, final Inventory inventory, final Container machine,
        final Container preview, final ContainerData data, final MachineType type) {
        super(menuType, containerId);
        this.machine = machine;
        this.data = data;
        this.type = type;
        this.machineSlots = type.usesWater() ? 4 : 2;
        this.previewSlot = this.machineSlots;
        this.playerStart = this.machineSlots + 1;
        // Where the background's input and output slot frames are: the wash plant's sit 3 pixels further left than the other machines'
        final int slotX = type.usesWater() ? 124 : 127;
        this.addSlot(new Slot(machine, ProcessingBlockEntity.INPUT_SLOT, slotX, 17, Slot.Section.INPUT) {
            @Override
            public boolean mayPlace(final ItemStack stack) {
                return machine.canPlaceItem(this.getContainerSlot(), stack);
            }
        });
        this.addSlot(new Slot(machine, ProcessingBlockEntity.OUTPUT_SLOT, slotX, 62, Slot.Section.RESULT) {
            @Override
            public boolean mayPlace(final ItemStack stack) {
                // Output only
                return false;
            }
        });
        if (type.usesWater()) {
            // Water buckets above, their emptied buckets below
            this.addSlot(new Slot(machine, ProcessingBlockEntity.WATER_INPUT_SLOT, 60, 17, Slot.Section.SECOND_INPUT) {
                @Override
                public boolean mayPlace(final ItemStack stack) {
                    return machine.canPlaceItem(this.getContainerSlot(), stack);
                }
            });
            this.addSlot(new Slot(machine, ProcessingBlockEntity.WATER_OUTPUT_SLOT, 60, 62, Slot.Section.RESULT) {
                @Override
                public boolean mayPlace(final ItemStack stack) {
                    return false;
                }
            });
        }
        this.addSlot(new Slot(preview, 0, type.usesWater() ? WATER_PREVIEW_X : PREVIEW_X, type.usesWater() ? WATER_PREVIEW_Y : PREVIEW_Y, Slot.Section.CONTAINER) {
            @Override
            public boolean mayPlace(final ItemStack stack) {
                return false;
            }

            @Override
            public boolean mayPickup(final Player player) {
                return false;
            }

            @Override
            public boolean isHighlightable() {
                return false;
            }
        });
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                this.addSlot(new Slot(inventory, column + row * 9 + 9, 8 + column * 18, 84 + row * 18, Slot.Section.INVENTORY));
            }
        }
        for (int column = 0; column < 9; column++) {
            this.addSlot(new Slot(inventory, column, 8 + column * 18, 142, Slot.Section.HOTBAR));
        }
        this.addDataSlots(data);
    }

    /**
     * The client's menu: the machine the server named, its slots filled by the server.
     */
    static ProcessingMenu client(final MenuType<ProcessingMenu> menuType, final int containerId, final Inventory inventory, final int type) {
        // On the client the input takes anything (and the water slot water buckets); the server says no, and puts it back
        final MachineType machineType = MachineType.byOrdinal(type);
        return new ProcessingMenu(menuType, containerId, inventory, new SimpleContainer(machineType.usesWater() ? 4 : 2) {
            @Override
            public boolean canPlaceItem(final int slot, final ItemStack stack) {
                return slot == ProcessingBlockEntity.INPUT_SLOT
                    || slot == ProcessingBlockEntity.WATER_INPUT_SLOT && stack.is(Items.WATER_BUCKET);
            }
        }, new SimpleContainer(1), new SimpleContainerData(ProcessingBlockEntity.DATA_COUNT), machineType);
    }

    public MachineType type() {
        return this.type;
    }

    /**
     * What the server last said for a piece of the machine's data ({@code ProcessingBlockEntity.DATA_...}).
     */
    public int data(final int index) {
        return this.data.get(index);
    }

    /**
     * A value the server sent in two 16-bit halves ({@code ProcessingBlockEntity.DATA_WATER}, {@code DATA_ENERGY}).
     */
    public int value(final int lowIndex) {
        return (this.data.get(lowIndex + 1) & 0xFFFF) << 16 | this.data.get(lowIndex) & 0xFFFF;
    }

    /**
     * The output the machine will make, or nothing.
     */
    public ItemStack preview() {
        return this.getSlot(this.previewSlot).getItem();
    }

    @Override
    public boolean stillValid(final Player player) {
        return this.machine.stillValid(player);
    }

    @Override
    public boolean clickMenuButton(final Player player, final int id) {
        if (!(this.machine instanceof final ProcessingBlockEntity entity)) {
            return false;
        }
        if (id == BUTTON_PREVIOUS || id == BUTTON_NEXT) {
            entity.cycleSelection(id == BUTTON_NEXT ? 1 : -1);
            return true;
        }
        if (id == BUTTON_START_STOP) {
            entity.toggleStarted();
            return true;
        }
        return false;
    }

    @Override
    public ItemStack quickMoveStack(final Player player, final int index) {
        final Slot slot = this.slots.get(index);
        final int previewSlot = this.previewSlot, playerStart = this.playerStart;
        if (index == previewSlot || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        final ItemStack stack = slot.getItem();
        final ItemStack original = stack.copy();
        if (index < this.machineSlots) {
            // Machine to the player's inventory
            if (!this.moveItemStackTo(stack, playerStart, playerStart + PLAYER_SLOTS, true)) {
                return ItemStack.EMPTY;
            }
            slot.onQuickCraft(stack, original);
        } else if (this.type.usesWater() && stack.is(Items.WATER_BUCKET)) {
            // Water buckets to the water slot
            if (!this.moveItemStackTo(stack, ProcessingBlockEntity.WATER_INPUT_SLOT, ProcessingBlockEntity.WATER_INPUT_SLOT + 1, false)) {
                return ItemStack.EMPTY;
            }
        } else if (this.slots.get(ProcessingBlockEntity.INPUT_SLOT).mayPlace(stack)) {
            // To the input
            if (!this.moveItemStackTo(stack, ProcessingBlockEntity.INPUT_SLOT, ProcessingBlockEntity.INPUT_SLOT + 1, false)) {
                return ItemStack.EMPTY;
            }
        } else if (index < playerStart + 27) {
            // Main inventory to the hotbar
            if (!this.moveItemStackTo(stack, playerStart + 27, playerStart + PLAYER_SLOTS, false)) {
                return ItemStack.EMPTY;
            }
        } else if (!this.moveItemStackTo(stack, playerStart, playerStart + 27, false)) {
            // Hotbar to the main inventory
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        if (stack.getCount() == original.getCount()) {
            return ItemStack.EMPTY;
        }
        slot.onTake(player, stack);
        return original;
    }
}
