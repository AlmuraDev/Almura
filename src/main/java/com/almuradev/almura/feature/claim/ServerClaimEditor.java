/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim;

import com.almuradev.almura.feature.claim.network.ClaimBufs;
import com.almuradev.almura.feature.claim.network.ClientboundClaimResizePacket;
import com.almuradev.almura.feature.claim.network.ClientboundClaimTrustPacket;
import com.almuradev.almura.feature.claim.network.ClientboundClaimVisualPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimResizePacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimTrustPacket;
import com.almuradev.almura.shared.network.NetworkConfig;
import com.griefdefender.api.Core;
import com.griefdefender.api.GriefDefender;
import com.griefdefender.api.claim.Claim;
import com.griefdefender.api.claim.ClaimResult;
import com.griefdefender.api.claim.ClaimType;
import com.griefdefender.api.claim.TrustType;
import com.griefdefender.api.claim.TrustTypes;
import com.griefdefender.api.data.PlayerData;
import org.slf4j.Logger;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.entity.living.player.Player;
import org.spongepowered.api.entity.living.player.User;
import org.spongepowered.api.network.ChannelBinding;
import org.spongepowered.api.network.ChannelId;
import org.spongepowered.api.service.user.UserStorageService;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.inject.Singleton;

/**
 * The Claim Manager's Resize and Trust tabs on the server, through GriefDefender. Only bound when GriefDefender is installed.
 * <p>
 * Resize changes the whole claim the player stands in (its top level), and only its owner or an administrator may; Trust changes the claim
 * the player stands in (a subdivision has its own), and its owner, an administrator or a player it trusts as Manager may, except Manager
 * trusts, which only the owner or an administrator may give or take.
 */
@Singleton
public final class ServerClaimEditor {

    // GriefDefender's "everyone" in trust lists
    private static final UUID PUBLIC = UUID.fromString("41C82C87-7AfB-4024-BA57-13D2C99CAE77");
    private static final String[] EVERYONE = {"everyone", "public", "all"};
    private static final String[] LEVEL_NAMES = {"accessor", "container", "builder", "manager"};
    // How far around the claim the window is told about other claims, in blocks
    private static final int NEARBY = 512;

    private final ChannelBinding.IndexedMessageChannel network;
    private final ServerClaimBuilder builder;
    private final ServerClaimManager claims;
    private final Logger logger;

    @Inject
    public ServerClaimEditor(@ChannelId(NetworkConfig.CHANNEL) final ChannelBinding.IndexedMessageChannel network,
        final ServerClaimBuilder builder, final ServerClaimManager claims, final Logger logger) {
        this.network = network;
        this.builder = builder;
        this.claims = claims;
        this.logger = logger;
    }

    // Built on first use: until GriefDefender has registered its trust types, the TrustTypes constants are placeholders
    private static List<TrustType> levels() {
        return Arrays.asList(TrustTypes.ACCESSOR, TrustTypes.CONTAINER, TrustTypes.BUILDER, TrustTypes.MANAGER);
    }

    private static boolean isOwner(final Player player, final Claim claim) {
        return player.getUniqueId().equals(claim.getOwnerUniqueId());
    }

    @Nullable
    private Claim standingIn(final Player player) {
        final Claim claim = ServerClaimBuilder.claimOf(player);
        if (claim == null || claim.isWilderness()) {
            this.builder.popup(player, "Stand in a claim first.", 3);
            return null;
        }
        return claim;
    }

    // ---- Resize

    public void sendResize(final Player player) {
        final Claim here = this.standingIn(player);
        if (here != null) {
            this.network.sendTo(player, this.resizeInfo(player, ServerClaimManager.topClaim(here)));
        }
    }

    private ClientboundClaimResizePacket resizeInfo(final Player player, final Claim claim) {
        final Core core = GriefDefender.getCore();
        final UUID world = claim.getWorldUniqueId();
        final ClaimType type = claim.getType();
        final UUID owner = claim.getOwnerUniqueId();
        final PlayerData ownerData = owner == null ? null : core.getPlayerData(world, owner);
        final ClaimBufs.TypeLimits limits = claim.isAdminClaim() || ownerData == null
            ? ClaimBufs.TypeLimits.free()
            : new ClaimBufs.TypeLimits(claim.isTown() ? ClientboundClaimVisualPacket.TOWN : ClientboundClaimVisualPacket.BASIC,
                ownerData.getMinClaimX(type), ownerData.getMinClaimY(type), ownerData.getMinClaimZ(type),
                ownerData.getMaxClaimX(type), ownerData.getMaxClaimY(type), ownerData.getMaxClaimZ(type), 0, 0,
                ownerData.getEconomyClaimBlockCost(), ownerData.getTaxRate(type));
        final ClientboundClaimVisualPacket.Box box = ServerClaimManager.visualBox(claim);
        final List<ClientboundClaimVisualPacket.Box> children = new ArrayList<>();
        for (final Claim child : claim.getChildren(true)) {
            children.add(ServerClaimManager.visualBox(child));
        }
        final int cx = (box.minX + box.maxX) / 2, cz = (box.minZ + box.maxZ) / 2;
        final int reach = NEARBY + Math.max(box.maxX - box.minX, box.maxZ - box.minZ) / 2;
        final PlayerData actor = core.getPlayerData(world, player.getUniqueId());
        return new ClientboundClaimResizePacket(box, children, new ClaimBufs.BuilderData(
            core.isEconomyModeEnabled(), ServerClaimBuilder.volume(core),
            ServerClaimBuilder.balance(player), actor == null ? 0 : actor.getRemainingClaimBlocks(), ServerClaimBuilder.WORLD_MIN_Y,
            ServerClaimBuilder.WORLD_MAX_Y, ServerClaimBuilder.gap(this.logger), Collections.singletonList(limits),
            ServerClaimBuilder.nearby(world, cx, cz, reach, claim.getUniqueId())));
    }

    public void resize(final Player player, final ServerboundClaimResizePacket message) {
        final Claim here = this.standingIn(player);
        if (here == null) {
            return;
        }
        final Claim claim = ServerClaimManager.topClaim(here);
        if (!isOwner(player, claim) && !ServerClaimBuilder.admin(player)) {
            this.builder.popup(player, "Only the claim's owner can resize it.", 4);
            this.network.sendTo(player, this.resizeInfo(player, claim));
            return;
        }
        final ClientboundClaimVisualPacket.Box box = ServerClaimManager.visualBox(claim);
        // A 2D claim keeps its height; a 3D one takes the new one
        final int minY = claim.isCuboid() ? Math.min(message.minY, message.maxY) : box.minY;
        final int maxY = claim.isCuboid() ? Math.max(message.minY, message.maxY) : box.maxY;
        final ClaimResult result;
        try {
            result = resize(claim, player, Math.min(message.minX, message.maxX), Math.max(message.minX, message.maxX), minY, maxY,
                Math.min(message.minZ, message.maxZ), Math.max(message.minZ, message.maxZ));
        } catch (final RuntimeException e) {
            this.logger.error("GriefDefender couldn't resize claim " + claim.getUniqueId() + " for " + player.getName(), e);
            this.builder.popup(player, "The claim couldn't be resized.", 5);
            this.network.sendTo(player, this.resizeInfo(player, claim));
            return;
        }
        if (result.successful()) {
            this.builder.popup(player, "Claim resized!", 4);
            this.claims.sendUpdateTo(player, claim, claim.getPlayers(), false, "resize");
        } else {
            this.builder.popup(player, ServerClaimBuilder.reason(result).replace("staked", "resized"), 6);
        }
        this.network.sendTo(player, this.resizeInfo(player, claim));
    }

    /**
     * Resizes as the player: GriefDefender's API resizes without one, and then can't charge for the blocks added, so its claim's own resize
     * that takes the player is used when it has one. Each axis is a pair (x1, x2, y1, y2, z1, z2), as GriefDefender takes them.
     */
    private static ClaimResult resize(final Claim claim, final Player player, final int x1, final int x2, final int y1, final int y2,
        final int z1, final int z2) {
        Method withPlayer = null;
        for (final Method method : claim.getClass().getMethods()) {
            final Class<?>[] parameters = method.getParameterTypes();
            if (method.getName().equals("resize") && parameters.length == 7 && parameters[0].isInstance(player)
                && ClaimResult.class.isAssignableFrom(method.getReturnType())) {
                withPlayer = method;
                break;
            }
        }
        if (withPlayer == null) {
            return claim.resize(x1, x2, y1, y2, z1, z2);
        }
        try {
            return (ClaimResult) withPlayer.invoke(claim, player, x1, x2, y1, y2, z1, z2);
        } catch (final InvocationTargetException e) {
            throw e.getCause() instanceof RuntimeException ? (RuntimeException) e.getCause() : new IllegalStateException(e.getCause());
        } catch (final IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- Trust

    public void sendTrust(final Player player) {
        final Claim claim = this.standingIn(player);
        if (claim != null) {
            this.network.sendTo(player, trustInfo(player, claim));
        }
    }

    private static boolean canChangeManagers(final Player player, final Claim claim) {
        return isOwner(player, claim) || ServerClaimBuilder.admin(player);
    }

    private static boolean canChangeTrust(final Player player, final Claim claim) {
        return canChangeManagers(player, claim) || claim.isUserTrusted(player.getUniqueId(), TrustTypes.MANAGER);
    }

    private static ClientboundClaimTrustPacket trustInfo(final Player player, final Claim claim) {
        final List<ClientboundClaimTrustPacket.Entry> entries = new ArrayList<>();
        final List<TrustType> levels = levels();
        for (int level = 0; level < levels.size(); level++) {
            final TrustType type = levels.get(level);
            for (final UUID user : claim.getUserTrusts(type)) {
                entries.add(new ClientboundClaimTrustPacket.Entry(user.toString(), playerName(user), false, level));
            }
            for (final String group : claim.getGroupTrusts(type)) {
                entries.add(new ClientboundClaimTrustPacket.Entry(group, group, true, level));
            }
        }
        entries.sort(Comparator.comparingInt((ClientboundClaimTrustPacket.Entry entry) -> entry.level).reversed()
            .thenComparing(entry -> entry.name.toLowerCase(Locale.ROOT)));
        return new ClientboundClaimTrustPacket(canChangeTrust(player, claim), canChangeManagers(player, claim), entries, ClaimGroups.names());
    }

    private static String playerName(final UUID user) {
        if (PUBLIC.equals(user)) {
            return "Everyone";
        }
        return Sponge.getServiceManager().provide(UserStorageService.class).flatMap(storage -> storage.get(user)).map(User::getName)
            .orElse(user.toString());
    }

    public void trust(final Player player, final ServerboundClaimTrustPacket message) {
        final Claim claim = this.standingIn(player);
        if (claim == null || message.level < 0 || message.level >= LEVEL_NAMES.length) {
            return;
        }
        if (!canChangeTrust(player, claim) || (message.level == ServerboundClaimTrustPacket.MANAGER && !canChangeManagers(player, claim))) {
            this.builder.popup(player, "You can't change who this claim trusts.", 4);
            return;
        }
        final TrustType type = levels().get(message.level);
        final String name = message.name.trim();
        final ClaimResult result;
        final String who;
        if (message.group) {
            String group = null;
            for (final String known : ClaimGroups.names()) {
                if (known.equalsIgnoreCase(name)) {
                    group = known;
                }
            }
            if (group == null && message.add) {
                this.builder.popup(player, "There's no group called " + name + ".", 4);
                return;
            }
            final String target = group == null ? name : group;
            who = "group " + target;
            result = message.add ? claim.addGroupTrust(target, type) : claim.removeGroupTrust(target, type);
        } else {
            final UUID user = playerId(name);
            if (user == null) {
                this.builder.popup(player, "No player called " + name + " has played here.", 4);
                return;
            }
            if (message.add && user.equals(claim.getOwnerUniqueId())) {
                this.builder.popup(player, "The owner is always trusted.", 4);
                return;
            }
            who = playerName(user);
            result = message.add ? claim.addUserTrust(user, type) : claim.removeUserTrust(user, type);
        }
        if (result.successful()) {
            claim.getData().save();
            final String level = LEVEL_NAMES[message.level];
            this.builder.popup(player, message.add ? "Trusted " + who + " as " + level + "." : "Removed " + who + "'s " + level + " trust.", 4);
            this.claims.sendUpdateTo(player, claim, claim.getPlayers(), false, "trust");
        } else {
            this.builder.popup(player, "The trust couldn't be changed (" + result.getResultType() + ").", 5);
        }
        this.network.sendTo(player, trustInfo(player, claim));
    }

    /**
     * A player by name (online, or who has played here), a UUID (as the Trust list sends to remove one), or "everyone".
     */
    @Nullable
    private static UUID playerId(final String name) {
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
        final Player online = Sponge.getServer().getPlayer(name).orElse(null);
        if (online != null) {
            return online.getUniqueId();
        }
        return Sponge.getServiceManager().provide(UserStorageService.class).flatMap(storage -> storage.get(name)).map(User::getUniqueId)
            .orElse(null);
    }
}
