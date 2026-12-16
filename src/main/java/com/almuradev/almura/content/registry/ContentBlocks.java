/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.content.registry;

import com.almuradev.almura.Almura;
import com.almuradev.almura.content.def.ContentDefs.BlockDef;
import com.almuradev.almura.content.def.ContentDefs.Box;
import com.almuradev.almura.content.def.ContentDefs.ContainerDef;
import com.almuradev.almura.content.def.ContentDefs.CropDef;
import com.almuradev.almura.content.def.ContentDefs.CropStageDef;
import com.almuradev.almura.content.def.ContentDefs.LeafDef;
import com.almuradev.almura.content.def.ContentDefs.SaplingDef;
import com.almuradev.almura.content.def.ContentDefs.StateDef;
import com.almuradev.almura.content.def.ContentDefs;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Blocks made from content: {@code normal} ones, {@code horizontal} ones (facing the way they were placed from, with their shape turned
 * to match), logs, stairs, slabs and flowers, with 1.12's settings: its materials as the properties they implied, hardness and
 * resistance, light, opacity and shape.
 */
public final class ContentBlocks {

    // 1.12 kept resistance x3 and divided by 5 for explosions; 26.3 takes the explosion resistance
    private static final float RESISTANCE_SCALE = 3f / 5f;

    private ContentBlocks() {
    }

    /**
     * @param stairBase for a stair, the state of the block it is made of
     */
    public static Block create(final BlockDef def, final BlockState stairBase) {
        final BlockBehaviour.Properties properties = properties(def);
        final StateDef state = def.state();
        final VoxelShape shape = shape(state.shape());
        final VoxelShape collision = state.noCollision() ? Shapes.empty() : state.collision() != null ? shape(state.collision()) : shape;
        return switch (def.kind()) {
            case "horizontal" -> state.flicker() ? new FlickeringHorizontal(properties, shape, collision, state.rotatePlacement(), state.drip())
                : new Horizontal(properties, shape, collision, state.rotatePlacement(), state.drip());
            case "log" -> new RotatedPillarBlock(properties);
            case "stair" -> new StairBlock(stairBase, properties);
            case "slab" -> new SlabBlock(properties);
            case "flower" -> new Plant(properties.noCollision().pushReaction(PushReaction.POPPED), shape);
            default -> new Normal(properties, shape, collision);
        };
    }

    /**
     * A crop: nothing collides with it, it ticks to grow, it breaks when pushed, and gives the light its stage gives (the mooncheese
     * glows when ripe).
     */
    public static ContentCrop createCrop(final BlockDef def, final CropDef crop) {
        final IntegerProperty age = ContentCrop.ageProperty(crop.maxAge());
        final int[] light = new int[crop.stages().size()];
        boolean glows = false;
        for (final CropStageDef stage : crop.stages()) {
            light[stage.age()] = Math.round(Math.min(1f, Math.max(0f, stage.state().lightEmission())) * 15f);
            glows |= light[stage.age()] > 0;
        }
        final BlockBehaviour.Properties properties = properties(def).noCollision().randomTicks().pushReaction(PushReaction.POPPED);
        if (glows) {
            properties.lightLevel(state -> light[Math.min(state.getValue(age), light.length - 1)]);
        }
        return ContentCrop.create(crop, properties);
    }

    /**
     * Leaves: vanilla's leaves' properties (they tick, don't suffocate, break when pushed), 1.12's leaf hardness of 0.2 unless the content
     * gives one.
     */
    public static ContentLeaves createLeaves(final BlockDef def, final LeafDef leaf) {
        final BlockBehaviour.Properties properties = properties(def).randomTicks().noOcclusion().isSuffocating((state, level, pos) -> false)
            .isRedstoneConductor((state, level, pos) -> false).pushReaction(PushReaction.POPPED);
        if (Float.isNaN(def.state().hardness())) {
            properties.strength(0.2f, Float.isNaN(def.state().resistance()) ? 0.2f : def.state().resistance() * RESISTANCE_SCALE);
        }
        return new ContentLeaves(leaf, properties, def.state().flammability(), def.state().fireSpreadSpeed());
    }

    /**
     * A container: faces whoever placed it, holds its slots (see {@link ContentContainers}).
     */
    public static ContentContainers.ContainerBlock createContainer(final BlockDef def, final ContainerDef container) {
        return new ContentContainers.ContainerBlock(properties(def), shape(def.state().shape()), container.slots(), container.limit());
    }

    /**
     * A sapling: nothing collides with it and it ticks to grow.
     */
    public static ContentSapling createSapling(final BlockDef def, final SaplingDef sapling) {
        return new ContentSapling(sapling, properties(def).noCollision().randomTicks().pushReaction(PushReaction.POPPED));
    }

    // The content's own materials and sound groups, by id, read before the blocks are made
    private static final Map<String, ContentDefs.MaterialDef> MATERIALS = new HashMap<>();
    private static final Map<String, ResourceKey<BlockSoundSet>> SOUND_GROUPS = new HashMap<>();
    // The block sound sets (26.4 reads them from data packs) the content's sound groups become: their data pack path, and the file
    private static final Map<String, JsonObject> SOUND_SET_FILES = new LinkedHashMap<>();
    // 1.12's sound names that 26.3 renamed
    private static final Map<String, String> RENAMED_SOUNDS = Map.of("block.cloth.", "block.wool.",
        "block.slime.", "block.slime_block.", "block.note.", "block.note_block.");
    private static final List<String> SOUNDS = List.of("break", "step", "place", "hit", "fall");

    /**
     * The content's own materials ({@code material/*.json}) and block sound groups ({@code block_sound_group/*.json}), as 1.12 read
     * them, for the blocks that name them. Each sound group becomes a block sound set of the same id in Almura's content data pack.
     */
    public static void define(final List<ContentDefs.MaterialDef> materials, final List<ContentDefs.SoundGroupDef> soundGroups) {
        MATERIALS.clear();
        materials.forEach(material -> MATERIALS.put(material.id(), material));
        SOUND_GROUPS.clear();
        SOUND_SET_FILES.clear();
        for (final ContentDefs.SoundGroupDef group : soundGroups) {
            final Identifier id = Identifier.parse(group.id());
            SOUND_GROUPS.put(group.id(), ResourceKey.create(Registries.BLOCK_SOUND_SET, id));
            final JsonObject set = new JsonObject();
            set.addProperty("volume", Math.clamp(group.volume(), 1.0E-5f, 10f));
            set.addProperty("pitch", Math.clamp(group.pitch(), 1.0E-5f, 2f));
            for (final String which : SOUNDS) {
                set.addProperty(which + "_sound", soundEvent(group, which));
            }
            SOUND_SET_FILES.put("data/" + id.getNamespace() + "/block_sound_set/" + id.getPath() + ".json", set);
        }
    }

    /**
     * The block sound sets of the content's sound groups, as data pack files by path.
     */
    public static Map<String, JsonObject> soundSetFiles() {
        return Collections.unmodifiableMap(SOUND_SET_FILES);
    }

    /**
     * One of a sound group's sounds by its 1.12 name (in 26.3's namespace, renamed where 26.3 renamed it), or stone's if there's none.
     */
    private static String soundEvent(final ContentDefs.SoundGroupDef group, final String which) {
        final String stone = "minecraft:block.stone." + which;
        final String name = group.sounds().get(which);
        if (name == null) {
            return stone;
        }
        String renamed = name.contains(":") ? name : "minecraft:" + name;
        for (final Map.Entry<String, String> rename : RENAMED_SOUNDS.entrySet()) {
            renamed = renamed.replace(":" + rename.getKey(), ":" + rename.getValue());
        }
        final Identifier id = Identifier.tryParse(renamed);
        if (id == null || !BuiltInRegistries.SOUND_EVENT.containsKey(id)) {
            Almura.LOGGER.warn("Content sound group {}: no sound {} ({}); stone's instead", group.id(), name, which);
            return stone;
        }
        return id.toString();
    }

    /**
     * One of the content's own block sound groups, by id, for blocks that name it as their {@code sound}.
     */
    public static @Nullable ResourceKey<BlockSoundSet> soundGroup(final String id) {
        return SOUND_GROUPS.get(id);
    }

    static BlockBehaviour.Properties properties(final BlockDef def) {
        final StateDef state = def.state();
        final String material = path(def.material());
        // One of the content's own materials, if it names one
        final ContentDefs.MaterialDef own = MATERIALS.get(def.material());
        final ResourceKey<BlockSoundSet> ownSound = def.sound() == null ? null : SOUND_GROUPS.get(def.sound());
        final BlockBehaviour.Properties properties = BlockBehaviour.Properties.of()
            .setId(ResourceKey.create(Registries.BLOCK, Identifier.parse(def.id())))
            .mapColor(mapColor(def.mapColor() != null ? def.mapColor() : own != null ? own.mapColor() : null, material))
            .sound(ownSound != null ? ownSound : sound(def.sound()));
        // 1.12's defaults: broken at once and no resistance, unless the content says
        final float hardness = Float.isNaN(state.hardness()) ? 0f : state.hardness();
        final float resistance = Float.isNaN(state.resistance()) ? 0f : state.resistance() * RESISTANCE_SCALE;
        properties.strength(hardness, resistance);
        if (state.lightEmission() > 0f) {
            final int light = Math.round(Math.min(1f, state.lightEmission()) * 15f);
            properties.lightLevel(blockState -> light);
        }
        // As on 1.12: a normal or horizontal block hides the faces beside it only when the content says it's opaque (most are OBJ
        // furniture that doesn't fill its space, like chairs); otherwise only when it doesn't say it isn't
        final boolean modelled = def.kind().equals("normal") || def.kind().equals("horizontal");
        final boolean opaque = modelled ? Boolean.TRUE.equals(state.opaque()) : !Boolean.FALSE.equals(state.opaque());
        final boolean solid = own == null || own.solid();
        if (!opaque || !solid || def.kind().equals("flower") || def.kind().equals("crop")
            || def.kind().equals("leaf") || def.kind().equals("sapling") || def.kind().equals("container")) {
            properties.noOcclusion();
        }
        // Rock and metal needed the right tool to drop anything, as on 1.12
        if (material.equals("rock") || material.equals("iron") || material.equals("anvil")) {
            properties.requiresCorrectToolForDrops();
        }
        if (material.equals("wood") || material.equals("cloth") || material.equals("plants") || material.equals("leaves")) {
            properties.ignitedByLava();
        }
        if (own != null) {
            // A material that isn't solid lets liquids in, which wash the block away, as on 1.12
            if (!solid) {
                properties.forceSolidOff();
            }
            final PushReaction push = own.push() == null ? null : switch (own.push().toUpperCase(Locale.ROOT)) {
                case "DESTROY" -> PushReaction.POPPED;
                case "BLOCK" -> PushReaction.IMMOVEABLE;
                case "IGNORE" -> PushReaction.IGNORE_ENTITY;
                case "PUSH_ONLY" -> PushReaction.PUSH;
                default -> PushReaction.PUSH_PULL;
            };
            if (push != null) {
                properties.pushReaction(push);
            }
        }
        return properties;
    }

    private static MapColor mapColor(final @Nullable String color, final String material) {
        final String name = color == null ? material : path(color);
        return switch (name.toLowerCase()) {
            case "dirt", "ground", "ag" -> MapColor.DIRT;
            case "wood" -> MapColor.WOOD;
            case "iron", "metal" -> MapColor.METAL;
            case "sand" -> MapColor.SAND;
            case "grass", "plants", "foliage" -> MapColor.PLANT;
            case "snow" -> MapColor.SNOW;
            case "clay" -> MapColor.CLAY;
            case "water" -> MapColor.WATER;
            case "quartz" -> MapColor.QUARTZ;
            case "gold" -> MapColor.GOLD;
            case "diamond" -> MapColor.DIAMOND;
            case "cloth", "wool" -> MapColor.WOOL;
            default -> MapColor.STONE;
        };
    }

    private static ResourceKey<BlockSoundSet> sound(final @Nullable String sound) {
        return switch (sound == null ? "stone" : path(sound).toLowerCase()) {
            case "wood" -> BlockSoundSets.WOOD;
            case "metal" -> BlockSoundSets.METAL;
            case "glass" -> BlockSoundSets.GLASS;
            case "cloth" -> BlockSoundSets.WOOL;
            case "sand" -> BlockSoundSets.SAND;
            case "snow" -> BlockSoundSets.SNOW;
            case "ground" -> BlockSoundSets.GRAVEL;
            case "plant" -> BlockSoundSets.GRASS;
            case "ladder" -> BlockSoundSets.LADDER;
            case "anvil" -> BlockSoundSets.ANVIL;
            case "slime" -> BlockSoundSets.SLIME_BLOCK;
            default -> BlockSoundSets.STONE;
        };
    }

    static VoxelShape shape(final @Nullable Box box) {
        if (box == null || box.isFullBlock()) {
            return Shapes.block();
        }
        return Block.box(box.minX() * 16, box.minY() * 16, box.minZ() * 16, box.maxX() * 16, box.maxY() * 16, box.maxZ() * 16);
    }

    private static String path(final String id) {
        return id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
    }

    /**
     * A flower: it stands on earth (what vanilla's plants stand on) and drops when that goes, and nothing collides with it, as 1.12's
     * flowers did.
     */
    static final class Plant extends Block {

        private final VoxelShape shape;

        Plant(final BlockBehaviour.Properties properties, final VoxelShape shape) {
            super(properties);
            this.shape = shape;
        }

        @Override
        protected VoxelShape getShape(final BlockState state, final BlockGetter level, final BlockPos pos, final CollisionContext context) {
            return this.shape;
        }

        @Override
        protected boolean canSurvive(final BlockState state, final LevelReader level, final BlockPos pos) {
            return level.getBlockState(pos.below()).is(BlockTags.SUPPORTS_VEGETATION);
        }

        @Override
        protected BlockState updateShape(final BlockState state, final LevelReader level, final ScheduledTickAccess ticks, final BlockPos pos,
            final Direction directionToNeighbour, final BlockPos neighbourPos, final BlockState neighbourState, final RandomSource random) {
            return directionToNeighbour == Direction.DOWN && !this.canSurvive(state, level, pos) ? Blocks.AIR.defaultBlockState() : state;
        }
    }

    /**
     * A block that sits as it is.
     */
    static final class Normal extends Block {

        private final VoxelShape shape, collision;

        Normal(final BlockBehaviour.Properties properties, final VoxelShape shape, final VoxelShape collision) {
            super(properties);
            this.shape = shape;
            this.collision = collision;
        }

        @Override
        protected VoxelShape getShape(final BlockState state, final BlockGetter level, final BlockPos pos, final CollisionContext context) {
            return this.shape;
        }

        @Override
        protected VoxelShape getCollisionShape(final BlockState state, final BlockGetter level, final BlockPos pos, final CollisionContext context) {
            return this.collision;
        }
    }

    /**
     * A block that faces toward whoever placed it, as 1.12's horizontal blocks did; its shape, given facing north, turned with it.
     * <p>
     * As 3.5's pipes: one with {@code rotate_placement} placed against the side of a block (such as the end of another pipe) turns to
     * connect to it instead (on a floor or ceiling it faces the player as usual), and one with {@code drip} drips water from its underside.
     */
    static class Horizontal extends HorizontalDirectionalBlock {

        private final Map<Direction, VoxelShape> shapes, collisions;
        private final @Nullable String rotatePlacement;
        private final boolean drip;

        Horizontal(final BlockBehaviour.Properties properties, final VoxelShape north, final VoxelShape collisionNorth,
            final @Nullable String rotatePlacement, final boolean drip) {
            super(properties);
            this.shapes = Shapes.rotateHorizontal(north);
            this.collisions = Shapes.rotateHorizontal(collisionNorth);
            this.rotatePlacement = rotatePlacement;
            this.drip = drip;
            this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
        }

        @Override
        protected void createBlockStateDefinition(final StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        @Override
        public BlockState getStateForPlacement(final BlockPlaceContext context) {
            Direction placed = context.getHorizontalDirection().getOpposite();
            final Direction clicked = context.getClickedFace();
            if (clicked.getAxis().isHorizontal() && this.rotatePlacement != null) {
                placed = switch (this.rotatePlacement) {
                    // A straight pipe, whose model runs across its facing, continues out from the block
                    case "across" -> clicked.getClockWise();
                    // A T pipe points its branch into the block
                    case "toward" -> clicked.getOpposite();
                    // A corner puts one arm into the block
                    case "corner" -> cornerFacing(clicked, context);
                    default -> placed;
                };
            }
            return this.defaultBlockState().setValue(FACING, placed);
        }

        /**
         * The facing of a corner (arms west and south when facing north) placed against a block's side: one arm into that block, the
         * other toward the side the player stands on, or looks toward when standing in line with it.
         */
        private static Direction cornerFacing(final Direction clicked, final BlockPlaceContext context) {
            // Right of the arm into the clicked block
            final Direction right = clicked.getOpposite().getClockWise();
            final Player player = context.getPlayer();
            if (player == null) {
                return clicked;
            }
            final BlockPos pos = context.getClickedPos();
            double side = (player.getX() - (pos.getX() + 0.5)) * right.getStepX() + (player.getZ() - (pos.getZ() + 0.5)) * right.getStepZ();
            if (Math.abs(side) < 0.5) {
                final Vec3 look = player.getLookAngle();
                side = look.x * right.getStepX() + look.z * right.getStepZ();
            }
            // Facing the clicked face, the arms point into the clicked block and to its right; facing right, into it and to its left
            return side >= 0 ? clicked : right;
        }

        /**
         * Water drips from the underside of the block's shape, near its middle where the pipe runs, at the odds of water dripping through
         * the block below it.
         */
        @Override
        public void animateTick(final BlockState state, final Level level, final BlockPos pos,
            final RandomSource random) {
            if (!this.drip || random.nextInt(10) != 0) {
                return;
            }
            final VoxelShape shape = this.shapes.get(state.getValue(FACING));
            final double bottom = shape.isEmpty() ? 0 : shape.min(Direction.Axis.Y);
            final double x = pos.getX() + 0.35 + random.nextDouble() * 0.3;
            final double y = pos.getY() + bottom - 0.05;
            final double z = pos.getZ() + 0.35 + random.nextDouble() * 0.3;
            level.addParticle(ParticleTypes.DRIPPING_WATER, x, y, z, 0, 0, 0);
        }

        @Override
        protected VoxelShape getShape(final BlockState state, final BlockGetter level, final BlockPos pos, final CollisionContext context) {
            return this.shapes.get(state.getValue(FACING));
        }

        @Override
        protected VoxelShape getCollisionShape(final BlockState state, final BlockGetter level, final BlockPos pos, final CollisionContext context) {
            return this.collisions.get(state.getValue(FACING));
        }
    }

    /**
     * A light with power trouble ({@code flicker}), as 3.5's: its block entity tells the client where it is, and in a client's world the
     * light it casts is the flicker's ({@link FlickerLights}); everywhere else, the server included, it is steady.
     */
    static final class FlickeringHorizontal extends Horizontal implements EntityBlock {

        FlickeringHorizontal(final BlockBehaviour.Properties properties, final VoxelShape north, final VoxelShape collisionNorth,
            final @Nullable String rotatePlacement, final boolean drip) {
            super(properties, north, collisionNorth, rotatePlacement, drip);
        }

        @Override
        public net.minecraft.world.level.block.entity.@Nullable BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
            return FlickerLights.blockEntityType == null ? null : new FlickerLights.FlickerLightBlockEntity(pos, state);
        }

        @Override
        public int getLightEmission(final BlockState state, final BlockGetter level, final BlockPos pos) {
            return FlickerLights.lightValue(level, pos, super.getLightEmission(state, level, pos));
        }
    }
}
