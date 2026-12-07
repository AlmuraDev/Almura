/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim;

import com.almuradev.almura.Almura;
import com.almuradev.almura.feature.claim.network.ClaimBufs;
import com.almuradev.almura.feature.claim.network.ClientboundClaimBuilderPacket;
import com.almuradev.almura.feature.claim.network.ClientboundClaimBuilderResultPacket;
import com.almuradev.almura.feature.claim.network.ClientboundClaimVisualPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimStakePacket;
import com.almuradev.almura.feature.notification.ServerNotificationManager;
import com.almuradev.almura.shared.network.NetworkConfig;
import com.griefdefender.api.Core;
import com.griefdefender.api.GriefDefender;
import com.griefdefender.api.claim.Claim;
import com.griefdefender.api.claim.ClaimResult;
import com.griefdefender.api.claim.ClaimBlockSystem;
import com.griefdefender.api.claim.ClaimResultType;
import com.griefdefender.api.claim.ClaimType;
import com.griefdefender.api.claim.ClaimTypes;
import com.griefdefender.api.data.PlayerData;
import com.griefdefender.lib.kyori.adventure.text.Component;
import com.griefdefender.lib.kyori.adventure.text.TextComponent;
import org.slf4j.Logger;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.entity.living.player.Player;
import org.spongepowered.api.network.ChannelBinding;
import org.spongepowered.api.network.ChannelId;
import org.spongepowered.api.service.economy.EconomyService;
import org.spongepowered.api.service.economy.account.UniqueAccount;
import org.spongepowered.api.text.Text;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.inject.Singleton;

/**
 * The Claim Builder ("Stake your Claim") on the server: what the window needs to check a claim as the player shapes it, and the claim it
 * stakes, made through GriefDefender's claim builder with its usual checks (size, claim limit, overlap, funds or claim blocks), so a claim
 * costs what one made with the claim tool would. Only bound when GriefDefender is installed.
 * <p>
 * Permissions: basic claims need GriefDefender's {@code griefdefender.user.claim.create.basic}, town claims
 * {@code griefdefender.user.claim.create.town}; administrators ({@code griefdefender.admin.*}) also stake admin and 3D claims, without
 * GriefDefender's limits or cost. When GriefDefender counts claim blocks by volume ({@code claim-block-system: VOLUME}) every claim is
 * staked 3D, so a claim is charged for the height it covers rather than the whole world's.
 */
@Singleton
public final class ServerClaimBuilder {

    private static final String CREATE_BASIC = "griefdefender.user.claim.create.basic";
    private static final String CREATE_TOWN = "griefdefender.user.claim.create.town";
    // How far around the player the window is told about other claims, in blocks
    private static final int NEARBY = 768;
    private static final int MAX_NAME = 64;
    // A 1.12 world's height
    static final int WORLD_MIN_Y = 0, WORLD_MAX_Y = 255;

    private final ChannelBinding.IndexedMessageChannel network;
    private final ServerNotificationManager notifications;
    private final ServerClaimManager claims;
    private final Logger logger;

    @Inject
    public ServerClaimBuilder(@ChannelId(NetworkConfig.CHANNEL) final ChannelBinding.IndexedMessageChannel network,
        final ServerNotificationManager notifications, final ServerClaimManager claims, final Logger logger) {
        this.network = network;
        this.notifications = notifications;
        this.claims = claims;
        this.logger = logger;
    }

    @Nullable
    static Claim claimOf(final Player player) {
        final com.griefdefender.api.claim.ClaimManager manager = GriefDefender.getCore().getClaimManager(player.getWorld().getUniqueId());
        return manager == null ? null : manager.getClaimAt(player.getLocation().getBlockX(), player.getLocation().getBlockY(),
            player.getLocation().getBlockZ());
    }

    static boolean admin(final Player player) {
        return player.hasPermission(ServerClaimManager.adminPermission);
    }

    void popup(final Player player, final String message, final int seconds) {
        this.notifications.sendPopupNotification(player, ServerClaimManager.notificationTitle, Text.of(message), seconds);
    }

    /**
     * Opens the Claim Builder for a player in the wilderness.
     */
    public void open(final Player player) {
        final Claim here = claimOf(player);
        if (here == null) {
            this.popup(player, "There are no claims in this world.", 3);
            return;
        }
        if (!here.isWilderness()) {
            this.popup(player, "Step out of this claim to stake a new one.", 4);
            return;
        }
        final List<ClaimType> types = types(player);
        if (types.isEmpty()) {
            this.popup(player, "You don't have permission to stake claims.", 4);
            return;
        }
        this.network.sendTo(player, new ClientboundClaimBuilderPacket(this.builder(player, here.getWorldUniqueId(), types)));
    }

    private static List<ClaimType> types(final Player player) {
        final boolean admin = admin(player);
        final List<ClaimType> types = new ArrayList<>();
        if (admin || player.hasPermission(CREATE_BASIC)) {
            types.add(ClaimTypes.BASIC);
        }
        if (admin || player.hasPermission(CREATE_TOWN)) {
            types.add(ClaimTypes.TOWN);
        }
        if (admin) {
            types.add(ClaimTypes.ADMIN);
        }
        return types;
    }

    private ClaimBufs.BuilderData builder(final Player player, final UUID world, final List<ClaimType> types) {
        final Core core = GriefDefender.getCore();
        final PlayerData data = core.getPlayerData(world, player.getUniqueId());
        final List<ClaimBufs.TypeLimits> limits = new ArrayList<>();
        for (final ClaimType type : types) {
            if (type == ClaimTypes.ADMIN || data == null) {
                limits.add(type == ClaimTypes.ADMIN ? ClaimBufs.TypeLimits.free() : new ClaimBufs.TypeLimits(kind(type), 0, 0, 0, 0, 0, 0, 0, 0,
                    0, 0));
                continue;
            }
            int used = 0;
            for (final Claim claim : data.getClaims()) {
                if (type.equals(claim.getType())) {
                    used++;
                }
            }
            limits.add(new ClaimBufs.TypeLimits(kind(type), data.getMinClaimX(type), data.getMinClaimY(type), data.getMinClaimZ(type),
                data.getMaxClaimX(type), data.getMaxClaimY(type), data.getMaxClaimZ(type), used, data.getCreateClaimLimit(type),
                data.getEconomyClaimBlockCost(), data.getTaxRate(type)));
        }
        final int px = player.getLocation().getBlockX(), pz = player.getLocation().getBlockZ();
        return new ClaimBufs.BuilderData(core.isEconomyModeEnabled(), volume(core), balance(player),
            data == null ? 0 : data.getRemainingClaimBlocks(),
            WORLD_MIN_Y, WORLD_MAX_Y, gap(this.logger), limits, nearby(world, px, pz, NEARBY, null));
    }

    /**
     * Whether GriefDefender counts a claim's blocks by its volume ({@code claim-block-system: VOLUME}) rather than its area.
     */
    static boolean volume(final Core core) {
        return core.getClaimBlockSystem() == ClaimBlockSystem.VOLUME;
    }

    private static byte kind(final ClaimType type) {
        return type == ClaimTypes.TOWN ? ClientboundClaimVisualPacket.TOWN : type == ClaimTypes.ADMIN ? ClientboundClaimVisualPacket.ADMIN
            : ClientboundClaimVisualPacket.BASIC;
    }

    /**
     * The claims of a world within {@code reach} blocks of a point, but {@code except}.
     */
    static List<ClientboundClaimVisualPacket.Box> nearby(final UUID world, final int x, final int z, final int reach,
        @Nullable final UUID except) {
        final List<ClientboundClaimVisualPacket.Box> nearby = new ArrayList<>();
        final com.griefdefender.api.claim.ClaimManager manager = GriefDefender.getCore().getClaimManager(world);
        if (manager == null) {
            return nearby;
        }
        for (final Claim claim : manager.getWorldClaims()) {
            if (claim.isWilderness() || claim.getUniqueId().equals(except)) {
                continue;
            }
            final ClientboundClaimVisualPacket.Box box = ServerClaimManager.visualBox(claim);
            if (box.maxX >= x - reach && box.minX <= x + reach && box.maxZ >= z - reach && box.minZ <= z + reach) {
                nearby.add(box);
            }
        }
        return nearby;
    }

    /**
     * GriefDefender's {@code unclaimable-block-radius}: how far from another player's claim a new one must stay. Not in its API, so read
     * from its global config.
     */
    static int gap(final Logger logger) {
        for (final String name : new String[] {"global.conf", "global.yml"}) {
            final Path file = Paths.get("config", "griefdefender", name);
            if (Files.notExists(file)) {
                continue;
            }
            try {
                for (final String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    final String setting = line.trim();
                    if (setting.startsWith("unclaimable-block-radius")) {
                        final String value = setting.substring("unclaimable-block-radius".length()).replaceAll("^[\\s\"=:]+", "").trim();
                        return Math.max(0, Integer.parseInt(value.replaceAll("[^0-9-].*$", "")));
                    }
                }
            } catch (final IOException | NumberFormatException e) {
                logger.warn("Unable to read GriefDefender's unclaimable-block-radius from " + file, e);
            }
        }
        return 0;
    }

    /**
     * @return the player's balance, negative when there's no economy
     */
    static double balance(final Player player) {
        final EconomyService service = Sponge.getServiceManager().provide(EconomyService.class).orElse(null);
        if (service == null) {
            return -1;
        }
        final UniqueAccount account = service.getOrCreateAccount(player.getUniqueId()).orElse(null);
        return account == null ? -1 : account.getBalance(service.getDefaultCurrency()).doubleValue();
    }

    /**
     * Stakes the claim the window sent, checking everything again: the player may have moved, spent their money or lost a permission since
     * the window opened.
     */
    public void stake(final Player player, final ServerboundClaimStakePacket message) {
        if (!player.hasPermission(Almura.ID + ".claim.base")) {
            this.result(player, false, "Insufficient Permissions to stake a claim!");
            return;
        }
        final Claim here = claimOf(player);
        if (here == null) {
            this.result(player, false, "There are no claims in this world.");
            return;
        }
        final ClaimType type = message.kind == ClientboundClaimVisualPacket.TOWN ? ClaimTypes.TOWN
            : message.kind == ClientboundClaimVisualPacket.ADMIN ? ClaimTypes.ADMIN : ClaimTypes.BASIC;
        if (!types(player).contains(type)) {
            this.result(player, false, "You don't have permission to stake that kind of claim.");
            return;
        }
        final boolean admin = admin(player);
        final boolean cuboid = volume(GriefDefender.getCore()) || (message.cuboid && admin);
        final int minY = cuboid ? Math.max(WORLD_MIN_Y, Math.min(message.minY, message.maxY)) : WORLD_MIN_Y;
        final int maxY = cuboid ? Math.min(WORLD_MAX_Y, Math.max(message.minY, message.maxY)) : WORLD_MAX_Y;
        final int minX = Math.min(message.minX, message.maxX), maxX = Math.max(message.minX, message.maxX);
        final int minZ = Math.min(message.minZ, message.maxZ), maxZ = Math.max(message.minZ, message.maxZ);
        final boolean free = type == ClaimTypes.ADMIN;
        final ClaimResult result;
        try {
            final Claim.Builder builder = Claim.builder()
                .world(here.getWorldUniqueId())
                // GriefDefender takes each axis as a pair: x1, x2, y1, y2, z1, z2
                .bounds(minX, maxX, minY, maxY, minZ, maxZ)
                .cuboid(cuboid)
                .type(type)
                .requireClaimBlocks(!free)
                .sizeRestrictions(!admin)
                .levelRestrictions(!admin)
                .createLimitRestrictions(!admin);
            if (type != ClaimTypes.ADMIN) {
                builder.owner(player.getUniqueId());
            }
            source(builder, player);
            result = builder.build();
        } catch (final RuntimeException e) {
            this.logger.error("GriefDefender couldn't stake " + player.getName() + "'s claim", e);
            this.result(player, false, "The claim couldn't be staked.");
            return;
        }
        if (!result.successful()) {
            String reason = reason(result);
            final Claim other = result.getResultType() == ClaimResultType.OVERLAPPING_CLAIM ? result.getClaim() : null;
            if (other != null && !other.isWilderness()) {
                final ClientboundClaimVisualPacket.Box box = ServerClaimManager.visualBox(other);
                reason += " (" + (other.getOwnerName() == null ? "a claim" : other.getOwnerName() + "'s claim") + " from " + box.minX + ", "
                    + box.minZ + " to " + box.maxX + ", " + box.maxZ + ")";
                this.claims.showVisuals(player, other);
            }
            this.result(player, false, reason);
            this.open(player);
            return;
        }
        final Claim claim = result.getClaim();
        final String name = message.name.trim();
        if (claim != null && !name.isEmpty()) {
            claim.getData().setDisplayName(Component.text(name.length() > MAX_NAME ? name.substring(0, MAX_NAME) : name));
            claim.getData().save();
        }
        if (claim != null) {
            this.claims.showVisuals(player, claim);
        }
        this.result(player, true, "Claim staked!");
    }

    /**
     * Charges the player as the claim tool would: GriefDefender's builder takes the player making the claim as its source when its API has
     * the method (newer than the one Almura compiles against).
     */
    private static void source(final Claim.Builder builder, final Player player) {
        for (final Method method : builder.getClass().getMethods()) {
            if (method.getName().equals("source") && method.getParameterCount() == 1 && method.getParameterTypes()[0].isInstance(player)) {
                try {
                    method.invoke(builder, player);
                } catch (final ReflectiveOperationException ignored) {
                    // Made without a source, as the API does
                }
                return;
            }
        }
    }

    private void result(final Player player, final boolean success, final String message) {
        this.network.sendTo(player, new ClientboundClaimBuilderResultPacket(success, message));
        this.popup(player, message, 5);
    }

    static String reason(final ClaimResult result) {
        final String text;
        switch (result.getResultType()) {
            case OVERLAPPING_CLAIM:
            case CLAIM_ALREADY_EXISTS:
                text = "That overlaps another claim.";
                break;
            case NOT_ENOUGH_FUNDS:
            case ECONOMY_NOT_ENOUGH_FUNDS:
                text = "You can't afford that claim.";
                break;
            case INSUFFICIENT_CLAIM_BLOCKS:
            case EXCEEDS_MAX_CLAIMABLE_BLOCKS:
                text = "You don't have enough claim blocks for that claim.";
                break;
            case EXCEEDS_MAX_CLAIM_LIMIT:
                text = "You already have as many claims of that kind as you may.";
                break;
            case BELOW_MIN_SIZE_X:
            case BELOW_MIN_SIZE_Y:
            case BELOW_MIN_SIZE_Z:
                text = "That claim is too small.";
                break;
            case EXCEEDS_MAX_SIZE_X:
            case EXCEEDS_MAX_SIZE_Y:
            case EXCEEDS_MAX_SIZE_Z:
                text = "That claim is too large.";
                break;
            case BELOW_MIN_LEVEL:
            case ABOVE_MAX_LEVEL:
                text = "That claim is outside the heights you may claim.";
                break;
            case OUTSIDE_WORLD_BORDER:
                text = "That claim reaches past the world border.";
                break;
            case CLAIMS_DISABLED:
                text = "Claims are turned off in this world.";
                break;
            case ECONOMY_ACCOUNT_NOT_FOUND:
            case ECONOMY_WITHDRAW_FAIL:
                text = "The economy couldn't take payment for that claim.";
                break;
            case CLAIM_EVENT_CANCELLED:
                text = "That claim isn't allowed here.";
                break;
            default:
                text = "The claim couldn't be staked.";
        }
        // GriefDefender's own message says more (how much it costs, how many blocks are missing)
        final String detail = result.getMessage().map(ServerClaimBuilder::plain).orElse("").trim();
        return detail.isEmpty() ? text : text + " " + detail;
    }

    private static String plain(final Component component) {
        final StringBuilder text = new StringBuilder();
        append(component, text);
        return text.toString();
    }

    private static void append(final Component component, final StringBuilder text) {
        if (component instanceof TextComponent) {
            text.append(((TextComponent) component).content());
        }
        for (final Component child : component.children()) {
            append(child, text);
        }
    }
}
