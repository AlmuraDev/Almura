/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.mixin;

import org.inspirenxe.skills.rule.Rule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/**
 * A skill's rules for one trigger (the Skills plugin's private {@code RuleBook.Index}), for {@code SkillsRules}. Pseudo: Skills is a server
 * plugin Almura runs without.
 */
@Pseudo
@Mixin(targets = "org.inspirenxe.skills.rule.RuleBook$Index")
public interface SkillsRuleIndexAccessor {

    @Accessor("rules")
    List<Rule> almura$rules();
}
