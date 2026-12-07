/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.gui;

import com.almuradev.almura.feature.claim.ClientClaimVisuals;
import com.almuradev.almura.feature.claim.network.ClientboundClaimVisualPacket;
import net.malisis.core.client.gui.component.container.BasicContainer;
import net.malisis.core.client.gui.render.GuiRenderer;
import net.malisis.core.util.FontColors;
import net.minecraft.block.material.MapColor;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

/**
 * A top-down map of the land around a claim, as the Claim Builder and the Claim Manager's Resize tab show it: the land in its map colours
 * (from the chunks the client has), other claims outlined in their colours, the claim being shaped filled in its own colour, and the player.
 * North is up. It covers at least {@value #MIN_SPAN} blocks, more for a larger claim.
 */
@SideOnly(Side.CLIENT)
public final class UIClaimMap extends BasicContainer<UIClaimMap> {

    /** The map's size on screen, with its 1 pixel border. */
    public static final int SIZE = 130;
    private static final int PIXELS = 128, MIN_SPAN = 96, UNLOADED = 0xFF202020;
    // A texture per map, kept for the game's life rather than made again each time a window opens
    private static final Map<String, ResourceLocation> TEXTURES = new HashMap<>();
    private static final Map<String, DynamicTexture> PIXEL_BUFFERS = new HashMap<>();

    private final ResourceLocation texture;
    private final DynamicTexture pixels;
    // The terrain under the map, kept while the map shows the same area
    @Nullable private int[] terrain;
    private int terrainX = Integer.MIN_VALUE, terrainZ = Integer.MIN_VALUE, terrainSpan;

    /**
     * @param key which map this is ("builder" or "resize"), so each window reuses its own texture
     */
    public UIClaimMap(final String key) {
        super(SIZE, SIZE);
        this.setBackgroundAlpha(0);
        this.setBorder(FontColors.WHITE, 1, 185);
        this.setPadding(0, 0);
        DynamicTexture pixels = PIXEL_BUFFERS.get(key);
        if (pixels == null) {
            pixels = new DynamicTexture(PIXELS, PIXELS);
            PIXEL_BUFFERS.put(key, pixels);
            TEXTURES.put(key, Minecraft.getMinecraft().getTextureManager().getDynamicTextureLocation("almura_claim_map_" + key, pixels));
        }
        this.pixels = pixels;
        this.texture = TEXTURES.get(key);
        this.setTooltip("North is up. White: you. Outlined: other claims.");
        this.setForeground(this::drawMap);
    }

    private void drawMap(final GuiRenderer renderer) {
        // Drawn outside of the renderer's batch
        renderer.draw();
        Minecraft.getMinecraft().getTextureManager().bindTexture(this.texture);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        Gui.drawModalRectWithCustomSizedTexture(this.screenX() + 1, this.screenY() + 1, 0.0F, 0.0F, PIXELS, PIXELS, PIXELS, PIXELS);
        // Back to what the renderer had bound (bindDefaultTexture skips binding when it thinks that texture is current)
        renderer.forceRebind();
        renderer.startDrawing();
    }

    /**
     * Draws the map around {@code shaped} (around the player without one).
     *
     * @param color the shaped claim's colour, RGB
     * @param others claims outlined in their own colours
     * @param inner claims drawn inside the shaped one (its subdivisions)
     */
    public void draw(@Nullable final ClientboundClaimVisualPacket.Box shaped, final int color, final List<ClientboundClaimVisualPacket.Box> others,
        final List<ClientboundClaimVisualPacket.Box> inner, final BlockPos player) {
        final World world = Minecraft.getMinecraft().world;
        if (world == null) {
            return;
        }
        final int centerX = shaped != null ? Math.floorDiv(shaped.minX + shaped.maxX, 2) : player.getX();
        final int centerZ = shaped != null ? Math.floorDiv(shaped.minZ + shaped.maxZ, 2) : player.getZ();
        final int extent = shaped != null ? Math.max(shaped.maxX - shaped.minX, shaped.maxZ - shaped.minZ) + 17 : 0;
        // Spans in steps of 32 blocks, so small changes don't redraw the terrain
        final int span = Math.max(MIN_SPAN, (extent + 31) / 32 * 32);
        final int left = centerX - span / 2, top = centerZ - span / 2;
        if (this.terrain == null || left != this.terrainX || top != this.terrainZ || span != this.terrainSpan) {
            this.terrain = terrain(world, left, top, span);
            this.terrainX = left;
            this.terrainZ = top;
            this.terrainSpan = span;
        }
        final int[] out = this.pixels.getTextureData();
        // OptiFine makes the texture's array larger than the map (room for shader layers): only the map's pixels are copied
        System.arraycopy(this.terrain, 0, out, 0, this.terrain.length);
        for (final ClientboundClaimVisualPacket.Box other : others) {
            final int otherColor = ClientClaimVisuals.color(other.type);
            rect(out, other, left, top, span, 0x50000000 | otherColor, 0xFF000000 | otherColor);
        }
        if (shaped != null) {
            rect(out, shaped, left, top, span, 0x60000000 | color, 0xFF000000 | color);
        }
        for (final ClientboundClaimVisualPacket.Box box : inner) {
            final int innerColor = ClientClaimVisuals.color(box.type);
            rect(out, box, left, top, span, 0x40000000 | innerColor, 0xFF000000 | innerColor);
        }
        final int px = pixel(player.getX(), left, span), pz = pixel(player.getZ(), top, span);
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                set(out, px + dx, pz + dz, dx == 0 && dz == 0 ? 0xFF000000 : 0xFFFFFFFF);
            }
        }
        this.pixels.updateDynamicTexture();
    }

    private static int pixel(final int block, final int start, final int span) {
        return (int) Math.floor((block - start) * (double) PIXELS / span);
    }

    private static void rect(final int[] out, final ClientboundClaimVisualPacket.Box box, final int left, final int top, final int span,
        final int fill, final int edge) {
        final int p0 = Math.max(-1, pixel(box.minX, left, span)), q0 = Math.max(-1, pixel(box.minZ, top, span));
        final int p1 = Math.min(PIXELS, Math.max(p0, pixel(box.maxX + 1, left, span) - 1));
        final int q1 = Math.min(PIXELS, Math.max(q0, pixel(box.maxZ + 1, top, span) - 1));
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
    private static int[] terrain(final World world, final int left, final int top, final int span) {
        final int[] pixels = new int[PIXELS * PIXELS];
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int q = 0; q < PIXELS; q++) {
            final int z = top + (int) ((q + 0.5) * span / PIXELS);
            for (int p = 0; p < PIXELS; p++) {
                final int x = left + (int) ((p + 0.5) * span / PIXELS);
                final Chunk chunk = world.getChunkProvider().getLoadedChunk(x >> 4, z >> 4);
                if (chunk == null || chunk.isEmpty()) {
                    pixels[q * PIXELS + p] = UNLOADED;
                    continue;
                }
                final int y = surface(chunk, x, z, pos);
                final MapColor color = y < 0 ? MapColor.AIR : chunk.getBlockState(x & 15, y, z & 15).getMapColor(world, pos.setPos(x, y, z));
                if (color == MapColor.AIR) {
                    pixels[q * PIXELS + p] = UNLOADED;
                    continue;
                }
                final Chunk northChunk = world.getChunkProvider().getLoadedChunk(x >> 4, (z - 1) >> 4);
                final int north = northChunk == null || northChunk.isEmpty() ? y : surface(northChunk, x, z - 1, pos);
                // MapColor's shades: 0 darker, 1 as is, 2 lighter
                final int shade = color == MapColor.WATER ? 1 : y > north ? 2 : y < north ? 0 : 1;
                pixels[q * PIXELS + p] = 0xFF000000 | color.getMapColor(shade);
            }
        }
        return pixels;
    }

    /**
     * @return the height of the top block a map shows at a column (looking past blocks with no map colour, such as glass), -1 for none
     */
    private static int surface(final Chunk chunk, final int x, final int z, final BlockPos.MutableBlockPos pos) {
        int y = chunk.getHeightValue(x & 15, z & 15) - 1;
        final int bottom = Math.max(0, y - 16);
        while (y >= bottom) {
            final IBlockState state = chunk.getBlockState(x & 15, y, z & 15);
            if (state.getMapColor(chunk.getWorld(), pos.setPos(x, y, z)) != MapColor.AIR) {
                return y;
            }
            y--;
        }
        return -1;
    }
}
