/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Timer;

/**
 * WorldEdit's progress-message timer ({@code FutureProgressListener}'s private static {@code timer}), for {@code WorldEditShutdown}. Pseudo:
 * Almura builds and runs without WorldEdit, and only calls this when WorldEdit is loaded.
 */
@Pseudo
@Mixin(targets = "com.sk89q.worldedit.command.util.FutureProgressListener")
public interface WorldEditProgressListenerAccessor {

    @Accessor("timer")
    static Timer almura$timer() {
        throw new AssertionError();
    }
}
