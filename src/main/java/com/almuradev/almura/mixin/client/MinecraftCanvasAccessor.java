/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.mixin.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.inspirenxe.strata.minecraft.MinecraftCanvas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The GUI graphics Strata's Minecraft canvas paints to, for {@code StrataGraphics}.
 */
@Mixin(MinecraftCanvas.class)
public interface MinecraftCanvasAccessor {

    @Accessor("graphics")
    GuiGraphicsExtractor almura$graphics();
}
