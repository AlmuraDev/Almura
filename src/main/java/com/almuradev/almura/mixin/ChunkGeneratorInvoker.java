/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.mixin;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * A chunk generator's codec, which names its kind in the chunk generator registry (World Control shows it): 26.3 keeps it protected.
 */
@Mixin(ChunkGenerator.class)
public interface ChunkGeneratorInvoker {

    @Invoker("codec")
    MapCodec<? extends ChunkGenerator> almura$codec();
}
