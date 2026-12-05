/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.client;

import com.almuradev.almura.feature.claim.network.ClaimMessages.Box;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import org.inspirenxe.strata.api.ComponentFactory;
import org.inspirenxe.strata.api.control.display.Image;
import org.inspirenxe.strata.api.layout.Anchor;
import org.inspirenxe.strata.api.layout.AnchorPanel;
import org.inspirenxe.strata.api.text.Text;
import org.inspirenxe.strata.api.theme.Border;
import org.inspirenxe.strata.api.visual.PixelBuffer;
import org.inspirenxe.strata.api.visual.Sampling;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * A top-down map of the land around a claim, as the Claim Builder and the Claim Manager's Resize tab show it: the land in its map colours
 * (from the chunks the client has), other claims outlined in their colours, the claim being shaped filled in its own colour, and the player.
 * North is up. It covers at least {@value #MIN_SPAN} blocks, more for a larger claim.
 */
final class ClaimMap {

    static final float SIZE = 128f;
    private static final int PIXELS = 128, MIN_SPAN = 96, UNLOADED = 0xFF202020;
    private static final Border BORDER = Border.of(0xB9FFFFFF, 1f);

    private final PixelBuffer pixels = PixelBuffer.of(PIXELS, PIXELS);
    // The terrain under the map, kept while the map shows the same area
    private int @Nullable [] terrain;
    private int terrainX = Integer.MIN_VALUE, terrainZ = Integer.MIN_VALUE, terrainSpan;

    /**
     * @return the map in a 1 pixel border, {@link #SIZE} + 2 square
     */
    AnchorPanel component(final ComponentFactory factory) {
        final Image image = factory.image().setPixels(this.pixels).setScaling(Image.Scaling.STRETCH).setSampling(Sampling.NEAREST);
        image.setSize(SIZE, SIZE);
        image.setTooltip(Text.of("North is up. White: you. Outlined: other claims."));
        return factory.anchorPanel().setBorder(BORDER).add(image.setAnchor(Anchor.TOP_LEFT).setMargin(1f, 1f, 0f, 0f));
    }

    /**
     * Draws the map around {@code shaped} (around the player without one).
     *
     * @param others claims outlined in their own colours
     * @param inner claims drawn inside the shaped one (its subdivisions)
     * @param color the shaped claim's colour, RGB
     */
    void draw(final @Nullable Box shaped, final int color, final List<Box> others, final List<Box> inner, final BlockPos player) {
        final ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        final int centerX = shaped != null ? Math.floorDiv(shaped.minX() + shaped.maxX(), 2) : player.getX();
        final int centerZ = shaped != null ? Math.floorDiv(shaped.minZ() + shaped.maxZ(), 2) : player.getZ();
        final int extent = shaped != null ? Math.max(shaped.maxX() - shaped.minX(), shaped.maxZ() - shaped.minZ()) + 17 : 0;
        // Spans in steps of 32 blocks, so small changes don't redraw the terrain
        final int span = Math.max(MIN_SPAN, (extent + 31) / 32 * 32);
        final int left = centerX - span / 2, top = centerZ - span / 2;
        if (this.terrain == null || left != this.terrainX || top != this.terrainZ || span != this.terrainSpan) {
            this.terrain = terrain(level, left, top, span);
            this.terrainX = left;
            this.terrainZ = top;
            this.terrainSpan = span;
        }
        final int[] out = this.pixels.array();
        System.arraycopy(this.terrain, 0, out, 0, out.length);
        for (final Box other : others) {
            rect(out, other, left, top, span, 0x50000000 | color(other.type()), 0xFF000000 | color(other.type()));
        }
        if (shaped != null) {
            rect(out, shaped, left, top, span, 0x60000000 | color, 0xFF000000 | color);
        }
        for (final Box box : inner) {
            rect(out, box, left, top, span, 0x40000000 | color(box.type()), 0xFF000000 | color(box.type()));
        }
        final int px = pixel(player.getX(), left, span), pz = pixel(player.getZ(), top, span);
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                set(out, px + dx, pz + dz, dx == 0 && dz == 0 ? 0xFF000000 : 0xFFFFFFFF);
            }
        }
        this.pixels.changed();
    }

    // As the claim outlines
    static int color(final int type) {
        return switch (type) {
            case ClientboundData.ADMIN -> 0xFF3030;
            case ClientboundData.TOWN -> 0x30E030;
            case ClientboundData.SUBDIVISION -> 0xE0E0E0;
            default -> 0xFFD700;
        };
    }

    private static int pixel(final int block, final int start, final int span) {
        return (int) Math.floor((block - start) * (double) PIXELS / span);
    }

    private static void rect(final int[] out, final Box box, final int left, final int top, final int span, final int fill, final int edge) {
        final int p0 = Math.max(-1, pixel(box.minX(), left, span)), q0 = Math.max(-1, pixel(box.minZ(), top, span));
        final int p1 = Math.min(PIXELS, Math.max(p0, pixel(box.maxX() + 1, left, span) - 1));
        final int q1 = Math.min(PIXELS, Math.max(q0, pixel(box.maxZ() + 1, top, span) - 1));
        for (int q = q0; q <= q1; q++) {
            for (int p = p0; p <= p1; p++) {
                if (p >= 0 && p < PIXELS && q >= 0 && q < PIXELS) {
                    final boolean border = p == p0 || p == p1 || q == q0 || q == q1;
                    out[q * PIXELS + p] = border ? edge : blend(out[q * PIXELS + p], fill);
                }
            }
        }
    }

    private static void set(final int[] out, final int x, final int y, final int color) {
        if (x >= 0 && x < PIXELS && y >= 0 && y < PIXELS) {
            out[y * PIXELS + x] = color;
        }
    }

    private static int blend(final int under, final int over) {
        final int alpha = over >>> 24;
        final int r = (((under >> 16) & 0xFF) * (255 - alpha) + ((over >> 16) & 0xFF) * alpha) / 255;
        final int g = (((under >> 8) & 0xFF) * (255 - alpha) + ((over >> 8) & 0xFF) * alpha) / 255;
        final int b = ((under & 0xFF) * (255 - alpha) + (over & 0xFF) * alpha) / 255;
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    /**
     * The land as a map shows it: each pixel the top block's map colour, lighter or darker as the ground rises or falls to the north.
     * Unloaded chunks stay dark.
     */
    private static int[] terrain(final ClientLevel level, final int left, final int top, final int span) {
        final int[] pixels = new int[PIXELS * PIXELS];
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int q = 0; q < PIXELS; q++) {
            final int z = top + (int) ((q + 0.5) * span / PIXELS);
            for (int p = 0; p < PIXELS; p++) {
                final int x = left + (int) ((p + 0.5) * span / PIXELS);
                if (!level.hasChunk(x >> 4, z >> 4)) {
                    pixels[q * PIXELS + p] = UNLOADED;
                    continue;
                }
                final int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                pos.set(x, y, z);
                final BlockState state = level.getBlockState(pos);
                final MapColor color = state.getMapColor(level, pos);
                final int north = level.hasChunk(x >> 4, (z - 1) >> 4) ? level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z - 1) - 1 : y;
                final MapColor.Brightness brightness = color == MapColor.WATER ? MapColor.Brightness.NORMAL
                    : y > north ? MapColor.Brightness.HIGH : y < north ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                pixels[q * PIXELS + p] = color == MapColor.NONE ? UNLOADED : 0xFF000000 | color.calculateARGBColor(brightness);
            }
        }
        return pixels;
    }
}
