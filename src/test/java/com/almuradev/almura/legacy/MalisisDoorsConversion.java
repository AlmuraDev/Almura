/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.legacy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.Property;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * MalisisDoors (7.4 on 3.5) to its 26.3 port, when it is loaded.
 * <p>
 * Most blocks keep their 1.12 names; those 1.12 named in camel case (saved lower cased) have 26.3 ones, and the wood trapdoors became
 * vanilla's. Doors, trapdoors and fence gates kept their state in their metadata as vanilla's did: a door's bottom half its facing and
 * whether it is open, its top half its hinge and whether it is powered, so the halves are paired once both are read
 * ({@link #pairHalf}). Big doors, the hi-tech door, the garage door, the rusty hatch and ladder kept their facing as MalisisCore's
 * horizontal index. A forcefield block's axis (its wall's normal) is worked out from the forcefield blocks around it.
 * <p>
 * The 26.3 block entity reads the 1.12 tile entity's keys (movement, sound, opening time, redstone, double door, code, state,
 * centered); a big door's frame and a custom door's materials, saved as 1.12 block names and metadata, become 26.3 states, and a 3x3
 * door's wood stays a name. Blocks that hold a block entity without a 1.12 tile entity (the hi-tech door had none) get one with their
 * default settings. Big doors and the rusty hatch put their part blocks back themselves as they first tick (1.12 had none).
 */
final class MalisisDoorsConversion {

    private static final String NAMESPACE = "malisisdoors";
    private static final String DOOR_BLOCK_ENTITY = NAMESPACE + ":door";

    private enum Kind {
        /** Vanilla's door metadata. */
        DOOR,
        /** Vanilla's trapdoor metadata. */
        TRAPDOOR,
        /** Vanilla's fence gate metadata. */
        GATE,
        /** MalisisCore's horizontal direction, in the low two bits. */
        FACING,
        /** The rusty hatch: its facing, and whether it is under a ceiling. */
        HATCH,
        /** Its axis from the forcefield blocks around it. */
        FORCEFIELD,
        /** Nothing in its metadata. */
        PLAIN
    }

    private record Mapping(String id, Kind kind) {
    }

    // 1.12 names (lower cased, as 1.12 saved them) by their 26.3 block and how their metadata reads
    private static final Map<String, Mapping> BLOCKS = new HashMap<>();
    // 1.12 item names 26.3 names otherwise
    private static final Map<String, String> ITEMS = new HashMap<>();

    static {
        for (final String door : new String[] {"wood_sliding_door", "iron_sliding_door", "jail_door", "laboratory_door", "factory_door",
            "shoji_door", "saloon"}) {
            block(door, door, Kind.DOOR);
        }
        for (final String color : new String[] {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "silver", "cyan",
            "purple", "blue", "brown", "green", "red", "black"}) {
            block("curtain_" + color, "curtain_" + color, Kind.DOOR);
        }
        block("verticalhatch", "vertical_hatch", Kind.DOOR);
        block("customdoor", "custom_door", Kind.DOOR);
        block("sliding_trapdoor", "sliding_trapdoor", Kind.TRAPDOOR);
        for (final String wood : new String[] {"acacia", "birch", "dark_oak", "jungle", "spruce"}) {
            BLOCKS.put(NAMESPACE + ":trapdoor_" + wood, new Mapping("minecraft:" + wood + "_trapdoor", Kind.TRAPDOOR));
            ITEMS.put(NAMESPACE + ":trapdoor_" + wood, "minecraft:" + wood + "_trapdoor");
        }
        block("camofencegate", "camo_fence_gate", Kind.GATE);
        for (final String door : new String[] {"carriage_door", "medieval_door", "big_door_oak_3x3", "big_door_spruce_3x3", "big_door_birch_3x3",
            "big_door_jungle_3x3", "big_door_acacia_3x3", "big_door_dark_oak_3x3", "big_door_iron_3x3", "big_door_rusty_3x3",
            "big_door_vanilla_3x3", "garage_door", "rustyladder"}) {
            block(door, door.equals("rustyladder") ? "rusty_ladder" : door, Kind.FACING);
        }
        block("hitechdoor", "hitech_door", Kind.FACING);
        block("rustyhatch", "rusty_hatch", Kind.HATCH);
        block("forcefielddoor", "forcefield", Kind.FORCEFIELD);
        block("door_factory", "door_factory", Kind.PLAIN);
        item("rustyhandle", "rusty_handle");
        item("forcefielditem", "forcefield_item");
        item("customdooritem", "custom_door");
    }

    private static void block(final String legacy, final String id, final Kind kind) {
        BLOCKS.put(NAMESPACE + ":" + legacy, new Mapping(NAMESPACE + ":" + id, kind));
        if (!legacy.equals(id)) {
            item(legacy, id);
        }
    }

    private static void item(final String legacy, final String id) {
        ITEMS.put(NAMESPACE + ":" + legacy, NAMESPACE + ":" + id);
    }

    // 1.12 saved its tile entities without a mod id, under minecraft:, lower cased
    private static final Set<String> TILE_ENTITIES = Set.of("doortileentity", "trapdoortileentity", "fencegatetileentity",
        "saloondoortileentity", "verticalhatchtileentity", "garagedoortileentity", "rustyhatchtileentity", "door3x3", "bigdoortileentity",
        "customdoortileentity", "forcefieldtileentity", "doorfactorytileentity");

    private final boolean active = BuiltInRegistries.BLOCK.containsKey(Identifier.fromNamespaceAndPath(NAMESPACE, "door_part"));
    private final LegacyWorldConverter.Report report;

    MalisisDoorsConversion(final LegacyWorldConverter.Report report) {
        this.report = report;
    }

    boolean handles(final String name) {
        return this.active && name.startsWith(NAMESPACE + ":");
    }

    boolean handlesTileEntity(final String id) {
        final String name = id.toLowerCase(Locale.ROOT);
        return this.active && TILE_ENTITIES.contains(name.startsWith("minecraft:") ? name.substring(10) : name);
    }

    // ---- Blocks

    /**
     * @return the 26.3 state, or null for a block the port doesn't have
     */
    @Nullable BlockState state(final String name, final int meta) {
        final Mapping mapping = BLOCKS.get(name);
        final Identifier id = mapping == null ? null : Identifier.tryParse(mapping.id);
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) {
            return null;
        }
        final BlockState state = BuiltInRegistries.BLOCK.getValue(id).defaultBlockState();
        return switch (mapping.kind) {
            case DOOR -> door(state, meta);
            case TRAPDOOR -> trapdoor(state, meta);
            case GATE -> gate(state, meta);
            case FACING -> facing(state, meta);
            case HATCH -> set(facing(state, meta), "top", (meta & 4) != 0 ? "true" : "false");
            case FORCEFIELD, PLAIN -> state;
        };
    }

    /**
     * Vanilla's 1.12 door metadata: the bottom half its facing (turned a quarter) and whether it is open, the top half its hinge and
     * whether it is powered. The other half's are filled in by {@link #pairHalf}.
     */
    private static BlockState door(final BlockState state, final int meta) {
        if (!state.hasProperty(DoorBlock.HALF)) {
            return state;
        }
        if ((meta & 8) != 0) {
            return state.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER)
                .setValue(DoorBlock.HINGE, (meta & 1) != 0 ? DoorHingeSide.RIGHT : DoorHingeSide.LEFT)
                .setValue(DoorBlock.POWERED, (meta & 2) != 0);
        }
        return state.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)
            .setValue(DoorBlock.FACING, Direction.from2DDataValue(meta & 3).getCounterClockWise())
            .setValue(DoorBlock.OPEN, (meta & 4) != 0);
    }

    /**
     * Whether a converted state is half of a door, whose other half fills in the rest of its state.
     */
    static boolean isDoorHalf(final BlockState state) {
        return state.getBlock() instanceof DoorBlock && BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals(NAMESPACE);
    }

    /**
     * A door half with what its other half kept: the bottom half's facing and open on the top half, the top half's hinge and power on the
     * bottom one.
     *
     * @param other the other half (above the bottom one, below the top one), or null when it isn't this door's
     */
    static BlockState pairHalf(final BlockState half, final @Nullable BlockState other) {
        if (other == null || other.getBlock() != half.getBlock() || other.getValue(DoorBlock.HALF) == half.getValue(DoorBlock.HALF)) {
            return half;
        }
        if (half.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
            return half.setValue(DoorBlock.HINGE, other.getValue(DoorBlock.HINGE)).setValue(DoorBlock.POWERED, other.getValue(DoorBlock.POWERED));
        }
        return half.setValue(DoorBlock.FACING, other.getValue(DoorBlock.FACING)).setValue(DoorBlock.OPEN, other.getValue(DoorBlock.OPEN));
    }

    /**
     * Vanilla's 1.12 trapdoor metadata: north, south, west or east, open, and the top half.
     */
    private static BlockState trapdoor(final BlockState state, final int meta) {
        if (!state.hasProperty(TrapDoorBlock.FACING)) {
            return state;
        }
        final Direction facing = new Direction[] {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST}[meta & 3];
        return state.setValue(TrapDoorBlock.FACING, facing).setValue(TrapDoorBlock.OPEN, (meta & 4) != 0)
            .setValue(TrapDoorBlock.HALF, (meta & 8) != 0 ? Half.TOP : Half.BOTTOM);
    }

    /**
     * Vanilla's 1.12 fence gate metadata: its facing, open and powered (whether it is in a wall, the game works out as it loads).
     */
    private static BlockState gate(final BlockState state, final int meta) {
        if (!state.hasProperty(FenceGateBlock.FACING)) {
            return state;
        }
        return state.setValue(FenceGateBlock.FACING, Direction.from2DDataValue(meta & 3)).setValue(FenceGateBlock.OPEN, (meta & 4) != 0)
            .setValue(FenceGateBlock.POWERED, (meta & 8) != 0);
    }

    private static BlockState facing(final BlockState state, final int meta) {
        return state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
            ? state.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.from2DDataValue(meta & 3)) : state;
    }

    private static BlockState set(final BlockState state, final String name, final String value) {
        final Property<?> property = state.getBlock().getStateDefinition().getProperty(name);
        return property == null ? state : setValue(state, property, value);
    }

    private static <T extends Comparable<T>> BlockState setValue(final BlockState state, final Property<T> property, final String value) {
        return property.getValue(value).map(parsed -> state.setValue(property, parsed)).orElse(state);
    }

    /**
     * Whether a converted state is a forcefield, whose axis comes from the ones around it.
     */
    static boolean isForcefield(final BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals(NAMESPACE + ":forcefield");
    }

    /**
     * A forcefield block across its wall: its axis is the one along which no forcefield is next to it (the wall's normal); a block
     * alone, or in a line, keeps the vertical axis.
     *
     * @param hasForcefield whether there is a forcefield block at the given offset
     */
    static BlockState forcefieldAxis(final BlockState state, final java.util.function.BiPredicate<Direction.Axis, Integer> hasForcefield) {
        final Property<?> axis = state.getBlock().getStateDefinition().getProperty("axis");
        if (axis == null) {
            return state;
        }
        Direction.Axis normal = null;
        int alongOthers = 0;
        for (final Direction.Axis candidate : Direction.Axis.values()) {
            if (hasForcefield.test(candidate, 1) || hasForcefield.test(candidate, -1)) {
                alongOthers++;
            } else if (normal == null) {
                normal = candidate;
            }
        }
        return alongOthers == 2 && normal != null ? setValue(state, axis, normal.getSerializedName()) : state;
    }

    // ---- Block entities

    /**
     * The 26.3 block entity of a 1.12 tile entity: the door's settings and state under the same keys; a big door's frame and a custom
     * door's materials as 26.3 states, a 3x3 door's wood as its name. Null for one 26.3 doesn't keep (the forcefield's wall, now in its
     * blocks; the door factory's, which starts afresh).
     *
     * @param block the 26.3 block it is on; null on a vanilla door, trapdoor or gate (1.12 replaced them with its own), which the game's
     *     upgrade converts
     * @param legacyBlock a 1.12 block name and metadata as its 26.3 state
     */
    @Nullable CompoundTag blockEntity(final CompoundTag tileEntity, final @Nullable BlockState block,
                                      final BiFunction<String, Integer, BlockState> legacyBlock) {
        final String id = tileEntity.getStringOr("id", "").toLowerCase(Locale.ROOT);
        if (id.endsWith("forcefieldtileentity") || id.endsWith("doorfactorytileentity")) {
            return null;
        }
        if (block != null && !this.holdsDoor(block)) {
            return null;
        }
        final CompoundTag door = new CompoundTag();
        door.putString("id", DOOR_BLOCK_ENTITY);
        door.putInt("x", tileEntity.getIntOr("x", 0));
        door.putInt("y", tileEntity.getIntOr("y", 0));
        door.putInt("z", tileEntity.getIntOr("z", 0));
        for (final String key : new String[] {"movement", "sound"}) {
            tileEntity.getString(key).filter(value -> !value.isEmpty()).ifPresent(value -> door.putString(key, value));
        }
        for (final String key : new String[] {"openingTime", "autoCloseTime", "redstoneBehavior", "state"}) {
            tileEntity.getInt(key).ifPresent(value -> door.putInt(key, value));
        }
        for (final String key : new String[] {"doubleDoor", "proximityDetection", "centered", "redstone"}) {
            tileEntity.getBoolean(key).ifPresent(value -> door.putBoolean(key, value));
        }
        tileEntity.getString("code").filter(code -> !code.isEmpty()).ifPresent(code -> door.putString("code", code));
        tileEntity.getString("wood").filter(wood -> !wood.isEmpty()).ifPresent(wood -> door.putString("wood", wood));
        if (id.endsWith("bigdoortileentity")) {
            final BlockState frame = legacyState(tileEntity, "block", "metadata", legacyBlock);
            if (frame != null) {
                door.put("frame", encode(frame));
            }
        }
        if (id.endsWith("customdoortileentity")) {
            final CompoundTag materials = materials(tileEntity, legacyBlock);
            if (materials != null) {
                door.put("materials", materials);
            }
        }
        return door;
    }

    /**
     * Whether a converted state is one of MalisisDoors' blocks.
     */
    boolean handlesState(final BlockState state) {
        return this.active && BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals(NAMESPACE);
    }

    /**
     * Whether a 26.3 block holds the door block entity (a door's bottom half, not its top or a big door's parts).
     */
    boolean holdsDoor(final BlockState block) {
        if (!this.active || !(block.getBlock() instanceof final EntityBlock entityBlock)) {
            return false;
        }
        final BlockEntity blockEntity = entityBlock.newBlockEntity(BlockPos.ZERO, block);
        return blockEntity != null && DOOR_BLOCK_ENTITY.equals(String.valueOf(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(blockEntity.getType())));
    }

    /**
     * The door block entity, with the block's default settings, for a block that holds one but had no 1.12 tile entity.
     */
    static CompoundTag defaultBlockEntity(final BlockPos pos) {
        final CompoundTag door = new CompoundTag();
        door.putString("id", DOOR_BLOCK_ENTITY);
        door.putInt("x", pos.getX());
        door.putInt("y", pos.getY());
        door.putInt("z", pos.getZ());
        return door;
    }

    /**
     * A custom door's 1.12 materials (each a block name and metadata) as the 26.3 component and block entity keep them.
     */
    private static @Nullable CompoundTag materials(final CompoundTag tag, final BiFunction<String, Integer, BlockState> legacyBlock) {
        final BlockState frame = legacyState(tag, "frame", "frameMetadata", legacyBlock);
        final BlockState top = legacyState(tag, "topMaterial", "topMaterialMetadata", legacyBlock);
        final BlockState bottom = legacyState(tag, "bottomMaterial", "bottomMaterialMetadata", legacyBlock);
        if (frame == null || top == null || bottom == null) {
            return null;
        }
        final CompoundTag materials = new CompoundTag();
        materials.put("frame", encode(frame));
        materials.put("top", encode(top));
        materials.put("bottom", encode(bottom));
        return materials;
    }

    private static @Nullable BlockState legacyState(final CompoundTag tag, final String nameKey, final String metaKey,
                                                    final BiFunction<String, Integer, BlockState> legacyBlock) {
        final String name = tag.getStringOr(nameKey, "");
        if (name.isEmpty()) {
            return null;
        }
        final BlockState state = legacyBlock.apply(name, tag.getIntOr(metaKey, 0));
        return state == null || state.isAir() ? null : state;
    }

    private static Tag encode(final BlockState state) {
        return BlockState.CODEC.encodeStart(NbtOps.INSTANCE, state).getOrThrow();
    }

    // ---- Items

    /**
     * Gives every MalisisDoors item anywhere in the (upgraded) tag its 26.3 name, and a custom door its materials as the 26.3 component
     * (1.12 kept them in the item's tag, which the game's upgrade made custom data).
     *
     * @param legacyBlock a 1.12 block name and metadata as its 26.3 state
     */
    void convertAll(final Tag tag, final BiFunction<String, Integer, BlockState> legacyBlock) {
        if (!this.active) {
            return;
        }
        if (tag instanceof final CompoundTag compound) {
            final String id = compound.getStringOr("id", "");
            final String renamed = ITEMS.get(id);
            if (renamed != null) {
                compound.putString("id", renamed);
                this.report.converted.merge(id + " (item)", 1, Integer::sum);
            }
            if ((NAMESPACE + ":custom_door").equals(compound.getStringOr("id", ""))) {
                final CompoundTag components = compound.getCompoundOrEmpty("components");
                final CompoundTag custom = components.getCompoundOrEmpty("minecraft:custom_data");
                final CompoundTag materials = materials(custom, legacyBlock);
                if (materials != null) {
                    components.put(NAMESPACE + ":custom_door", materials);
                    components.remove("minecraft:custom_data");
                    compound.put("components", components);
                }
            }
            for (final String key : Set.copyOf(compound.keySet())) {
                this.convertAll(compound.get(key), legacyBlock);
            }
        } else if (tag instanceof final ListTag list) {
            list.forEach(child -> this.convertAll(child, legacyBlock));
        }
    }
}
