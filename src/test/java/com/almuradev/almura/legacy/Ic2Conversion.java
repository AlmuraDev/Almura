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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/**
 * IndustrialCraft 2 (2.8.221 on 3.5) to Tech Reborn on 4.0, when Tech Reborn is loaded: IC2's ores and storage blocks (one block,
 * {@code ic2:resource}, by metadata), its rubber trees, and its common items (ingots, dusts, plates, crushed and purified ores, cables,
 * circuits and the like), each as Tech Reborn's or vanilla's match.
 * <p>
 * With {@code -Palmura.convert.ic2Machines=true}, IC2's machines and placed cables (one block, {@code ic2:te}, whose tile entity names
 * the machine) become Tech Reborn's: each machine its match facing the same way, with an empty block entity of its own (its stored energy,
 * work and items aren't carried over; the items are counted in the report), each cable Tech Reborn's of its kind, its connections worked
 * out from its neighbours when the chunk first loads. A machine Tech Reborn has no match for is left out.
 */
final class Ic2Conversion {

    private static final String NS = "ic2";
    // ic2:resource by metadata (IC2's ResourceBlock order)
    private static final String[] RESOURCE_BLOCKS = {
        "minecraft:smooth_basalt", "minecraft:copper_ore", "techreborn:lead_ore", "techreborn:tin_ore", "techreborn:uranium_ore",
        "techreborn:bronze_storage_block", "minecraft:copper_block", "techreborn:lead_storage_block", "techreborn:steel_storage_block",
        "techreborn:tin_storage_block", "techreborn:raw_uranium_storage_block", "minecraft:stone_bricks", "techreborn:basic_machine_frame",
        "techreborn:advanced_machine_frame", "minecraft:stone_bricks", "techreborn:silver_storage_block"};
    private static final Map<String, String> BLOCKS = Map.of(
        "ic2:rubber_wood", "techreborn:rubber_log",
        "ic2:leaves", "techreborn:rubber_leaves",
        "ic2:sapling", "techreborn:rubber_sapling");
    // Items by IC2's metadata (its IngotResourceType, DustResourceType, PlateResourceType, OreResourceType, CraftingItemType and
    // MiscResourceType ids); each candidate in turn, the first 26.3 has
    private static final String[] INGOTS = {"techreborn:mixed_metal_ingot", "techreborn:bronze_ingot", "minecraft:copper_ingot",
        "techreborn:lead_ingot", "techreborn:silver_ingot", "techreborn:steel_ingot", "techreborn:tin_ingot", "techreborn:refined_iron_ingot",
        "techreborn:raw_uranium"};
    private static final String[] DUSTS = {"bronze", "clay", "coal", "coal", "copper", "diamond", null, "gold", "iron", "lazurite", "lead",
        null, "obsidian", "quartz", "silver", null, "sulfur", "tin", "small_bronze", "small_copper", "small_gold", "small_iron",
        "small_lazurite", "small_lead", null, "small_obsidian", "small_silver", "small_sulfur", "small_tin", null, "netherrack", "ender_pearl",
        "ender_eye", null, "emerald", "small_emerald", "small_diamond"};
    private static final String[] PLATES = {"bronze", "copper", "gold", "iron", "lapis", "lead", "obsidian", "steel", "tin"};
    private static final String[] ORES = {"copper", "gold", "iron", "lead", "silver", "tin", "uranium"};
    private static final Map<Integer, String> CRAFTING = Map.ofEntries(
        Map.entry(0, "techreborn:rubber"), Map.entry(1, "techreborn:electronic_circuit"), Map.entry(2, "techreborn:advanced_circuit"),
        Map.entry(3, "techreborn:advanced_alloy_plate"), Map.entry(4, "techreborn:iridium_alloy_plate"), Map.entry(13, "techreborn:carbon_fiber"),
        Map.entry(14, "techreborn:carbon_mesh"), Map.entry(15, "techreborn:carbon_plate"), Map.entry(19, "minecraft:diamond"),
        Map.entry(23, "techreborn:scrap"), Map.entry(24, "techreborn:scrap_box"));
    private static final Map<Integer, String> MISC = Map.of(0, "techreborn:ashes_dust", 1, "techreborn:raw_iridium", 2, "techreborn:iridium_nugget",
        4, "techreborn:sap");
    // IC2's CableType order, and its cables in Tech Reborn (insulated where IC2's was)
    private static final String[] CABLES = {"copper", "glassfiber", "gold", "hv", "tin"};
    private static final Map<String, String> SIMPLE_ITEMS = Map.of(
        "ic2:treetap", "techreborn:treetap",
        "ic2:re_battery", "techreborn:red_cell_battery");

    // IC2's machines (their tile entity names) as Tech Reborn's; each candidate in turn, the first 26.3 has
    private static final Map<String, List<String>> MACHINES = Map.ofEntries(
        Map.entry("macerator", List.of("techreborn:grinder")),
        Map.entry("electric_furnace", List.of("techreborn:electric_furnace")),
        Map.entry("induction_furnace", List.of("techreborn:electric_furnace")),
        Map.entry("iron_furnace", List.of("techreborn:iron_furnace")),
        Map.entry("compressor", List.of("techreborn:compressor")),
        Map.entry("extractor", List.of("techreborn:extractor")),
        Map.entry("recycler", List.of("techreborn:recycler")),
        Map.entry("canner", List.of("techreborn:solid_canning_machine")),
        Map.entry("centrifuge", List.of("techreborn:industrial_centrifuge")),
        Map.entry("ore_washing_plant", List.of("techreborn:industrial_grinder", "techreborn:grinder")),
        Map.entry("blast_furnace", List.of("techreborn:industrial_blast_furnace")),
        Map.entry("batch_crafter", List.of("techreborn:auto_crafting_table")),
        Map.entry("industrial_workbench", List.of("minecraft:crafting_table")),
        Map.entry("generator", List.of("techreborn:solid_fuel_generator")),
        Map.entry("geo_generator", List.of("techreborn:thermal_generator")),
        Map.entry("water_generator", List.of("techreborn:water_mill")),
        Map.entry("wind_generator", List.of("techreborn:wind_mill")),
        Map.entry("solar_generator", List.of("techreborn:basic_solar_panel")),
        Map.entry("nuclear_reactor", List.of("techreborn:nuclear_reactor")),
        Map.entry("reactor_chamber", List.of("techreborn:reactor_chamber")),
        Map.entry("chunk_loader", List.of("techreborn:chunk_loader")),
        Map.entry("batbox", List.of("techreborn:low_voltage_su")),
        Map.entry("cesu", List.of("techreborn:medium_voltage_su")),
        Map.entry("mfe", List.of("techreborn:medium_voltage_su")),
        Map.entry("mfsu", List.of("techreborn:high_voltage_su")),
        Map.entry("lv_transformer", List.of("techreborn:lv_transformer")),
        Map.entry("mv_transformer", List.of("techreborn:mv_transformer")),
        Map.entry("hv_transformer", List.of("techreborn:hv_transformer")),
        Map.entry("ev_transformer", List.of("techreborn:ev_transformer")));

    private final boolean active = BuiltInRegistries.BLOCK.containsKey(Identifier.fromNamespaceAndPath("techreborn", "tin_ore"));
    private final boolean machines = this.active && Boolean.parseBoolean(System.getProperty("almura.convert.ic2Machines", "false"));
    private final LegacyWorldConverter.Report report;

    Ic2Conversion(final LegacyWorldConverter.Report report) {
        this.report = report;
    }

    boolean active() {
        return this.active;
    }

    boolean handles(final String name) {
        return this.active && (name.equals("ic2:resource") || BLOCKS.containsKey(name) || this.machines && name.equals("ic2:te"));
    }

    boolean handlesTileEntity(final String id) {
        return this.machines && id.startsWith(NS + ":");
    }

    /**
     * @param tileEntity a machine's or cable's 1.12 tile entity
     * @return its Tech Reborn block, facing as it did, or null when Tech Reborn has none
     */
    @Nullable BlockState machine(final @Nullable CompoundTag tileEntity) {
        if (tileEntity == null) {
            return null;
        }
        final String kind = tileEntity.getStringOr("id", "").substring(NS.length() + 1);
        if (kind.equals("cable")) {
            final @Nullable String cable = this.cableBlock(tileEntity);
            return cable == null ? null : block(cable).defaultBlockState();
        }
        final @Nullable List<String> candidates = MACHINES.get(kind);
        if (candidates == null) {
            return null;
        }
        for (final String id : candidates) {
            final @Nullable Block block = block(id);
            if (block != null) {
                BlockState state = block.defaultBlockState();
                final Direction facing = Direction.from3DDataValue(tileEntity.getShortOr("facing", (short) 2));
                for (final Property<?> property : state.getProperties()) {
                    if (property.getName().equals("facing") && property.getValueClass() == Direction.class) {
                        state = facing(state, property, facing);
                    }
                }
                return state;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static BlockState facing(final BlockState state, final Property<?> property, final Direction facing) {
        final Property<Direction> directions = (Property<Direction>) property;
        if (directions.getPossibleValues().contains(facing)) {
            return state.setValue(directions, facing);
        }
        return state;
    }

    /**
     * @return whether a placed block is one of Tech Reborn's cables, whose connections the game works out on first load
     */
    static boolean isCable(final BlockState state) {
        final Identifier id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id.getNamespace().equals("techreborn") && id.getPath().endsWith("_cable");
    }

    /**
     * The machine's or cable's 26.3 block entity, empty but for where it is (the block's own), or null when its block has none. Its 1.12
     * items are counted as left behind.
     */
    @Nullable CompoundTag blockEntity(final CompoundTag tileEntity, final BlockState block) {
        int items = 0;
        for (final String slots : tileEntity.getCompoundOrEmpty("InvSlots").keySet()) {
            for (final Tag item : tileEntity.getCompoundOrEmpty("InvSlots").getCompoundOrEmpty(slots).getListOrEmpty("Contents")) {
                if (item instanceof final CompoundTag stack) {
                    items += stack.getByteOr("Count", (byte) 1) & 0xFF;
                }
            }
        }
        if (items > 0) {
            this.report.ic2Items.merge(tileEntity.getStringOr("id", "?") + " contents (not carried over)", items, Integer::sum);
        }
        for (final BlockEntityType<?> type : BuiltInRegistries.BLOCK_ENTITY_TYPE) {
            if (type.isValid(block)) {
                final CompoundTag blockEntity = new CompoundTag();
                blockEntity.putString("id", BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type).toString());
                blockEntity.putInt("x", tileEntity.getIntOr("x", 0));
                blockEntity.putInt("y", tileEntity.getIntOr("y", 0));
                blockEntity.putInt("z", tileEntity.getIntOr("z", 0));
                return blockEntity;
            }
        }
        return null;
    }

    private @Nullable String cableBlock(final CompoundTag tileEntity) {
        final int type = tileEntity.getByteOr("cableType", (byte) 0);
        if (type < 0 || type >= CABLES.length) {
            return null;
        }
        final boolean insulated = tileEntity.getByteOr("insulation", (byte) 0) > 0;
        return firstBlock("techreborn:" + (insulated ? "insulated_" : "") + CABLES[type] + "_cable", "techreborn:" + CABLES[type] + "_cable");
    }

    private static @Nullable String firstBlock(final String... ids) {
        for (final String id : ids) {
            if (block(id) != null) {
                return id;
            }
        }
        return null;
    }

    /**
     * @return the block's 26.3 state, or null when 26.3 has none
     */
    @Nullable BlockState state(final String name, final int meta, final @Nullable CompoundTag tileEntity) {
        if (name.equals("ic2:te")) {
            return this.machine(tileEntity);
        }
        final String id = name.equals("ic2:resource") ? RESOURCE_BLOCKS[Math.min(Math.max(meta, 0), RESOURCE_BLOCKS.length - 1)] : BLOCKS.get(name);
        final @Nullable Block block = block(id);
        if (block == null) {
            return null;
        }
        BlockState state = block.defaultBlockState();
        if (state.hasProperty(BlockStateProperties.PERSISTENT)) {
            // Placed by players, or part of a tree: either way it stays
            state = state.setValue(BlockStateProperties.PERSISTENT, true);
        }
        return state;
    }

    /**
     * Renames IC2's 1.12 item stacks anywhere in a tag to Tech Reborn's or vanilla's, before the game's upgrade (which keeps other mods'
     * names as they are); one without a match keeps its IC2 name and is left out after the upgrade, as before.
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
        final String id = item.getStringOr("id", "");
        final int damage = item.getShortOr("Damage", (short) 0);
        final @Nullable String renamed = switch (id) {
            case "ic2:resource" -> damage >= 0 && damage < RESOURCE_BLOCKS.length ? RESOURCE_BLOCKS[damage] : null;
            case "ic2:rubber_wood", "ic2:leaves", "ic2:sapling" -> BLOCKS.get(id);
            case "ic2:ingot" -> at(INGOTS, damage);
            case "ic2:dust" -> dust(at(DUSTS, damage));
            case "ic2:plate" -> damage < PLATES.length ? first("techreborn:" + PLATES[damage] + "_plate") : null;
            case "ic2:crushed", "ic2:purified" -> {
                final @Nullable String ore = at(ORES, damage);
                yield ore == null ? null : first("techreborn:" + ore + "_dust", "minecraft:raw_" + ore, "techreborn:raw_" + ore);
            }
            case "ic2:crafting" -> CRAFTING.get(damage);
            case "ic2:misc_resource" -> MISC.get(damage);
            case "ic2:cable" -> this.cable(item);
            default -> SIMPLE_ITEMS.get(id);
        };
        if (renamed == null || item(renamed) == null) {
            return;
        }
        this.report.ic2Items.merge(id + "@" + damage + " -> " + renamed, item.getByteOr("Count", (byte) 1) & 0xFF, Integer::sum);
        item.putString("id", renamed);
        item.putShort("Damage", (short) 0);
        if (id.equals("ic2:cable")) {
            item.remove("tag");
        }
    }

    private @Nullable String cable(final CompoundTag item) {
        final CompoundTag tag = item.getCompoundOrEmpty("tag");
        final int type = tag.getByteOr("type", (byte) 0);
        if (type < 0 || type >= CABLES.length) {
            // Detector and splitter cables: Tech Reborn has none
            return null;
        }
        final boolean insulated = tag.getByteOr("insulation", (byte) 0) > 0 && !CABLES[type].equals("glassfiber") && !CABLES[type].equals("tin");
        return first("techreborn:" + (insulated ? "insulated_" : "") + CABLES[type] + "_cable", "techreborn:" + CABLES[type] + "_cable");
    }

    private static @Nullable String dust(final @Nullable String name) {
        if (name == null) {
            return null;
        }
        if (name.startsWith("small_")) {
            return first("techreborn:" + name.substring("small_".length()) + "_small_dust");
        }
        return first("techreborn:" + name + "_dust", "minecraft:raw_" + name, "techreborn:raw_" + name);
    }

    private static @Nullable String at(final String[] names, final int index) {
        return index >= 0 && index < names.length ? names[index] : null;
    }

    private static @Nullable String first(final String... ids) {
        for (final String id : ids) {
            if (item(id) != null) {
                return id;
            }
        }
        return null;
    }

    private static @Nullable Object item(final String id) {
        final Identifier key = Identifier.tryParse(id);
        return key != null && BuiltInRegistries.ITEM.containsKey(key) ? BuiltInRegistries.ITEM.getValue(key) : null;
    }

    private static @Nullable Block block(final @Nullable String id) {
        final Identifier key = id == null ? null : Identifier.tryParse(id);
        return key != null && BuiltInRegistries.BLOCK.containsKey(key) ? BuiltInRegistries.BLOCK.getValue(key) : null;
    }
}
