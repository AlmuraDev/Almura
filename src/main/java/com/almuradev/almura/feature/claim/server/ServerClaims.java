/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.server;

import com.almuradev.almura.core.permission.RuntimePermissions;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundAction;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundAdmin;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundSave;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundResize;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundStake;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundTrust;
import com.almuradev.almura.feature.claim.network.PlayerClaimsMessages.ServerboundPlayerClaims;
import com.almuradev.almura.feature.notification.server.ServerNotifications;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The Claim Manager on the server, as 3.5's: the claim each player stands in for the HUD and the window, the window's changes, claim
 * outlines and "Kill monsters in claim", all through GriefDefender. Touches nothing of GriefDefender's itself ({@link GriefDefenderClaims}
 * does), so a server without it loads none of its classes; there the window says it needs GriefDefender.
 * <p>
 * Permissions, as 3.5's: {@code almura.claim.base} opens the window; a claim's owner or a {@code griefdefender.admin.*} administrator changes
 * it.
 */
public final class ServerClaims {

    static final String TITLE = "Claim Manager";
    private static final String BASE = "almura.claim.base";
    // How often players' claims are looked at, and claims with "Kill monsters in claim" cleared, in ticks
    private static final int DATA_EVERY_TICKS = 10, KILL_EVERY_TICKS = 40;

    private int ticks;

    private ServerClaims() {
    }

    public static void install() {
        if (Claims.available()) {
            NeoForge.EVENT_BUS.register(new ServerClaims());
        }
    }

    @SubscribeEvent
    public void onServerStarted(final ServerStartedEvent event) {
        GriefDefenderClaims.start();
        ClaimDefaults.hook(GriefDefenderClaims::defaultsChanged);
    }

    @SubscribeEvent
    public void onServerStopped(final ServerStoppedEvent event) {
        GriefDefenderClaims.stop();
    }

    @SubscribeEvent
    public void onServerTick(final ServerTickEvent.Post event) {
        this.ticks++;
        if (this.ticks % DATA_EVERY_TICKS == 0) {
            GriefDefenderClaims.tick(event.getServer());
        }
        if (this.ticks % KILL_EVERY_TICKS == 0) {
            GriefDefenderClaims.killMonsters(event.getServer());
        }
    }

    @SubscribeEvent
    public void onLoggedIn(final PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof final ServerPlayer player) {
            GriefDefenderClaims.forget(player);
        }
    }

    @SubscribeEvent
    public void onLoggedOut(final PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof final ServerPlayer player) {
            GriefDefenderClaims.forget(player);
        }
    }

    @SubscribeEvent
    public void onIncomingDamage(final LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof final ServerPlayer player && event.getSource().getEntity() != null
            && GriefDefenderClaims.monsterBlocked(player, event.getSource().getEntity())) {
            event.setCanceled(true);
        }
    }

    // ---- From the window

    public static void open(final ServerPlayer player) {
        if (!Claims.available()) {
            ServerNotifications.sendPopup(player, TITLE, "Claims need GriefDefender, which this server doesn't have.", 4);
            return;
        }
        if (!RuntimePermissions.has(player, BASE)) {
            ServerNotifications.sendPopup(player, TITLE, "Insufficient Permissions to manage this claim!", 2);
            return;
        }
        GriefDefenderClaims.open(player);
    }

    public static void save(final ServerPlayer player, final ServerboundSave message) {
        if (Claims.available()) {
            GriefDefenderClaims.save(player, message);
        }
    }

    public static void action(final ServerPlayer player, final ServerboundAction message) {
        if (Claims.available()) {
            GriefDefenderClaims.action(player, message);
        }
    }

    public static void resize(final ServerPlayer player, final ServerboundResize message) {
        if (Claims.available()) {
            GriefDefenderClaimEditor.resize(player, message);
        }
    }

    public static void trust(final ServerPlayer player, final ServerboundTrust message) {
        if (Claims.available()) {
            GriefDefenderClaimEditor.trust(player, message);
        }
    }

    public static void admin(final ServerPlayer player, final ServerboundAdmin message) {
        if (Claims.available()) {
            GriefDefenderClaimAdmin.handle(player, message);
        }
    }

    public static void stake(final ServerPlayer player, final ServerboundStake message) {
        if (!Claims.available()) {
            return;
        }
        if (!RuntimePermissions.has(player, BASE)) {
            ServerNotifications.sendPopup(player, TITLE, "Insufficient Permissions to stake a claim!", 3);
            return;
        }
        GriefDefenderClaimBuilder.stake(player, message);
    }

    /**
     * The Player Claims and Admin Claims windows.
     */
    public static void playerClaims(final ServerPlayer player, final ServerboundPlayerClaims message) {
        if (!Claims.available()) {
            ServerNotifications.sendPopup(player, "Player Claims", "Claims need GriefDefender, which this server doesn't have.", 4);
            return;
        }
        GriefDefenderPlayerClaims.handle(player, message);
    }
}
