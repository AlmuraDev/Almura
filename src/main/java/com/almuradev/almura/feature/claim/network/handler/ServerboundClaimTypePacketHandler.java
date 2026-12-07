/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.network.handler;

import com.almuradev.almura.feature.claim.ServerClaimManager;
import com.almuradev.almura.feature.claim.network.ServerboundClaimTypePacket;
import com.almuradev.almura.feature.notification.ServerNotificationManager;
import com.almuradev.almura.shared.util.PacketUtil;
import com.griefdefender.api.GriefDefender;
import com.griefdefender.api.claim.Claim;
import com.griefdefender.api.claim.ClaimResult;
import com.griefdefender.api.claim.ClaimType;
import com.griefdefender.api.claim.ClaimTypes;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.spongepowered.api.Platform;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.entity.living.player.Player;
import org.spongepowered.api.network.MessageHandler;
import org.spongepowered.api.network.PlayerConnection;
import org.spongepowered.api.network.RemoteConnection;
import org.spongepowered.api.text.Text;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import javax.annotation.Nullable;
import javax.inject.Inject;

public final class ServerboundClaimTypePacketHandler implements MessageHandler<ServerboundClaimTypePacket> {

    private final ServerNotificationManager notificationManager;
    private final ServerClaimManager serverClaimManager;
    private final Logger logger;

    @Inject
    public ServerboundClaimTypePacketHandler(final ServerNotificationManager notificationManager, final ServerClaimManager serverClaimManager,
        final Logger logger) {
        this.notificationManager = notificationManager;
        this.serverClaimManager = serverClaimManager;
        this.logger = logger;
    }

    @Override
    public void handleMessage(final ServerboundClaimTypePacket message, final RemoteConnection connection, final Platform.Type side) {
        if (!(side.isServer() && connection instanceof PlayerConnection && PacketUtil
                .checkThreadAndEnqueue((MinecraftServer) Sponge.getServer(), message, this, connection, side))) {
            return;
        }
        final Player player = ((PlayerConnection) connection).getPlayer();
        if (!player.hasPermission(ServerClaimManager.adminPermission)) {
            this.popup(player, "Only GriefDefender administrators can change a claim's type.");
            return;
        }
        final Claim claim = this.serverClaimManager.claimLookup(player, message.x, message.y, message.z, message.worldName);
        if (claim == null || claim.isWilderness()) {
            this.popup(player, "There is no claim here.");
            return;
        }
        if (claim.isSubdivision()) {
            this.popup(player, "A subdivision's type can't be changed.");
            return;
        }
        final ClaimType type = type(message.type);
        if (type == null) {
            this.popup(player, "Unknown claim type.");
            return;
        }
        if (claim.getType() == type) {
            return;
        }
        // An admin claim has no player owner, so the administrator who changes it to another type becomes its owner
        final UUID owner = type == ClaimTypes.ADMIN ? null : claim.isAdminClaim() ? player.getUniqueId() : claim.getOwnerUniqueId();
        final ClaimResult result = this.changeType(claim, type, owner, player);
        if (!result.successful()) {
            this.popup(player, "Couldn't change the claim's type: " + result.getResultType().name().toLowerCase(Locale.ROOT).replace('_', ' '));
            return;
        }
        this.logger.info(player.getName() + " changed claim " + claim.getUniqueId() + " to type " + type.getName());
        this.popup(player, "Claim changed to " + label(type) + ".");
        this.serverClaimManager.sendUpdateTo(player, claim, claim.getPlayers(), true, "claimTypeChanged");
    }

    /**
     * Changes the type as GriefDefender's own claim menu does, with the player as the source: the API's changeType has none, and
     * GriefDefender then refuses admin claims as if the player weren't an administrator. The API's is used if that method isn't found.
     */
    private ClaimResult changeType(final Claim claim, final ClaimType type, @Nullable final UUID owner, final Player player) {
        // The source may be the player, GriefDefender's user for them, or their claim data in the claim's world, depending on the version
        final Object[] sources = {player, GriefDefender.getCore().getUser(player.getUniqueId()),
            GriefDefender.getCore().getPlayerData(claim.getWorldUniqueId(), player.getUniqueId())};
        final List<String> seen = new ArrayList<>();
        final List<Method> methods = new ArrayList<>();
        for (Class<?> c = claim.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            methods.addAll(Arrays.asList(c.getDeclaredMethods()));
        }
        for (final Method method : methods) {
            final Class<?>[] parameters = method.getParameterTypes();
            if (!"changeType".equals(method.getName())) {
                continue;
            }
            seen.add(Arrays.toString(parameters));
            if (parameters.length != 3) {
                continue;
            }
            // 3.0: (source, type, owner); 1.5: (type, owner, source)
            final boolean sourceFirst = parameters[1].isInstance(type);
            final int typeAt = sourceFirst ? 1 : 0, ownerAt = sourceFirst ? 2 : 1, sourceAt = sourceFirst ? 0 : 2;
            if (!parameters[typeAt].isInstance(type)) {
                continue;
            }
            Object source = null;
            for (final Object candidate : sources) {
                if (candidate != null && parameters[sourceAt].isInstance(candidate)) {
                    source = candidate;
                    break;
                }
            }
            if (source == null) {
                continue;
            }
            final Object ownerArgument;
            if (parameters[ownerAt] == Optional.class) {
                ownerArgument = Optional.ofNullable(owner);
            } else if (parameters[ownerAt] == UUID.class) {
                ownerArgument = owner;
            } else {
                continue;
            }
            final Object[] arguments = new Object[3];
            arguments[typeAt] = type;
            arguments[ownerAt] = ownerArgument;
            arguments[sourceAt] = source;
            try {
                method.setAccessible(true);
                final Object result = method.invoke(claim, arguments);
                if (result instanceof ClaimResult) {
                    return (ClaimResult) result;
                }
            } catch (final ReflectiveOperationException | RuntimeException e) {
                this.logger.warn("Couldn't change the claim type through GriefDefender's claim menu method", e);
            }
        }
        this.logger.warn("GriefDefender's claim menu method for changing a claim type wasn't found; admin claims may be refused. changeType methods: " + seen);
        return claim.changeType(type, owner);
    }

    private void popup(final Player player, final String text) {
        this.notificationManager.sendPopupNotification(player, ServerClaimManager.notificationTitle, Text.of(text), 5);
    }

    @Nullable
    private static ClaimType type(final String name) {
        switch (name == null ? "" : name.toLowerCase(Locale.ROOT)) {
            case "basic":
                return ClaimTypes.BASIC;
            case "town":
                return ClaimTypes.TOWN;
            case "admin":
                return ClaimTypes.ADMIN;
            default:
                return null;
        }
    }

    private static String label(final ClaimType type) {
        return type == ClaimTypes.ADMIN ? "an admin claim" : type == ClaimTypes.TOWN ? "a town claim" : "a basic claim";
    }
}
