/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.mixin;

import org.inspirenxe.skills.api.SkillType;
import org.inspirenxe.skills.rule.RuleBook;
import org.inspirenxe.skills.rule.Trigger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/**
 * The Skills plugin's rules by trigger and skill, for {@code SkillsRules}; each value is a {@code RuleBook.Index}, read through
 * {@link SkillsRuleIndexAccessor}. Pseudo: Skills is a server plugin Almura runs without.
 */
@Pseudo
@Mixin(RuleBook.class)
public interface SkillsRuleBookAccessor {

    @Accessor("rules")
    Map<Trigger, Map<SkillType, Object>> almura$rules();
}
