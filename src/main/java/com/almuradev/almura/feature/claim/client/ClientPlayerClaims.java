/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.client;

import com.almuradev.almura.feature.claim.network.PlayerClaimsMessages.ClientboundPlayerClaims;
import com.almuradev.almura.feature.claim.network.PlayerClaimsMessages.ServerboundPlayerClaims;
import com.almuradev.almura.feature.menu.InGameScreens;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.jspecify.annotations.Nullable;

/**
 * The Player Claims and Admin Claims windows on the client, as 3.5's {@code ClientClaimManager} opened them: asked for from the F12 menu,
 * opened (or refreshed) with what the server sends.
 */
public final class ClientPlayerClaims {

    private static @Nullable PlayerClaimsScreen screen;

    private ClientPlayerClaims() {
    }

    /**
     * Asks the server for the player's claims, which opens Player Claims.
     */
    public static void requestPlayerClaims() {
        send(ServerboundPlayerClaims.OPEN, "", false);
    }

    /**
     * Asks the server for its admin claims, which opens Admin Claims (for GriefDefender administrators).
     */
    public static void requestAdminClaims() {
        send(ServerboundPlayerClaims.OPEN, "", true);
    }

    static void send(final int action, final String claim, final boolean admin) {
        ClientPacketDistributor.sendToServer(new ServerboundPlayerClaims(action, claim, admin));
    }

    /**
     * The claims from the server: refreshes the window when it is showing the same list, otherwise opens it over the screen showing (the F12
     * menu), which Close goes back to.
     */
    public static void onPlayerClaims(final ClientboundPlayerClaims message) {
        if (screen != null && InGameScreens.isShowing(screen) && screen.isAdmin() == message.admin()) {
            screen.update(message);
            return;
        }
        final PlayerClaimsScreen opened = new PlayerClaimsScreen(message);
        screen = opened;
        InGameScreens.open(opened, Minecraft.getInstance().gui.screen());
    }
}
