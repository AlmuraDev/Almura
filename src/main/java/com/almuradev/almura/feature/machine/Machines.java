/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.machine;

import com.almuradev.almura.Almura;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.transfer.item.VanillaContainerWrapper;
import net.neoforged.neoforge.transfer.item.WorldlyContainerWrapper;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * Registers Almura's processing machines ({@link MachineType}: the seed processor, kitchen slicer and kitchen grinder): their blocks, items
 * (in the Agriculture tab, as 3.5's), block entity and menu.
 */
public final class Machines {

    private static final String TAB = Almura.ID + ":agriculture";
    private static final Map<MachineType, ProcessingBlock> blocks = new EnumMap<>(MachineType.class);
    private static @Nullable BlockEntityType<ProcessingBlockEntity> blockEntityType;
    private static @Nullable MenuType<ProcessingMenu> menuType;

    private Machines() {
    }

    public static BlockEntityType<ProcessingBlockEntity> blockEntityType() {
        return Objects.requireNonNull(blockEntityType, "The machines' block entity isn't registered yet");
    }

    public static MenuType<ProcessingMenu> menuType() {
        return Objects.requireNonNull(menuType, "The machines' menu isn't registered yet");
    }

    /**
     * @return the menu, or null before it is registered (for the client's screen registration)
     */
    public static @Nullable MenuType<ProcessingMenu> menuTypeOrNull() {
        return menuType;
    }

    public static Collection<ProcessingBlock> blocks() {
        return blocks.values();
    }

    /**
     * Registers the blocks: 3.5's hardness 3.5, resistance 10, metal. The kitchen machines' shaped models aren't solid.
     */
    public static void registerBlocks(final RegisterEvent.RegisterHelper<Block> helper) {
        for (final MachineType type : MachineType.values()) {
            // A machine whose mod isn't loaded (the wash plant without Tech Reborn) isn't registered at all
            if (!type.available()) {
                continue;
            }
            BlockBehaviour.Properties properties = BlockBehaviour.Properties.of().setId(ResourceKey.create(Registries.BLOCK, type.id()))
                .strength(3.5f, 10f).mapColor(MapColor.METAL).sound(BlockSoundSets.METAL);
            if (type.customModel()) {
                properties = properties.noOcclusion();
            }
            final ProcessingBlock block = new ProcessingBlock(properties, type);
            blocks.put(type, block);
            helper.register(type.id(), block);
        }
    }

    /**
     * Registers their items, added to the Agriculture tab.
     */
    public static void registerItems(final RegisterEvent.RegisterHelper<Item> helper, final BiConsumer<String, Item> addToTab) {
        for (final Map.Entry<MachineType, ProcessingBlock> entry : blocks.entrySet()) {
            final Identifier id = entry.getKey().id();
            final Item item = new BlockItem(entry.getValue(), new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id))
                .useBlockDescriptionPrefix());
            helper.register(id, item);
            addToTab.accept(TAB, item);
        }
    }

    /**
     * The working sounds of the machines that have one (the wash plant's), for the machines that are there.
     */
    public static void registerSounds(final RegisterEvent.RegisterHelper<SoundEvent> helper) {
        for (final MachineType type : MachineType.values()) {
            final Identifier sound = type.sound();
            if (sound != null && type.available()) {
                helper.register(sound, SoundEvent.createVariableRangeEvent(sound));
            }
        }
    }

    /**
     * Pipes and hoppers of any mod reach the machines' slots through NeoForge's item capability, by side as hoppers do (input on the left,
     * output on the right, seen from the front). Pipes fill the wash plant's water tank (NeoForge's fluids), and Tech Reborn's cables and
     * generators power it (NeoForge's energy); BuildCraft's engines too when BuildCraft is loaded ({@link MachinesMj}). Machines without water
     * or power show neither.
     */
    public static void onRegisterCapabilities(final RegisterCapabilitiesEvent event) {
        if (blockEntityType == null) {
            return;
        }
        event.registerBlockEntity(Capabilities.Item.BLOCK, blockEntityType,
            (machine, side) -> side == null ? VanillaContainerWrapper.of(machine) : new WorldlyContainerWrapper(machine, side));
        event.registerBlockEntity(Capabilities.Fluid.BLOCK, blockEntityType, (machine, side) -> machine.waterHandler());
        event.registerBlockEntity(Capabilities.Energy.BLOCK, blockEntityType, (machine, side) -> machine.energyHandler());
        MachinesMj.register(event);
    }

    public static void registerBlockEntityType(final RegisterEvent.RegisterHelper<BlockEntityType<?>> helper) {
        blockEntityType = new BlockEntityType<>(ProcessingBlockEntity::new, new HashSet<>(blocks.values()));
        helper.register(Identifier.fromNamespaceAndPath(Almura.ID, "processing_machine"), blockEntityType);
    }

    @SuppressWarnings("unchecked")
    public static void registerMenu(final RegisterEvent.RegisterHelper<MenuType<?>> helper) {
        final MenuType<ProcessingMenu>[] holder = new MenuType[1];
        holder[0] = IMenuTypeExtension.create((id, inventory, buffer) -> ProcessingMenu.client(holder[0], id, inventory, buffer.readVarInt()));
        menuType = holder[0];
        helper.register(Identifier.fromNamespaceAndPath(Almura.ID, "processing_machine"), menuType);
    }
}
