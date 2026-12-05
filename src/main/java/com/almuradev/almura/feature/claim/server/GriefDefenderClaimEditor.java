/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.server;

import com.almuradev.almura.Almura;
import com.almuradev.almura.core.permission.RuntimePermissions;
import com.almuradev.almura.feature.claim.network.ClaimMessages.Box;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundBuilder;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundData;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundResize;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundTrust;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundResize;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundTrust;
import com.almuradev.almura.feature.claim.network.ClaimMessages.TrustEntry;
import com.almuradev.almura.feature.claim.network.ClaimMessages.TypeLimits;
import com.almuradev.almura.feature.notification.server.ServerNotifications;
import com.griefdefender.api.Core;
import com.griefdefender.api.GriefDefender;
import com.griefdefender.api.claim.Claim;
import com.griefdefender.api.claim.ClaimResult;
import com.griefdefender.api.claim.ClaimType;
import com.griefdefender.api.claim.ClaimTypes;
import com.griefdefender.api.claim.TrustType;
import com.griefdefender.api.claim.TrustTypes;
import com.griefdefender.api.data.PlayerData;
import com.griefdefender.lib.flowpowered.math.vector.Vector3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.neoforged.neoforge.common.UsernameCache;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The Claim Manager's Resize and Trust tabs on the server, through GriefDefender. Only loaded (through {@link ServerClaims}) when
 * GriefDefender is installed.
 * <p>
 * Resize changes the whole claim the player stands in (its top level), and only its owner or an administrator may; Trust changes the claim
 * the player stands in (a subdivision has its own), and its owner, an administrator or a player it trusts as Manager may, except Manager
 * trusts, which only the owner or an administrator may give or take.
 */
final class GriefDefenderClaimEditor {

    // GriefDefender's "everyone" in trust lists
    private static final UUID PUBLIC = UUID.fromString("41C82C87-7AfB-4024-BA57-13D2C99CAE77");
    private static final String[] EVERYONE = {"everyone", "public", "all"};
    private static final List<TrustType> LEVELS = List.of(TrustTypes.ACCESSOR, TrustTypes.CONTAINER, TrustTypes.BUILDER, TrustTypes.MANAGER);
    // How far around the claim the window is told about other claims, in blocks
    private static final int NEARBY = 512;

    private GriefDefenderClaimEditor() {
    }

    private static boolean admin(final ServerPlayer player) {
        return RuntimePermissions.has(player, GriefDefenderClaims.ADMIN_PERMISSION);
    }

    private static @Nullable Claim standingIn(final ServerPlayer player) {
        final Claim claim = GriefDefenderClaims.claimOf(player);
        if (claim == null || claim.isWilderness()) {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "Stand in a claim first.", 3);
            return null;
        }
        return claim;
    }

    // ---- Resize

    static void sendResize(final ServerPlayer player) {
        final Claim here = standingIn(player);
        if (here != null) {
            PacketDistributor.sendToPlayer(player, resizeInfo(player, GriefDefenderClaims.top(here)));
        }
    }

    private static ClientboundResize resizeInfo(final ServerPlayer player, final Claim claim) {
        final Core core = GriefDefender.getCore();
        final UUID world = claim.getWorldUniqueId();
        final boolean free = claim.isAdminClaim();
        final ClaimType type = claim.getType();
        final UUID owner = claim.getOwnerUniqueId();
        final PlayerData ownerData = owner == null ? null : core.getPlayerData(world, owner);
        final TypeLimits limits = free || ownerData == null
            ? new TypeLimits(ClientboundData.ADMIN, 1, 1, 1, 0, 0, 0, 0, 0, 0)
            : new TypeLimits(claim.isTown() ? ClientboundData.TOWN : ClientboundData.BASIC,
                ownerData.getMinClaimX(type), ownerData.getMinClaimY(type), ownerData.getMinClaimZ(type),
                ownerData.getMaxClaimX(type), ownerData.getMaxClaimY(type), ownerData.getMaxClaimZ(type), 0, 0,
                ownerData.getEconomyClaimBlockCost());
        final Box box = GriefDefenderClaims.box(claim);
        final List<Box> children = new ArrayList<>();
        for (final Claim child : claim.getChildren(true)) {
            children.add(GriefDefenderClaims.box(child));
        }
        final int cx = (box.minX() + box.maxX()) / 2, cz = (box.minZ() + box.maxZ()) / 2;
        final int reach = NEARBY + Math.max(box.maxX() - box.minX(), box.maxZ() - box.minZ()) / 2;
        final List<Box> nearby = new ArrayList<>();
        for (final Claim other : core.getClaimManager(world).getWorldClaims()) {
            if (other.isWilderness() || other.getUniqueId().equals(claim.getUniqueId())) {
                continue;
            }
            final Vector3i lesser = other.getLesserBoundaryCorner();
            final Vector3i greater = other.getGreaterBoundaryCorner();
            if (greater.getX() >= cx - reach && lesser.getX() <= cx + reach && greater.getZ() >= cz - reach && lesser.getZ() <= cz + reach) {
                nearby.add(GriefDefenderClaims.box(other));
            }
        }
        final PlayerData actor = core.getPlayerData(world, player.getUUID());
        final ServerLevel level = player.level();
        return new ClientboundResize(box, children, new ClientboundBuilder(core.isEconomyModeEnabled(), GriefDefenderClaimBuilder.balance(player),
            actor.getRemainingClaimBlocks(), level.getMinY(), level.getMaxY(), GriefDefenderClaimBuilder.gap(), List.of(limits), nearby));
    }

    static void resize(final ServerPlayer player, final ServerboundResize message) {
        final Claim here = standingIn(player);
        if (here == null) {
            return;
        }
        final Claim claim = GriefDefenderClaims.top(here);
        if (!GriefDefenderClaims.isOwner(player, claim) && !admin(player)) {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "Only the claim's owner can resize it.", 4);
            return;
        }
        final Vector3i lesser = claim.getLesserBoundaryCorner();
        final Vector3i greater = claim.getGreaterBoundaryCorner();
        // A 2D claim keeps its height; a 3D one takes the new one
        final int minY = claim.isCuboid() ? Math.min(message.minY(), message.maxY()) : lesser.getY();
        final int maxY = claim.isCuboid() ? Math.max(message.minY(), message.maxY()) : greater.getY();
        final ClaimResult result;
        try {
            result = resize(claim, player, Math.min(message.minX(), message.maxX()), Math.max(message.minX(), message.maxX()), minY, maxY,
                Math.min(message.minZ(), message.maxZ()), Math.max(message.minZ(), message.maxZ()));
        } catch (final RuntimeException e) {
            Almura.LOGGER.error("GriefDefender couldn't resize claim {} for {}", claim.getUniqueId(), player.getName().getString(), e);
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "The claim couldn't be resized.", 5);
            return;
        }
        if (result.successful()) {
            GriefDefenderClaims.claimsChanged();
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "Claim resized!", 4);
        } else {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, GriefDefenderClaimBuilder.reason(result).replace("staked", "resized"), 6);
        }
        PacketDistributor.sendToPlayer(player, resizeInfo(player, claim));
    }

    /**
     * Resizes as the player: GriefDefender's API resizes without one, and then can't charge for the blocks added, so its claim's own
     * resize that takes the player is used when it has one. Each axis is a pair (x1, x2, y1, y2, z1, z2), as GriefDefender takes them.
     */
    private static ClaimResult resize(final Claim claim, final ServerPlayer player, final int x1, final int x2, final int y1, final int y2,
        final int z1, final int z2) {
        final Method withPlayer;
        try {
            withPlayer = claim.getClass().getMethod("resize", Object.class, int.class, int.class, int.class, int.class, int.class, int.class);
        } catch (final NoSuchMethodException e) {
            return claim.resize(x1, x2, y1, y2, z1, z2);
        }
        try {
            return (ClaimResult) withPlayer.invoke(claim, player, x1, x2, y1, y2, z1, z2);
        } catch (final InvocationTargetException e) {
            throw e.getCause() instanceof final RuntimeException runtime ? runtime : new IllegalStateException(e.getCause());
        } catch (final IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- Trust

    static void sendTrust(final ServerPlayer player) {
        final Claim claim = standingIn(player);
        if (claim != null) {
            PacketDistributor.sendToPlayer(player, trustInfo(player, claim));
        }
    }

    private static boolean canChangeManagers(final ServerPlayer player, final Claim claim) {
        return GriefDefenderClaims.isOwner(player, claim) || admin(player);
    }

    private static boolean canChangeTrust(final ServerPlayer player, final Claim claim) {
        return canChangeManagers(player, claim) || claim.isUserTrusted(player.getUUID(), TrustTypes.MANAGER);
    }

    private static ClientboundTrust trustInfo(final ServerPlayer player, final Claim claim) {
        final List<TrustEntry> entries = new ArrayList<>();
        for (int level = 0; level < LEVELS.size(); level++) {
            final TrustType type = LEVELS.get(level);
            for (final UUID user : claim.getUserTrusts(type)) {
                entries.add(new TrustEntry(user.toString(), playerName(user), false, level));
            }
            for (final String group : claim.getGroupTrusts(type)) {
                entries.add(new TrustEntry(group, group, true, level));
            }
        }
        entries.sort(Comparator.comparingInt(TrustEntry::level).reversed().thenComparing(entry -> entry.name().toLowerCase(Locale.ROOT)));
        return new ClientboundTrust(canChangeTrust(player, claim), canChangeManagers(player, claim), entries, ClaimDefaults.groups());
    }

    private static String playerName(final UUID user) {
        if (PUBLIC.equals(user)) {
            return "Everyone";
        }
        final String name = UsernameCache.getLastKnownUsername(user);
        return name == null ? user.toString() : name;
    }

    static void trust(final ServerPlayer player, final ServerboundTrust message) {
        final Claim claim = standingIn(player);
        if (claim == null) {
            return;
        }
        if (message.level() < 0 || message.level() >= LEVELS.size()) {
            return;
        }
        if (!canChangeTrust(player, claim) || (message.level() == ServerboundTrust.MANAGER && !canChangeManagers(player, claim))) {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "You can't change who this claim trusts.", 4);
            return;
        }
        final TrustType type = LEVELS.get(message.level());
        final String name = message.name().strip();
        final ClaimResult result;
        final String who;
        if (message.group()) {
            final String group = ClaimDefaults.groups().stream().filter(known -> known.equalsIgnoreCase(name)).findFirst().orElse(null);
            if (group == null && message.add()) {
                ServerNotifications.sendPopup(player, ServerClaims.TITLE, "There's no group called " + name + ".", 4);
                return;
            }
            who = "group " + (group == null ? name : group);
            result = message.add() ? claim.addGroupTrust(group, type) : claim.removeGroupTrust(group == null ? name : group, type);
        } else {
            final UUID user = playerId(player, name);
            if (user == null) {
                ServerNotifications.sendPopup(player, ServerClaims.TITLE, "No player called " + name + " has played here.", 4);
                return;
            }
            if (message.add() && user.equals(claim.getOwnerUniqueId())) {
                ServerNotifications.sendPopup(player, ServerClaims.TITLE, "The owner is always trusted.", 4);
                return;
            }
            who = playerName(user);
            result = message.add() ? claim.addUserTrust(user, type) : claim.removeUserTrust(user, type);
        }
        if (result.successful()) {
            claim.getData().save();
            final String level = type.getName().toLowerCase(Locale.ROOT);
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, message.add() ? "Trusted " + who + " as " + level + "."
                : "Removed " + who + "'s " + level + " trust.", 4);
            GriefDefenderClaims.claimsChanged();
        } else {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "The trust couldn't be changed (" + result.getResultType() + ").", 5);
        }
        PacketDistributor.sendToPlayer(player, trustInfo(player, claim));
    }

    /**
     * A player by name (online, or who has played here), a UUID (as the Trust list sends to remove one), or "everyone".
     */
    private static @Nullable UUID playerId(final ServerPlayer asking, final String name) {
        for (final String everyone : EVERYONE) {
            if (everyone.equalsIgnoreCase(name)) {
                return PUBLIC;
            }
        }
        try {
            return UUID.fromString(name);
        } catch (final IllegalArgumentException ignored) {
            // A name
        }
        final ServerPlayer online = asking.level().getServer().getPlayerList().getPlayerByName(name);
        if (online != null) {
            return online.getUUID();
        }
        // The server's own profile cache (usercache.json) first, then NeoForge's
        final UUID cached = asking.level().getServer().services().nameToIdCache().get(name).map(NameAndId::id).orElse(null);
        if (cached != null) {
            return cached;
        }
        for (final Map.Entry<UUID, String> known : UsernameCache.getMap().entrySet()) {
            if (known.getValue().equalsIgnoreCase(name)) {
                return known.getKey();
            }
        }
        return null;
    }
}
