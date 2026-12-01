/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.content.registry;

import com.almuradev.almura.Almura;
import com.almuradev.almura.content.convert.ContentPackBuilder;
import com.almuradev.almura.content.convert.Legacy;
import com.almuradev.almura.content.def.ContentDefs.BlockDef;
import com.almuradev.almura.content.def.ContentDefs.ContainerDef;
import com.almuradev.almura.content.def.ContentDefs.CropDef;
import com.almuradev.almura.content.def.ContentDefs.EffectDef;
import com.almuradev.almura.content.def.ContentDefs.FoodDef;
import com.almuradev.almura.content.def.ContentDefs.ItemDef;
import com.almuradev.almura.content.def.ContentDefs.ItemGroupDef;
import com.almuradev.almura.content.def.ContentDefs.LeafDef;
import com.almuradev.almura.content.def.ContentDefs.SaplingDef;
import com.almuradev.almura.content.def.ContentDefs.SeedDef;
import com.almuradev.almura.content.def.ContentDefs.TreeDef;
import com.almuradev.almura.feature.almanac.FarmersAlmanac;
import com.almuradev.almura.feature.armor.LightedHelmet;
import com.almuradev.almura.feature.bank.CoinExchange;
import com.almuradev.almura.feature.cache.Caches;
import com.almuradev.almura.feature.cruet.Cruets;
import com.almuradev.almura.feature.handbook.SkillsHandbook;
import com.almuradev.almura.feature.harvestsack.HarvestingSack;
import com.almuradev.almura.feature.machine.Machines;
import com.almuradev.almura.feature.membership.MembershipExchange;
import com.almuradev.almura.feature.storage.StorageCrates;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.item.component.Consumables;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Registers the content's creative tabs, items, blocks and block items, and Almura's {@code heal} consume effect, during NeoForge's
 * {@link RegisterEvent}, before the registries freeze.
 */
public final class ContentRegistration {

    private final List<ItemGroupDef> groups;
    private final List<ItemDef> items;
    private final List<BlockDef> blocks;
    private final Map<String, CropDef> crops = new HashMap<>();
    private final Map<String, SeedDef> seeds = new HashMap<>();
    private final Map<String, LeafDef> leaves = new HashMap<>();
    private final Map<String, SaplingDef> saplings = new HashMap<>();
    private final Map<String, ContainerDef> containers = new HashMap<>();
    // Each tab's items in the content's order, to fill it with
    private final Map<String, List<Item>> tabItems = new LinkedHashMap<>();
    private final Map<String, Block> registeredBlocks = new HashMap<>();

    public ContentRegistration(final List<ItemGroupDef> groups, final List<ItemDef> items, final List<BlockDef> blocks) {
        this(groups, items, blocks, List.of(), List.of());
    }

    public ContentRegistration(final List<ItemGroupDef> groups, final List<ItemDef> items, final List<BlockDef> blocks, final List<CropDef> crops,
        final List<SeedDef> seeds) {
        this.groups = groups;
        this.items = items;
        this.blocks = blocks;
        crops.forEach(crop -> this.crops.put(crop.id(), crop));
        seeds.forEach(seed -> this.seeds.put(seed.id(), seed));
    }

    /**
     * The leaves, saplings and the trees the saplings grow.
     */
    /**
     * The containers.
     */
    public ContentRegistration containers(final List<ContainerDef> containers) {
        containers.forEach(container -> this.containers.put(container.id(), container));
        return this;
    }

    public ContentRegistration trees(final List<LeafDef> leaves, final List<SaplingDef> saplings, final List<TreeDef> trees) {
        leaves.forEach(leaf -> this.leaves.put(leaf.id(), leaf));
        saplings.forEach(sapling -> this.saplings.put(sapling.id(), sapling));
        ContentTrees.register(trees);
        return this;
    }

    @SubscribeEvent
    public void onRegister(final RegisterEvent event) {
        // The wear of the content's crafting tools (knife, grater, grinder), which stack as on 1.12
        ContentToolItem.registerComponent(event);
        event.register(Registries.CONSUME_EFFECT_TYPE, helper -> helper.register(Identifier.fromNamespaceAndPath(Almura.ID, "heal"),
            HealConsumeEffect.TYPE));
        // The caches' upgrade recipes
        event.register(Registries.RECIPE_SERIALIZER, Caches::registerRecipeSerializer);
        event.register(Registries.SOUND_EVENT, Machines::registerSounds);
        event.register(Registries.BLOCK, helper -> {
            // Stairs after the blocks they're made of; double slabs are their single slab's double state in 26.3
            final List<BlockDef> ordered = new ArrayList<>(this.blocks.stream().filter(def -> !def.kind().equals("stair")).toList());
            this.blocks.stream().filter(def -> def.kind().equals("stair")).forEach(ordered::add);
            for (final BlockDef def : ordered) {
                if (def.isDoubleSlab()) {
                    continue;
                }
                final CropDef crop = def.kind().equals("crop") ? this.crops.get(def.id()) : null;
                if (def.kind().equals("crop") && crop == null) {
                    Almura.LOGGER.warn("Content crop {} has no stages (age=0, age=1...); left out", def.id());
                    continue;
                }
                final LeafDef leaf = def.kind().equals("leaf") ? this.leaves.get(def.id()) : null;
                final SaplingDef sapling = def.kind().equals("sapling") ? this.saplings.get(def.id()) : null;
                final ContainerDef container = def.kind().equals("container") ? this.containers.get(def.id()) : null;
                final Block block = crop != null ? ContentBlocks.createCrop(def, crop) : leaf != null ? ContentBlocks.createLeaves(def, leaf)
                    : sapling != null ? ContentBlocks.createSapling(def, sapling) : container != null ? ContentBlocks.createContainer(def, container)
                    : ContentBlocks.create(def, this.stairBase(def));
                helper.register(Identifier.parse(def.id()), block);
                this.registeredBlocks.put(def.id(), block);
            }
            // Almura's Coin Exchange: cashes in coins, opens the bank
            CoinExchange.registerBlock(helper);
            MembershipExchange.registerBlock(helper);
            // Almura's caches and storage crates
            Caches.registerBlocks(helper);
            StorageCrates.registerBlocks(helper);
            // Almura's machines: the seed processor, kitchen slicer and kitchen grinder
            Machines.registerBlocks(helper);
        });
        event.register(Registries.ITEM, helper -> {
            // Almura's cruets: content items are handed back in them
            Cruets.register(helper, this::addToTab);
            // Almura's harvesting sack: picks the content's sack_harvest crops
            HarvestingSack.register(helper, this::addToTab);
            // Almura's Farmer's Almanac and Skills Handbook
            FarmersAlmanac.register(helper, this::addToTab);
            SkillsHandbook.register(helper, this::addToTab);
            CoinExchange.registerItem(helper, this::addToTab);
            MembershipExchange.registerItem(helper, this::addToTab);
            Caches.registerItems(helper, this::addToTab);
            StorageCrates.registerItems(helper, this::addToTab);
            Machines.registerItems(helper, this::addToTab);
            // Almura's hand coded armor: the lighted helmet
            LightedHelmet.registerItems(helper, this::addToTab);
            for (final ItemDef def : this.ordered()) {
                if (def.kind().equals("slab")) {
                    // A slab's item is its block's
                    continue;
                }
                if (def.kind().equals("seed")) {
                    final Item seed = this.seed(def);
                    if (seed != null) {
                        helper.register(Identifier.parse(def.id()), seed);
                        this.addToTab(def.group(), seed);
                    }
                    continue;
                }
                final Item item = this.item(def);
                if (item != null) {
                    helper.register(Identifier.parse(def.id()), item);
                    this.addToTab(def.group(), item);
                }
            }
            for (final BlockDef def : this.blocks) {
                final Block block = this.registeredBlocks.get(def.id());
                // A crop's item is its seed
                if (block == null || def.kind().equals("crop")) {
                    continue;
                }
                final Item item = new BlockItem(block, new Item.Properties()
                    .setId(ResourceKey.create(Registries.ITEM, Identifier.parse(def.id())))
                    .useBlockDescriptionPrefix());
                helper.register(Identifier.parse(def.id()), item);
                this.addToTab(def.group() != null ? def.group() : this.slabGroup(def.id()), item);
            }
        });
        event.register(Registries.BLOCK_ENTITY_TYPE, helper -> {
            Caches.registerBlockEntityType(helper);
            StorageCrates.registerBlockEntityType(helper);
            Machines.registerBlockEntityType(helper);
            final Set<Block> containerBlocks = new HashSet<>();
            this.registeredBlocks.values().stream().filter(block -> block instanceof ContentContainers.ContainerBlock).forEach(containerBlocks::add);
            ContentContainers.blockEntityType = new BlockEntityType<>(
                ContentContainers.ContainerBlockEntity::new, containerBlocks);
            helper.register(Identifier.fromNamespaceAndPath(Almura.ID, "container"), ContentContainers.blockEntityType);
            // The flickering lights' markers
            final Set<Block> flickering = new HashSet<>();
            this.registeredBlocks.values().stream().filter(block -> block instanceof ContentBlocks.FlickeringHorizontal).forEach(flickering::add);
            FlickerLights.blockEntityType = new BlockEntityType<>(
                FlickerLights.FlickerLightBlockEntity::new, flickering);
            helper.register(Identifier.fromNamespaceAndPath(Almura.ID, "flicker_light"), FlickerLights.blockEntityType);
        });
        event.register(Registries.MENU, helper -> {
            ContentContainers.menuType = ContentContainers.newMenuType(false);
            ContentContainers.storageBarrelMenuType = ContentContainers.newMenuType(true);
            helper.register(Identifier.fromNamespaceAndPath(Almura.ID, "container"), ContentContainers.menuType);
            helper.register(Identifier.fromNamespaceAndPath(Almura.ID, "storage_barrel"), ContentContainers.storageBarrelMenuType);
            HarvestingSack.registerMenu(helper);
            Machines.registerMenu(helper);
            this.storageBarrelItems();
        });
        event.register(Registries.CREATIVE_MODE_TAB, helper -> {
            for (final ItemGroupDef group : this.groups) {
                final List<Item> tabItems = this.tabItems.getOrDefault(group.id(), List.of());
                helper.register(Identifier.parse(group.id()), CreativeModeTab.builder()
                    .title(Component.translatable(ContentPackBuilder.itemGroupKey(group.id())))
                    .icon(() -> icon(group, tabItems))
                    .displayItems((parameters, output) -> tabItems.forEach(output::accept))
                    .build());
            }
        });
    }

    /**
     * What the storage barrel takes: the seeds, what the crops drop, and what the fruit trees' fruit leaves drop, as 3.5's did.
     */
    private void storageBarrelItems() {
        final Set<String> items = new HashSet<>(this.seeds.keySet());
        this.crops.values().forEach(crop -> crop.stages().forEach(stage -> stage.state().drops().forEach(drop -> items.add(drop.item()))));
        this.blocks.stream().filter(block -> block.kind().equals("leaf") && block.id().endsWith("_fruit_leaf"))
            .forEach(leaf -> leaf.state().drops().forEach(drop -> items.add(drop.item())));
        ContentContainers.acceptInStorageBarrel(items);
    }

    /**
     * The state a stair is made of: its {@code block} (1.12's name, as 26.3 names it: {@code minecraft:stonebrick} is
     * {@code minecraft:stone_bricks}), or stone when that isn't there.
     */
    private BlockState stairBase(final BlockDef def) {
        if (!def.kind().equals("stair")) {
            return Blocks.AIR.defaultBlockState();
        }
        final String named = def.base() == null ? null : Legacy.item(def.base(), 0);
        final Identifier base = named == null ? null : Identifier.tryParse(named);
        final Block block = base == null ? null : BuiltInRegistries.BLOCK.getOptional(base).orElse(null);
        if (block == null || block == Blocks.AIR) {
            Almura.LOGGER.warn("Content stair {} is made of {}, which doesn't exist; stone stands in", def.id(), def.base());
            return Blocks.STONE.defaultBlockState();
        }
        return block.defaultBlockState();
    }

    /**
     * A slab's creative tab, from its item's file ({@code content/item/slab}).
     */
    private String slabGroup(final String id) {
        return this.items.stream().filter(item -> item.kind().equals("slab") && item.id().equals(id)).map(ItemDef::group).findFirst().orElse(null);
    }

    private void addToTab(final String group, final Item item) {
        if (group != null) {
            this.tabItems.computeIfAbsent(group, key -> new ArrayList<>()).add(item);
        }
    }

    private static ItemStack icon(final ItemGroupDef group, final List<Item> items) {
        final Identifier iconId = group.icon() == null ? null : Identifier.tryParse(group.icon());
        if (iconId != null) {
            final Optional<Holder.Reference<Item>> icon = BuiltInRegistries.ITEM.get(iconId);
            if (icon.isPresent()) {
                return new ItemStack(icon.get());
            }
        }
        return items.isEmpty() ? new ItemStack(Items.BARRIER) : new ItemStack(items.getFirst());
    }

    /**
     * Items that others are handed back in (a cup, a jar) first, so they exist when those are made.
     */
    private List<ItemDef> ordered() {
        final Set<String> containers = this.items.stream().map(ItemDef::container).filter(id -> id != null && id.startsWith(Almura.ID + ":"))
            .collect(Collectors.toSet());
        final List<ItemDef> ordered = new ArrayList<>();
        this.items.stream().filter(def -> containers.contains(def.id())).forEach(ordered::add);
        this.items.stream().filter(def -> !containers.contains(def.id())).forEach(ordered::add);
        return ordered;
    }

    /**
     * A seed: it plants its crop on the crop's soil, and drops from grass ({@link GrassSeeds}).
     */
    private @org.jspecify.annotations.Nullable Item seed(final ItemDef def) {
        final SeedDef seed = this.seeds.get(def.id());
        final Block crop = seed == null ? null : this.registeredBlocks.get(seed.crop());
        if (crop == null) {
            Almura.LOGGER.warn("Content seed {} plants {}, which doesn't exist; left out", def.id(), seed == null ? "nothing" : seed.crop());
            return null;
        }
        final Item.Properties properties = new Item.Properties().setId(ResourceKey.create(Registries.ITEM, Identifier.parse(def.id())))
            .useItemDescriptionPrefix();
        if (def.maxStackSize() > 0) {
            properties.stacksTo(Math.min(99, def.maxStackSize()));
        }
        final Item item = new ContentSeed(crop, properties);
        GrassSeeds.add(item, seed);
        return item;
    }

    private Item item(final ItemDef def) {
        final Item.Properties properties = new Item.Properties().setId(ResourceKey.create(Registries.ITEM, Identifier.parse(def.id())));
        if (def.maxStackSize() > 0) {
            properties.stacksTo(Math.min(99, def.maxStackSize()));
        }
        // A hoe or sickle wears as vanilla's tools do; any other item with durability is a crafting tool, worn by Almura's own count so
        // that it still stacks (see ContentToolItem)
        final boolean craftingTool = def.durability() > 0 && !def.kind().equals("tool_hoe") && !def.kind().equals("tool_sickle");
        if (def.durability() > 0 && !craftingTool) {
            properties.durability(def.durability());
        }
        if (def.food() != null) {
            properties.food(food(def.food()), consumable(def));
        }
        if (def.kind().equals("tool_hoe")) {
            final ToolMaterial material = toolMaterial(def);
            // Vanilla's hoe of the same material's attack
            final float[] attack = switch (def.tier() == null ? "" : def.tier()) {
                case "minecraft:stone" -> new float[] {-1f, -2f};
                case "minecraft:iron" -> new float[] {-2f, -1f};
                case "minecraft:diamond" -> new float[] {-3f, 0f};
                default -> new float[] {0f, -3f};
            };
            properties.hoe(material, attack[0], attack[1]);
        } else if (def.kind().equals("tool_sickle")) {
            properties.tool(toolMaterial(def), SICKLE_MINEABLE, 1f, -2.5f, 0f);
        }
        final Identifier containerId = def.container() == null ? null : Identifier.tryParse(def.container());
        if (containerId != null && def.containerDamage() == 0) {
            BuiltInRegistries.ITEM.get(containerId)
                .ifPresentOrElse(container -> properties.usingConvertsTo(container.value()),
                    () -> Almura.LOGGER.warn("Content item {} is handed back in {}, which doesn't exist", def.id(), def.container()));
        }
        return craftingTool ? new ContentToolItem(properties, def.durability(), def.containerDamage()) : new Item(properties);
    }

    /**
     * The blocks sickles cut quickly (their {@code effective_on}, generated into {@code data/almura/tags/block/mineable/sickle.json}).
     */
    public static final TagKey<Block> SICKLE_MINEABLE = TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(Almura.ID,
        "mineable/sickle"));

    private static ToolMaterial toolMaterial(final ItemDef def) {
        return switch (def.tier() == null ? "" : def.tier()) {
            case "minecraft:stone" -> ToolMaterial.STONE;
            case "minecraft:iron" -> ToolMaterial.IRON;
            case "minecraft:gold" -> ToolMaterial.GOLD;
            case "minecraft:diamond" -> ToolMaterial.DIAMOND;
            default -> ToolMaterial.WOOD;
        };
    }

    /**
     * Hunger and saturation restored as 1.12 added them (its {@code food_level_change} range read at its top).
     */
    private static FoodProperties food(final FoodDef food) {
        return new FoodProperties(Math.max(0, food.nutritionMax()), Math.max(0f, food.saturation()), food.alwaysEdible());
    }

    /**
     * Eating or drinking (a drink is anything under a {@code drink} folder) for 1.12's time, then its healing and its effects at their
     * chance (the middle of 1.12's range).
     */
    private static Consumable consumable(final ItemDef def) {
        final FoodDef food = def.food();
        final Consumable.Builder builder = (def.id().contains("/drink/") ? Consumables.defaultDrink() : Consumables.defaultFood())
            .consumeSeconds(Math.max(1, food.durationTicks()) / 20f);
        if (food.health() > 0f) {
            builder.onConsume(new HealConsumeEffect(food.health()));
        }
        for (final EffectDef effect : food.effects()) {
            final List<MobEffectInstance> instances = new ArrayList<>();
            for (final String id : effect.effects()) {
                final Identifier effectId = Identifier.tryParse(id);
                final Optional<Holder.Reference<MobEffect>> holder = effectId == null ? Optional.empty() : BuiltInRegistries.MOB_EFFECT.get(effectId);
                if (holder.isPresent()) {
                    instances.add(new MobEffectInstance(holder.get(), effect.durationTicks(), effect.amplifier(), effect.ambient(),
                        effect.showParticles()));
                } else {
                    Almura.LOGGER.warn("Content item {} gives the effect {}, which doesn't exist", def.id(), id);
                }
            }
            if (!instances.isEmpty()) {
                builder.onConsume(new ApplyStatusEffectsConsumeEffect(instances, (effect.chanceMin() + effect.chanceMax()) / 200f));
            }
        }
        return builder.build();
    }
}
