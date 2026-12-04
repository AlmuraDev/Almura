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
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundOpen;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundVisuals;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundAction;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundOpen;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundSave;
import com.almuradev.almura.feature.menu.InGameScreens;
import com.almuradev.almura.feature.worldedit.client.SelectionOutline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.gizmos.Gizmos;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Claims on the client, as 3.5's {@code ClientClaimManager} and {@code ClientClaimVisuals}: the claim the player stands in (for the HUD and
 * the Claim Manager), and the outline of the claim the server sent, drawn as a grid on its walls (and its top and bottom for cuboid claims).
 */
public final class ClientClaims {

    // 3.5's grid spacing, spread out on large claims so the grid doesn't turn into a solid wall
    private static final int GRID = 4, MAX_GRID_LINES = 64;
    private static final float GRID_WIDTH = 1.5f, EDGE_WIDTH = 3.0f, VANILLA_LINE_WIDTH = 2.5f;

    private static ClientboundData data = ClientboundData.EMPTY;
    private static List<Box> boxes = List.of();
    private static @Nullable ClientLevel outlineLevel;
    private static @Nullable ClaimScreen screen;

    private ClientClaims() {
    }

    /**
     * @return the claim the player stands in, or {@link ClientboundData#EMPTY} from a server without GriefDefender
     */
    public static ClientboundData data() {
        return data;
    }

    static boolean showingOutline() {
        return !boxes.isEmpty();
    }

    static void closed(final ClaimScreen closed) {
        if (screen == closed) {
            screen = null;
        }
    }

    // ---- From the server

    public static void onData(final ClientboundData message) {
        data = message;
        if (screen != null) {
            screen.update();
        }
    }

    public static void onOpen(final ClientboundOpen message) {
        final ClaimScreen opened = new ClaimScreen(message.owner(), message.trusted(), message.admin());
        screen = opened;
        InGameScreens.open(opened, Minecraft.getInstance().gui.screen());
    }

    public static void onVisuals(final ClientboundVisuals message) {
        boxes = List.copyOf(message.boxes());
        outlineLevel = Minecraft.getInstance().level;
        if (screen != null) {
            screen.update();
        }
    }

    // ---- To the server

    /**
     * Asks the server to open the Claim Manager (the Features menu's Claim Management).
     */
    public static void requestOpen() {
        ClientPacketDistributor.sendToServer(new ServerboundOpen());
    }

    static void save(final String name, final String greeting, final String farewell) {
        ClientPacketDistributor.sendToServer(new ServerboundSave(name, greeting, farewell));
    }

    static void send(final ServerboundAction action) {
        ClientPacketDistributor.sendToServer(action);
    }

    /**
     * Draws the outline the server sent, and forgets the last server's claim on joining another.
     */
    public static final class Hooks {

        @SubscribeEvent
        public void onLoggingIn(final ClientPlayerNetworkEvent.LoggingIn event) {
            data = ClientboundData.EMPTY;
            boxes = List.of();
            outlineLevel = null;
        }

        @SubscribeEvent
        public void onSubmitCustomGeometry(final SubmitCustomGeometryEvent event) {
            if (boxes.isEmpty()) {
                return;
            }
            final Minecraft minecraft = Minecraft.getInstance();
            final ClientLevel level = minecraft.level;
            // The outline belongs to the world it was sent in
            if (level == null || level != outlineLevel) {
                boxes = List.of();
                outlineLevel = null;
                return;
            }
            final float scale = minecraft.getWindow().getAppropriateLineWidth() / VANILLA_LINE_WIDTH;
            try (Gizmos.TemporaryCollection ignored = minecraft.levelRenderer.collectPerFrameRenderThreadGizmos()) {
                for (final Box box : boxes) {
                    // Basic claims cover the world's full height; only cuboid claims have their own floor and ceiling
                    final int y0 = box.cuboid() ? box.minY() : level.getMinY();
                    final int y1 = box.cuboid() ? box.maxY() + 1 : level.getMaxY() + 1;
                    final int x0 = box.minX(), z0 = box.minZ(), x1 = box.maxX() + 1, z1 = box.maxZ() + 1;
                    final int color = color(box.type());
                    final int size = Math.max(x1 - x0, Math.max(y1 - y0, z1 - z0));
                    final int step = Math.max(GRID, (size + MAX_GRID_LINES - 1) / MAX_GRID_LINES);
                    SelectionOutline.fillBox(x0, y0, z0, x1, y1, z1, color);
                    SelectionOutline.gridBox(x0, y0, z0, x1, y1, z1, step, box.cuboid(), color, GRID_WIDTH * scale);
                    SelectionOutline.edgeBox(x0, y0, z0, x1, y1, z1, color, EDGE_WIDTH * scale);
                }
            }
        }

        // 3.5's colours
        private static int color(final int type) {
            return switch (type) {
                case ClientboundData.ADMIN -> 0xFF3030;
                case ClientboundData.TOWN -> 0x30E030;
                case ClientboundData.SUBDIVISION -> 0xE0E0E0;
                default -> 0xFFD700;
            };
        }
    }
}
