/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.mixin.client;

import com.almuradev.almura.feature.hud.Huds;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.debug.DebugColumn;
import net.minecraft.client.gui.components.debug.DebugGroupContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The F3 screen's text: left out while Almura's HUD shows its own debug panels (26.4 draws it a column at a time).
 */
@Mixin(DebugColumn.class)
public abstract class DebugColumnMixin {

    @Inject(method = "add", at = @At("HEAD"), cancellable = true)
    private void almura$hideLines(final DebugGroupContents contents, final GuiGraphicsExtractor graphics, final Font font,
        final int scaledScreenWidth, final CallbackInfo ci) {
        if (Huds.showsDebugPanels()) {
            ci.cancel();
        }
    }
}
