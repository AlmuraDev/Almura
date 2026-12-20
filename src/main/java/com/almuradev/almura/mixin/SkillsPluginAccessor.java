/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.mixin;

import org.inspirenxe.skills.SkillsPlugin;
import org.inspirenxe.skills.rule.RuleListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The Skills plugin's rule listener, for {@code SkillsRules}. Pseudo: Skills is a server plugin Almura runs without.
 */
@Pseudo
@Mixin(SkillsPlugin.class)
public interface SkillsPluginAccessor {

    @Accessor("ruleListener")
    RuleListener almura$ruleListener();
}
