/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.menu;

import com.almuradev.almura.mixin.client.MinecraftCanvasAccessor;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.inspirenxe.strata.api.extension.Painter;
import org.inspirenxe.strata.core.paint.CanvasPainter;
import org.inspirenxe.strata.minecraft.MinecraftCanvas;
import org.jspecify.annotations.Nullable;

/**
 * The game's GUI graphics behind a Strata painter, while Strata paints, so something Strata can't draw (a player model) is drawn in Strata's
 * order: under what Strata paints after it, such as tooltips. The painter's canvas is public; the Minecraft canvas keeps its graphics
 * private, so they're read through {@link MinecraftCanvasAccessor}. Any other painter or canvas answers null, and callers draw the old way
 * (over the screen).
 * <p>
 * Until Strata offers a hook of its own for this (a visual drawn through a callback, say).
 */
public final class StrataGraphics {

    private StrataGraphics() {
    }

    /**
     * @return the GUI graphics the painter draws to, or null if they can't be found
     */
    public static @Nullable GuiGraphicsExtractor of(final Painter painter) {
        if (painter instanceof final CanvasPainter canvasPainter && canvasPainter.canvas() instanceof final MinecraftCanvas canvas) {
            return ((MinecraftCanvasAccessor) (Object) canvas).almura$graphics();
        }
        return null;
    }
}
