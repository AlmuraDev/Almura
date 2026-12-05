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
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundBuilderResult;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundData;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundStake;
import com.almuradev.almura.feature.claim.network.ClaimMessages.TypeLimits;
import com.almuradev.almura.feature.economy.EconomyAccounts;
import com.almuradev.almura.feature.economy.server.SpongeEconomy;
import com.almuradev.almura.feature.notification.server.ServerNotifications;
import com.griefdefender.api.Core;
import com.griefdefender.api.GriefDefender;
import com.griefdefender.api.claim.Claim;
import com.griefdefender.api.claim.ClaimResult;
import com.griefdefender.api.claim.ClaimResultType;
import com.griefdefender.api.claim.ClaimType;
import com.griefdefender.api.claim.ClaimTypes;
import com.griefdefender.api.data.PlayerData;
import com.griefdefender.lib.kyori.adventure.text.Component;
import com.griefdefender.lib.kyori.adventure.text.TextComponent;
import com.griefdefender.lib.flowpowered.math.vector.Vector3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The Claim Builder ("Stake your Claim") on the server: what the window needs to check a claim as the player shapes it, and the claim it
 * stakes, made through GriefDefender's claim builder with its usual checks (size, claim limit, overlap, funds or claim blocks), so a claim
 * costs what one made with the claim tool would. Only loaded (through {@link ServerClaims}) when GriefDefender is installed.
 * <p>
 * Permissions: basic claims need GriefDefender's {@code griefdefender.user.claim.create.basic}, town claims
 * {@code griefdefender.user.claim.create.town}; administrators ({@code griefdefender.admin.*}) also stake admin and 3D claims, without
 * GriefDefender's limits or cost.
 */
final class GriefDefenderClaimBuilder {

    private static final String CREATE_BASIC = "griefdefender.user.claim.create.basic";
    private static final String CREATE_TOWN = "griefdefender.user.claim.create.town";
    // How far around the player the window is told about other claims, in blocks
    private static final int NEARBY = 768;
    private static final int MAX_NAME = 64;

    private GriefDefenderClaimBuilder() {
    }

    /**
     * Opens the Claim Builder for a player in the wilderness.
     */
    static void open(final ServerPlayer player) {
        final Claim here = GriefDefenderClaims.claimOf(player);
        if (here == null) {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "There are no claims in this world.", 3);
            return;
        }
        if (!here.isWilderness()) {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "Step out of this claim to stake a new one.", 4);
            return;
        }
        final List<ClaimType> types = types(player);
        if (types.isEmpty()) {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "You don't have permission to stake claims.", 4);
            return;
        }
        PacketDistributor.sendToPlayer(player, builder(player, here.getWorldUniqueId(), types));
    }

    private static List<ClaimType> types(final ServerPlayer player) {
        final boolean admin = RuntimePermissions.has(player, GriefDefenderClaims.ADMIN_PERMISSION);
        final List<ClaimType> types = new ArrayList<>();
        if (admin || RuntimePermissions.has(player, CREATE_BASIC)) {
            types.add(ClaimTypes.BASIC);
        }
        if (admin || RuntimePermissions.has(player, CREATE_TOWN)) {
            types.add(ClaimTypes.TOWN);
        }
        if (admin) {
            types.add(ClaimTypes.ADMIN);
        }
        return types;
    }

    private static ClientboundBuilder builder(final ServerPlayer player, final UUID world, final List<ClaimType> types) {
        final Core core = GriefDefender.getCore();
        final PlayerData data = core.getPlayerData(world, player.getUUID());
        final List<TypeLimits> limits = new ArrayList<>();
        for (final ClaimType type : types) {
            if (type == ClaimTypes.ADMIN) {
                limits.add(new TypeLimits(ClientboundData.ADMIN, 1, 1, 1, 0, 0, 0, 0, 0, 0));
                continue;
            }
            int used = 0;
            for (final Claim claim : data.getClaims()) {
                if (type.equals(claim.getType())) {
                    used++;
                }
            }
            limits.add(new TypeLimits(type == ClaimTypes.TOWN ? ClientboundData.TOWN : ClientboundData.BASIC,
                data.getMinClaimX(type), data.getMinClaimY(type), data.getMinClaimZ(type),
                data.getMaxClaimX(type), data.getMaxClaimY(type), data.getMaxClaimZ(type),
                used, data.getCreateClaimLimit(type), data.getEconomyClaimBlockCost()));
        }
        final List<Box> nearby = new ArrayList<>();
        final int px = player.getBlockX(), pz = player.getBlockZ();
        for (final Claim claim : core.getClaimManager(world).getWorldClaims()) {
            if (claim.isWilderness()) {
                continue;
            }
            final Vector3i lesser = claim.getLesserBoundaryCorner();
            final Vector3i greater = claim.getGreaterBoundaryCorner();
            if (greater.getX() >= px - NEARBY && lesser.getX() <= px + NEARBY && greater.getZ() >= pz - NEARBY && lesser.getZ() <= pz + NEARBY) {
                nearby.add(GriefDefenderClaims.box(claim));
            }
        }
        final ServerLevel level = player.level();
        return new ClientboundBuilder(core.isEconomyModeEnabled(), balance(player), data.getRemainingClaimBlocks(), level.getMinY(),
            level.getMaxY(), gap(), limits, nearby);
    }

    /**
     * GriefDefender's {@code unclaimable-block-radius}: how far from another player's claim a new one must stay. Not in its API, so read
     * from its global config.
     */
    static int gap() {
        final Path file = FMLPaths.CONFIGDIR.get().resolve("griefdefender").resolve("global.yml");
        try {
            for (final String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                final String setting = line.strip();
                if (setting.startsWith("unclaimable-block-radius:")) {
                    return Math.max(0, Integer.parseInt(setting.substring(setting.indexOf(':') + 1).strip()));
                }
            }
        } catch (final IOException | NumberFormatException e) {
            Almura.LOGGER.warn("Unable to read GriefDefender's unclaimable-block-radius from {}", file, e);
        }
        return 0;
    }

    static double balance(final ServerPlayer player) {
        final EconomyAccounts accounts = SpongeEconomy.accounts();
        final BigDecimal balance = accounts == null ? null : accounts.balance(EconomyAccounts.Account.player(player.getUUID()));
        return balance == null ? -1 : balance.doubleValue();
    }

    /**
     * Stakes the claim the window sent, checking everything again: the player may have moved, spent their money or lost a permission since
     * the window opened.
     */
    static void stake(final ServerPlayer player, final ServerboundStake message) {
        final Claim here = GriefDefenderClaims.claimOf(player);
        if (here == null) {
            result(player, false, "There are no claims in this world.");
            return;
        }
        final ClaimType type = switch (message.kind()) {
            case ClientboundData.TOWN -> ClaimTypes.TOWN;
            case ClientboundData.ADMIN -> ClaimTypes.ADMIN;
            default -> ClaimTypes.BASIC;
        };
        if (!types(player).contains(type)) {
            result(player, false, "You don't have permission to stake that kind of claim.");
            return;
        }
        final boolean admin = RuntimePermissions.has(player, GriefDefenderClaims.ADMIN_PERMISSION);
        final boolean cuboid = message.cuboid() && admin;
        final ServerLevel level = player.level();
        final int minY = cuboid ? Math.max(level.getMinY(), Math.min(message.minY(), message.maxY())) : level.getMinY();
        final int maxY = cuboid ? Math.min(level.getMaxY(), Math.max(message.minY(), message.maxY())) : level.getMaxY();
        final int minX = Math.min(message.minX(), message.maxX()), maxX = Math.max(message.minX(), message.maxX());
        final int minZ = Math.min(message.minZ(), message.maxZ()), maxZ = Math.max(message.minZ(), message.maxZ());
        final boolean free = type == ClaimTypes.ADMIN;
        final Claim.Builder builder = Claim.builder()
            .world(here.getWorldUniqueId())
            // GriefDefender takes each axis as a pair: x1, x2, y1, y2, z1, z2
            .bounds(minX, maxX, minY, maxY, minZ, maxZ)
            .cuboid(cuboid)
            .type(type)
            .source(player)
            .requireClaimBlocks(!free)
            .sizeRestrictions(!admin)
            .levelRestrictions(!admin)
            .createLimitRestrictions(!admin);
        if (type != ClaimTypes.ADMIN) {
            builder.owner(player.getUUID());
        }
        final ClaimResult result;
        try {
            result = builder.build();
        } catch (final RuntimeException e) {
            Almura.LOGGER.error("GriefDefender couldn't stake {}'s claim", player.getName().getString(), e);
            result(player, false, "The claim couldn't be staked.");
            return;
        }
        if (!result.successful()) {
            String reason = reason(result);
            final Claim other = result.getResultType() == ClaimResultType.OVERLAPPING_CLAIM ? result.getClaim() : null;
            if (other != null && !other.isWilderness()) {
                final Vector3i lesser = other.getLesserBoundaryCorner();
                final Vector3i greater = other.getGreaterBoundaryCorner();
                reason += " (" + (other.getOwnerName() == null ? "a claim" : other.getOwnerName() + "'s claim") + " from " + lesser.getX() + ", "
                    + lesser.getZ() + " to " + greater.getX() + ", " + greater.getZ() + ")";
                Almura.LOGGER.info("{}'s claim {},{} to {},{} overlaps claim {} ({} {},{},{} to {},{},{})", player.getName().getString(), minX,
                    minZ, maxX, maxZ, other.getUniqueId(), other.getType().getName(), lesser.getX(), lesser.getY(), lesser.getZ(),
                    greater.getX(), greater.getY(), greater.getZ());
                GriefDefenderClaims.showVisuals(player, other);
            }
            result(player, false, reason);
            open(player);
            return;
        }
        final Claim claim = result.getClaim();
        final String name = message.name().strip();
        if (claim != null && !name.isEmpty()) {
            claim.getData().setDisplayName(Component.text(name.length() > MAX_NAME ? name.substring(0, MAX_NAME) : name));
            claim.getData().save();
        }
        GriefDefenderClaims.claimsChanged();
        if (claim != null) {
            GriefDefenderClaims.showVisuals(player, claim);
        }
        result(player, true, "Claim staked!");
    }

    private static void result(final ServerPlayer player, final boolean success, final String message) {
        PacketDistributor.sendToPlayer(player, new ClientboundBuilderResult(success, message));
        ServerNotifications.sendPopup(player, ServerClaims.TITLE, message, 5);
    }

    static String reason(final ClaimResult result) {
        final ClaimResultType type = result.getResultType();
        final String text = switch (type) {
            case OVERLAPPING_CLAIM, CLAIM_ALREADY_EXISTS -> "That overlaps another claim.";
            case NOT_ENOUGH_FUNDS, ECONOMY_NOT_ENOUGH_FUNDS -> "You can't afford that claim.";
            case INSUFFICIENT_CLAIM_BLOCKS, EXCEEDS_MAX_CLAIMABLE_BLOCKS -> "You don't have enough claim blocks for that claim.";
            case EXCEEDS_MAX_CLAIM_LIMIT -> "You already have as many claims of that kind as you may.";
            case BELOW_MIN_SIZE_X, BELOW_MIN_SIZE_Y, BELOW_MIN_SIZE_Z -> "That claim is too small.";
            case EXCEEDS_MAX_SIZE_X, EXCEEDS_MAX_SIZE_Y, EXCEEDS_MAX_SIZE_Z -> "That claim is too large.";
            case BELOW_MIN_LEVEL, ABOVE_MAX_LEVEL -> "That claim is outside the heights you may claim.";
            case OUTSIDE_WORLD_BORDER -> "That claim reaches past the world border.";
            case CLAIMS_DISABLED -> "Claims are turned off in this world.";
            case ECONOMY_ACCOUNT_NOT_FOUND, ECONOMY_WITHDRAW_FAIL -> "The economy couldn't take payment for that claim.";
            case CLAIM_EVENT_CANCELLED -> "That claim isn't allowed here.";
            default -> "The claim couldn't be staked.";
        };
        // GriefDefender's own message says more (how much it costs, how many blocks are missing)
        final String detail = result.getMessage().map(GriefDefenderClaimBuilder::plain).orElse("").strip();
        return detail.isEmpty() ? text : text + " " + detail;
    }

    private static String plain(final Component component) {
        final StringBuilder text = new StringBuilder();
        append(component, text);
        return text.toString();
    }

    private static void append(final Component component, final StringBuilder text) {
        if (component instanceof final TextComponent literal) {
            text.append(literal.content());
        }
        for (final Component child : component.children()) {
            append(child, text);
        }
    }
}
