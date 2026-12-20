/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.skills.server;

import com.almuradev.almura.Almura;
import com.almuradev.almura.feature.handbook.HandbookRule;
import com.almuradev.almura.feature.handbook.HandbookRule.Action;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.inspirenxe.skills.api.Skill;
import org.inspirenxe.skills.api.SkillHolder;
import org.inspirenxe.skills.api.SkillType;
import org.inspirenxe.skills.api.Skills;
import org.inspirenxe.skills.rule.Rule;
import org.inspirenxe.skills.rule.RuleBook;
import org.inspirenxe.skills.rule.RuleListener;
import org.inspirenxe.skills.rule.Trigger;
import com.almuradev.almura.mixin.SkillsPluginAccessor;
import com.almuradev.almura.mixin.SkillsRuleBookAccessor;
import com.almuradev.almura.mixin.SkillsRuleIndexAccessor;
import org.jspecify.annotations.Nullable;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.item.ItemType;
import org.spongepowered.plugin.PluginContainer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The Skills plugin's rules, as 3.5's {@code SkillsRuleReader} and {@code SkillsCropLevels} read them: Skills keeps them in its own classes
 * (its {@code RuleListener}'s {@code RuleBook}), not its API. Its rule classes are public; the plugin's listener and the book's rules are
 * private, so they are read through mixin accessors ({@link SkillsPluginAccessor}, {@link SkillsRuleBookAccessor},
 * {@link SkillsRuleIndexAccessor}). If a Skills update moves them, this logs once and the Handbook, the Almanac's levels and the sack's
 * experience go without.
 * <p>
 * Only loaded with Sponge and Skills present; see {@link ServerSkills}.
 */
final class SkillsRules {

    private static boolean warned;

    private SkillsRules() {
    }

    /**
     * Skills' rule listener, which pays rewards, and its rule book.
     */
    private record Rules(RuleListener listener, RuleBook book) {
    }

    // PluginContainer.instance() is deprecated in Sponge's plugin SPI, but it is the only way to Skills' plugin object
    @SuppressWarnings("removal")
    private static @Nullable Rules rules() {
        try {
            final Optional<PluginContainer> container = Sponge.pluginManager().plugin(Skills.ID);
            if (container.isEmpty()) {
                return null;
            }
            final RuleListener listener = ((SkillsPluginAccessor) container.get().instance()).almura$ruleListener();
            return new Rules(listener, listener.rules());
        } catch (final RuntimeException | LinkageError e) {
            warn(e);
            return null;
        }
    }

    private static void warn(final Throwable e) {
        if (!warned) {
            warned = true;
            Almura.LOGGER.warn("Couldn't read the Skills plugin's rules; the Skills Handbook, the Almanac's levels and the harvesting sack's "
                + "experience go without them", e);
        }
    }

    // ---- The Handbook

    /**
     * @return every rule that needs a level or gives experience, each block or item it names listed once
     */
    static List<HandbookRule> handbook() {
        final Rules rules = rules();
        if (rules == null) {
            return List.of();
        }
        final List<HandbookRule> handbook = new ArrayList<>();
        try {
            // The same block or item listed again by a rule's other states (a crop's ages): listed once
            final Set<String> seen = new HashSet<>();
            for (final Map.Entry<Trigger, Map<SkillType, Object>> trigger : ((SkillsRuleBookAccessor) (Object) rules.book).almura$rules()
                .entrySet()) {
                final Action action = action(trigger.getKey().name());
                if (action == null) {
                    continue;
                }
                final boolean blocks = trigger.getKey().matchesBlocks();
                for (final Map.Entry<SkillType, Object> skill : trigger.getValue().entrySet()) {
                    final String skillId = skill.getKey().key().value();
                    for (final Rule rule : ((SkillsRuleIndexAccessor) skill.getValue()).almura$rules()) {
                        final Integer level = rule.level();
                        final Double xp = rule.xp();
                        final Double money = rule.money();
                        if (level == null && (xp == null || xp <= 0)) {
                            continue;
                        }
                        for (final Object matcher : rule.matchers()) {
                            for (final String id : expand(matcher.toString(), blocks)) {
                                final HandbookRule entry = new HandbookRule(skillId, action, id, blocks, level == null ? -1 : level,
                                    xp == null || xp <= 0 ? -1 : xp, money == null || money <= 0 ? -1 : money);
                                if (seen.add(skillId + '|' + action + '|' + id + '|' + entry.level() + '|' + entry.xp())) {
                                    handbook.add(entry);
                                }
                            }
                        }
                    }
                }
            }
        } catch (final RuntimeException | LinkageError e) {
            warn(e);
            return List.of();
        }
        return handbook;
    }

    private static @Nullable Action action(final String trigger) {
        return switch (trigger) {
            case "BREAK" -> Action.BREAK;
            case "PLACE" -> Action.PLACE;
            case "INTERACT_BLOCK" -> Action.USE_ON_BLOCK;
            case "USE_TOOL" -> Action.USE;
            case "CRAFT" -> Action.CRAFT;
            case "DROP" -> Action.GATHER;
            case "SMELT" -> Action.SMELT;
            default -> null;
        };
    }

    /**
     * The ids a rule's entry names: one block or item (its states left off), a tag's ({@code #minecraft:planks}) or a namespace's
     * ({@code almura:*}).
     */
    private static List<String> expand(final String entry, final boolean blocks) {
        final int open = entry.indexOf('[');
        final String id = (open < 0 ? entry : entry.substring(0, open)).trim();
        final Registry<?> registry = blocks ? BuiltInRegistries.BLOCK : BuiltInRegistries.ITEM;
        final List<String> ids = new ArrayList<>();
        if (id.startsWith("#")) {
            final Identifier tag = Identifier.tryParse(id.substring(1));
            if (tag != null) {
                final Iterable<? extends Holder<?>> members = blocks
                    ? BuiltInRegistries.BLOCK.getTagOrEmpty(TagKey.create(Registries.BLOCK, tag))
                    : BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, tag));
                for (final Holder<?> member : members) {
                    member.unwrapKey().ifPresent(key -> ids.add(key.identifier().toString()));
                }
            }
        } else if (id.endsWith(":*")) {
            final String namespace = id.substring(0, id.length() - 2);
            for (final Identifier key : registry.keySet()) {
                if (key.getNamespace().equals(namespace)) {
                    ids.add(key.toString());
                }
            }
        } else {
            ids.add(id);
        }
        return ids;
    }

    // ---- The Almanac

    /**
     * @return the level the skill's first rule of the trigger matching the state needs, or -1 if none does
     */
    static int level(final String trigger, final String skillId, final BlockState state) {
        final Rules rules = rules();
        if (rules == null || !Skills.isAvailable()) {
            return -1;
        }
        final SkillType skill = Skills.service().skillType(skillId).orElse(null);
        if (skill == null) {
            return -1;
        }
        try {
            final Optional<Rule> rule = rules.book.find(Trigger.valueOf(trigger), skill, (org.spongepowered.api.block.BlockState) state);
            final Integer level = rule.map(Rule::level).orElse(null);
            return level == null ? -1 : level;
        } catch (final RuntimeException | LinkageError e) {
            warn(e);
            return -1;
        }
    }

    // ---- The harvesting sack

    /**
     * A sack's harvest, as Skills treats a crop's drops (its gather rules): a drop the player's level is too low for is lost, and the rest
     * pay their experience and money as Skills pays them.
     *
     * @return the drops the player keeps
     */
    static List<ItemStack> harvested(final ServerPlayer player, final List<ItemStack> drops) {
        final Rules rules = rules();
        final SkillHolder holder = SpongeSkills.holder(player).orElse(null);
        if (rules == null || holder == null) {
            return drops;
        }
        try {
            final Trigger drop = Trigger.DROP;
            final List<ItemStack> kept = new ArrayList<>();
            final Map<ItemType, Integer> counts = new LinkedHashMap<>();
            for (final ItemStack stack : drops) {
                final ItemType type = (ItemType) (Object) stack.getItem();
                boolean gated = false;
                for (final Skill skill : holder.skills().values()) {
                    final Optional<Rule> rule = rules.book.find(drop, skill.type(), type);
                    if (rule.isPresent()) {
                        final Integer level = rule.get().level();
                        if (level != null && level > skill.level()) {
                            gated = true;
                        }
                    }
                }
                if (!gated) {
                    kept.add(stack);
                    counts.merge(type, stack.getCount(), Integer::sum);
                }
            }
            for (final Map.Entry<ItemType, Integer> count : counts.entrySet()) {
                rules.listener.rewardItem(null, (org.spongepowered.api.entity.living.player.server.ServerPlayer) player, holder, drop,
                    count.getKey(), count.getValue());
            }
            return kept;
        } catch (final RuntimeException | LinkageError e) {
            warn(e);
            return drops;
        }
    }
}
