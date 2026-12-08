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
import com.almuradev.almura.feature.economy.EconomyAccounts;
import com.almuradev.almura.feature.economy.server.SpongeEconomy;
import com.almuradev.almura.feature.claim.ClaimFlag;
import com.almuradev.almura.feature.claim.network.ClaimMessages.Box;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundData;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundOpen;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundVisuals;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundAction;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundSave;
import com.almuradev.almura.feature.notification.server.ServerNotifications;
import com.griefdefender.api.Core;
import com.griefdefender.api.GriefDefender;
import com.griefdefender.api.Tristate;
import com.griefdefender.api.claim.Claim;
import com.griefdefender.api.claim.TrustTypes;
import com.griefdefender.api.data.ClaimData;
import com.griefdefender.api.data.EconomyData;
import com.griefdefender.api.claim.ClaimResult;
import com.griefdefender.api.claim.ClaimType;
import com.griefdefender.api.claim.ClaimTypes;
import com.griefdefender.api.data.PlayerData;
import com.griefdefender.api.event.ChangeClaimEvent;
import com.griefdefender.api.event.ClaimEvent;
import com.griefdefender.api.event.CreateClaimEvent;
import com.griefdefender.api.event.RemoveClaimEvent;
import com.griefdefender.api.event.SaveClaimEvent;
import com.griefdefender.api.event.TaxClaimEvent;
import com.griefdefender.api.event.TransferClaimEvent;
import com.griefdefender.api.permission.Context;
import com.griefdefender.api.permission.ContextKeys;
import com.griefdefender.api.permission.PermissionResult;
import com.griefdefender.api.permission.flag.Flag;
import com.griefdefender.api.permission.flag.Flags;
import com.griefdefender.lib.flowpowered.math.vector.Vector3i;
import com.griefdefender.lib.kyori.adventure.text.Component;
import com.griefdefender.lib.kyori.adventure.text.TextComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.UsernameCache;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Almura's side of GriefDefender, as 3.5's {@code ServerClaimManager}: the claim each player stands in (for the HUD and the Claim Manager),
 * the window's changes, claim outlines, the Flags section's protections and "Kill monsters in claim". Only loaded (through
 * {@link ServerClaims}) when GriefDefender is installed.
 */
final class GriefDefenderClaims {

    static final String ADMIN_PERMISSION = "griefdefender.admin.*";
    // 3.5 showed the wilderness of its protected worlds by this name
    private static final String PROTECTED_AREA = "Server Protected Area";
    private static final Set<String> PROTECTED_WORLDS = Set.of("terraincontrol:asgard", "terraincontrol:orilla");
    private static final DateTimeFormatter CREATED = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    // The claim each player was last sent (its id; a fixed key for no claim), so data is only sent when it changes
    private static final Map<UUID, Object> shown = new HashMap<>();
    private static final Object NO_CLAIM = new Object();
    // Something changed claims (a GriefDefender event, its defaults): everyone is sent their claim again
    private static final DecimalFormat MONEY = new DecimalFormat("###,###,##0.00");
    private static volatile boolean dirty;
    // The claim (top level) each player has Toggle Visuals on for, and claims whose outlines are to be sent again
    private static final Map<UUID, UUID> visualClaims = new HashMap<>();
    private static final Set<UUID> staleVisuals = ConcurrentHashMap.newKeySet();
    // Claims with "Kill monsters in claim" on, by GriefDefender's world id; saved as "world|claim" lines
    private static final Map<UUID, Set<UUID>> killMonsterClaims = new HashMap<>();
    private static @Nullable Map<ClaimFlag, List<FlagRule>> flagRules;
    private static boolean started;

    private GriefDefenderClaims() {
    }

    // ---- Lifecycle

    static void start() {
        if (started) {
            return;
        }
        started = true;
        final var bus = GriefDefender.getEventManager().getBus();
        bus.subscribe(ChangeClaimEvent.class, GriefDefenderClaims::changed);
        bus.subscribe(CreateClaimEvent.class, GriefDefenderClaims::changed);
        bus.subscribe(RemoveClaimEvent.class, GriefDefenderClaims::changed);
        bus.subscribe(SaveClaimEvent.class, GriefDefenderClaims::changed);
        bus.subscribe(TaxClaimEvent.class, GriefDefenderClaims::changed);
        bus.subscribe(TransferClaimEvent.class, GriefDefenderClaims::changed);
        loadKillMonsters();
    }

    static void stop() {
        shown.clear();
        visualClaims.clear();
        staleVisuals.clear();
        killMonsterClaims.clear();
    }

    /**
     * GriefDefender fires its claim events before applying the change, so what changed is looked at again on a later tick.
     */
    private static void changed(final ClaimEvent event) {
        for (final Claim claim : event.getClaims()) {
            staleVisuals.add(top(claim).getUniqueId());
        }
        dirty = true;
    }

    /**
     * GriefDefender's defaults changed (its LuckPerms group): flags may resolve differently everywhere.
     */
    static void defaultsChanged() {
        dirty = true;
    }

    /**
     * Claims changed outside GriefDefender's events (the Claim Builder staked one): everyone is sent their claim again.
     */
    static void claimsChanged() {
        dirty = true;
    }

    static void forget(final ServerPlayer player) {
        shown.remove(player.getUUID());
        visualClaims.remove(player.getUUID());
    }

    // ---- Lookups

    static @Nullable Claim claimAt(final ServerLevel level, final BlockPos pos) {
        final Core core = GriefDefender.getCore();
        if (core == null) {
            return null;
        }
        final UUID world = core.getWorldUniqueId(level);
        // Null in a world GriefDefender has claims turned off for
        return world == null ? null : core.getClaimAt(world, pos.getX(), pos.getY(), pos.getZ());
    }

    static Object idAt(final ServerLevel level, final BlockPos pos) {
        final Claim claim = claimAt(level, pos);
        return claim == null ? Boolean.TRUE : claim.getUniqueId();
    }

    static @Nullable Claim claimOf(final ServerPlayer player) {
        return claimAt(player.level(), player.blockPosition());
    }

    static Claim top(final Claim claim) {
        Claim top = claim;
        while (top.isSubdivision() && top.getParent() != null) {
            top = top.getParent();
        }
        return top;
    }

    // ---- What players are sent

    /**
     * Every few ticks: players are sent the claim they stand in when it's another than they were last sent, or claims changed; outlines of
     * changed claims are sent again.
     */
    static void tick(final MinecraftServer server) {
        final boolean all = dirty;
        dirty = false;
        for (final ServerPlayer player : server.getPlayerList().getPlayers()) {
            final Claim claim = claimOf(player);
            final Object key = claim == null ? NO_CLAIM : claim.getUniqueId();
            if (all || !key.equals(shown.get(player.getUUID()))) {
                shown.put(player.getUUID(), key);
                PacketDistributor.sendToPlayer(player, data(player, claim));
            }
        }
        if (!staleVisuals.isEmpty()) {
            final Set<UUID> stale = new HashSet<>(staleVisuals);
            staleVisuals.removeAll(stale);
            for (final Map.Entry<UUID, UUID> entry : new ArrayList<>(visualClaims.entrySet())) {
                if (!stale.contains(entry.getValue())) {
                    continue;
                }
                final ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
                final Claim current = GriefDefender.getCore().getClaim(entry.getValue());
                if (player == null || current == null) {
                    visualClaims.remove(entry.getKey());
                    if (player != null) {
                        sendVisuals(player, null);
                    }
                } else {
                    sendVisuals(player, current);
                }
            }
        }
    }

    private static void resend(final ServerPlayer player) {
        final Claim claim = claimOf(player);
        shown.put(player.getUUID(), claim == null ? NO_CLAIM : claim.getUniqueId());
        PacketDistributor.sendToPlayer(player, data(player, claim));
    }

    /**
     * The claim as 3.5's claim data packet had it.
     */
    private static ClientboundData data(final ServerPlayer player, final @Nullable Claim claim) {
        if (claim == null) {
            return ClientboundData.EMPTY;
        }
        try {
            final boolean wilderness = claim.isWilderness();
            final int kind = wilderness ? ClientboundData.WILDERNESS
                : claim.isSubdivision() ? ClientboundData.SUBDIVISION
                : claim.isBasicClaim() ? ClientboundData.BASIC
                : claim.isAdminClaim() ? ClientboundData.ADMIN
                : claim.isTown() ? ClientboundData.TOWN
                : ClientboundData.OTHER;
            String name = claim.getDisplayName() == null ? "" : claim.getDisplayName().strip();
            if (wilderness && PROTECTED_WORLDS.contains(player.level().dimension().identifier().toString())) {
                name = PROTECTED_AREA;
            }
            final ClaimData data = claim.getData();
            final EconomyData economy = claim.getEconomyData();
            final PlayerData owner = wilderness || claim.getOwnerUniqueId() == null ? null
                : GriefDefender.getCore().getPlayerData(claim.getWorldUniqueId(), claim.getOwnerUniqueId());
            // GriefDefender's daily tax skips admin claims (only the claims inside them are taxed) and subdivisions (their claim is)
            final double taxRate = owner == null || !isTaxed(claim) ? 0 : owner.getTaxRate(claim.getType());
            return new ClientboundData(kind, name,
                ownerName(claim),
                data == null ? "" : text(data.getGreeting()),
                data == null ? "" : text(data.getFarewell()),
                data == null || data.getDateCreated() == null ? "" : CREATED.format(data.getDateCreated()),
                claim.getType() == null ? "" : claim.getType().getName(),
                wilderness ? 0 : claim.getClaimBlocks(),
                economy != null && economy.isForSale(),
                economy == null ? 0 : economy.getSalePrice(),
                data == null || data.allowDenyMessages(),
                taxRate,
                wilderness ? 0 : claim.getClaimBlocks() * taxRate,
                owner == null ? 0 : owner.getEconomyClaimBlockCost(),
                economy == null ? 0 : economy.getTaxBalance(),
                wilderness ? 0 : flags(claim),
                !wilderness && killMonsters(claim),
                GriefDefender.getCore().isEconomyModeEnabled() ? abandonRefund(claim) : ClientboundData.NO_ECONOMY);
        } catch (final RuntimeException e) {
            Almura.LOGGER.warn("Unable to read GriefDefender claim {}", claim.getUniqueId(), e);
            return ClientboundData.EMPTY;
        }
    }

    private static String text(final Optional<Component> component) {
        if (component.isEmpty()) {
            return "";
        }
        final StringBuilder text = new StringBuilder();
        append(component.get(), text);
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

    // ---- The window

    static void open(final ServerPlayer player) {
        final Claim claim = claimOf(player);
        if (claim == null) {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "There are no claims in this world.", 3);
            return;
        }
        // In the wilderness the window offers the Claim Builder
        final boolean admin = RuntimePermissions.has(player, ADMIN_PERMISSION);
        resend(player);
        PacketDistributor.sendToPlayer(player, new ClientboundOpen(isOwner(player, claim), claim.isUserTrusted(player.getUUID(),
            TrustTypes.MANAGER), admin));
    }

    /**
     * The claim owner's name. GriefDefender names an owner LuckPerms hasn't loaded (one who isn't online) by their UUID, so that falls
     * back to NeoForge's username cache.
     */
    static String ownerName(final Claim claim) {
        final String name = Objects.requireNonNullElse(claim.getOwnerName(), "");
        final UUID owner = claim.getOwnerUniqueId();
        if (owner != null && name.equalsIgnoreCase(owner.toString())) {
            final String known = UsernameCache.getLastKnownUsername(owner);
            if (known != null) {
                return known;
            }
        }
        return name;
    }

    static boolean isOwner(final ServerPlayer player, final Claim claim) {
        return player.getUUID().equals(claim.getOwnerUniqueId());
    }

    /**
     * The claim the player stands in, if they may change it (its owner or a GriefDefender administrator); otherwise they're told why.
     */
    private static @Nullable Claim changeable(final ServerPlayer player) {
        final Claim claim = claimOf(player);
        if (claim == null || claim.isWilderness()) {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "Unable to lookup Claim, changes not saved!", 5);
            return null;
        }
        if (!isOwner(player, claim) && !RuntimePermissions.has(player, ADMIN_PERMISSION)) {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "Insufficient Permissions!", 5);
            return null;
        }
        return claim;
    }

    static void save(final ServerPlayer player, final ServerboundSave message) {
        final Claim claim = changeable(player);
        if (claim == null) {
            return;
        }
        claim.getData().setDisplayName(Component.text(message.name().strip()));
        claim.getData().setGreeting(Component.text(message.greeting().strip()));
        claim.getData().setFarewell(Component.text(message.farewell().strip()));
        claim.getData().save();
        dirty = true;
        ServerNotifications.sendPopup(player, ServerClaims.TITLE, "Changes Saved!", 5);
    }

    static void action(final ServerPlayer player, final ServerboundAction message) {
        if (message.action() == ServerboundAction.VISUALS) {
            toggleVisuals(player, message.value());
            return;
        }
        if (message.action() == ServerboundAction.BUILDER) {
            GriefDefenderClaimBuilder.open(player);
            return;
        }
        if (message.action() == ServerboundAction.RESIZE_INFO) {
            GriefDefenderClaimEditor.sendResize(player);
            return;
        }
        if (message.action() == ServerboundAction.TRUST_INFO) {
            GriefDefenderClaimEditor.sendTrust(player);
            return;
        }
        if (message.action() == ServerboundAction.CHANGE_TYPE) {
            changeType(player, message.option());
            return;
        }
        final Claim claim = changeable(player);
        if (claim == null) {
            return;
        }
        switch (message.action()) {
            case ServerboundAction.FOR_SALE -> {
                final double price = Math.max(0, message.price());
                claim.getEconomyData().setForSale(message.value());
                claim.getEconomyData().setSalePrice(price);
                claim.getData().save();
                ServerNotifications.sendPopup(player, ServerClaims.TITLE, message.value() ? "Claim Listed For Sale!" : "Claim Delisted!", 5);
            }
            case ServerboundAction.SET_SPAWN -> {
                claim.getData().setSpawnPos(player.getBlockX(), player.getBlockY(), player.getBlockZ());
                claim.getData().save();
                ServerNotifications.sendPopup(player, ServerClaims.TITLE, "Spawn point set!", 5);
            }
            case ServerboundAction.ABANDON -> {
                final UUID world = claim.getWorldUniqueId();
                final UUID id = claim.getUniqueId();
                // GriefDefender's API leaves out what its own abandon command pays back, so it's paid here
                final double refund = GriefDefender.getCore().isEconomyModeEnabled() ? abandonRefund(claim) : 0;
                final UUID owner = claim.getOwnerUniqueId();
                claim.getClaimManager().deleteClaim(claim);
                if (GriefDefender.getCore().getClaimManager(world).getClaimByUUID(id) == null) {
                    setKillMonsters(world, id, false);
                    final boolean paid = refund > 0 && owner != null && payBack(owner, refund);
                    ServerNotifications.sendPopup(player, ServerClaims.TITLE, paid ? "Claim Abandoned! $" + MONEY.format(refund) + " returned."
                        : "Claim Abandoned!", 5);
                } else {
                    ServerNotifications.sendPopup(player, ServerClaims.TITLE, "The claim could not be abandoned.", 5);
                }
            }
            case ServerboundAction.DENY_MESSAGES -> {
                claim.getData().setDenyMessages(message.value());
                claim.getData().save();
                ServerNotifications.sendPopup(player, ServerClaims.TITLE, message.value() ? "Deny Messages Enabled!" : "Deny Messages Disabled!", 5);
            }
            case ServerboundAction.FLAG -> setFlag(player, claim, message.option(), message.value());
            default -> {
                return;
            }
        }
        dirty = true;
    }

    /**
     * Whether GriefDefender taxes the claim itself: its daily tax skips admin claims (only the claims inside them are taxed), subdivisions
     * (their claim is) and the wilderness.
     */
    static boolean isTaxed(final Claim claim) {
        return !claim.isAdminClaim() && !claim.isSubdivision() && !claim.isWilderness();
    }

    /**
     * What GriefDefender's abandon command pays back for a claim in economy mode: the owner's {@code abandon-return-ratio} of what its
     * blocks cost them. Admin claims, subdivisions and claims that don't take claim blocks return nothing.
     */
    static double abandonRefund(final Claim claim) {
        if (claim.isWilderness() || claim.isAdminClaim() || claim.isSubdivision() || claim.getOwnerUniqueId() == null
            || !requiresClaimBlocks(claim)) {
            return 0;
        }
        final PlayerData owner = GriefDefender.getCore().getPlayerData(claim.getWorldUniqueId(), claim.getOwnerUniqueId());
        if (owner == null) {
            return 0;
        }
        final double refund = owner.getAbandonedReturnRatio(claim.getType()) * claim.getClaimBlocks() * owner.getEconomyClaimBlockCost();
        return Math.max(0, Math.round(refund * 100) / 100.0);
    }

    // GriefDefender's API has no getter for it; a claim is taken to need claim blocks when it can't be read
    private static boolean requiresClaimBlocks(final Claim claim) {
        try {
            final Object data = claim.getData();
            return !(data.getClass().getMethod("requiresClaimBlocks").invoke(data) instanceof final Boolean requires) || requires;
        } catch (final ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    private static boolean payBack(final UUID owner, final double amount) {
        final EconomyAccounts accounts = SpongeEconomy.accounts();
        if (accounts != null && accounts.deposit(EconomyAccounts.Account.player(owner), BigDecimal.valueOf(amount))) {
            return true;
        }
        Almura.LOGGER.error("Couldn't pay {} back {} for their abandoned claim", owner, amount);
        return false;
    }

    /**
     * Changes the type of the claim the administrator stands in (not a subdivision's). An admin claim has no player owner, so the
     * administrator who changes one to another type becomes its owner.
     */
    private static void changeType(final ServerPlayer player, final String typeName) {
        if (!RuntimePermissions.has(player, ADMIN_PERMISSION)) {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "Only GriefDefender administrators can change a claim's type.", 5);
            return;
        }
        final Claim here = claimOf(player);
        if (here == null || here.isWilderness()) {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "There is no claim here.", 5);
            return;
        }
        if (here.isSubdivision()) {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "A subdivision's type can't be changed.", 5);
            return;
        }
        final ClaimType type = switch (typeName.toLowerCase(java.util.Locale.ROOT)) {
            case "basic" -> ClaimTypes.BASIC;
            case "town" -> ClaimTypes.TOWN;
            case "admin" -> ClaimTypes.ADMIN;
            default -> null;
        };
        if (type == null) {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "Unknown claim type.", 5);
            return;
        }
        if (type.equals(here.getType())) {
            return;
        }
        final UUID owner = type == ClaimTypes.ADMIN ? null : here.isAdminClaim() ? player.getUUID() : here.getOwnerUniqueId();
        final ClaimResult result = changeType(here, type, owner, player);
        if (!result.successful()) {
            ServerNotifications.sendPopup(player, ServerClaims.TITLE, "Couldn't change the claim's type: "
                + result.getResultType().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' '), 5);
            return;
        }
        Almura.LOGGER.info("{} changed claim {} to type {}", player.getScoreboardName(), here.getUniqueId(), type.getName());
        ServerNotifications.sendPopup(player, ServerClaims.TITLE, "Claim changed to " + (type == ClaimTypes.ADMIN ? "an admin claim"
            : type == ClaimTypes.TOWN ? "a town claim" : "a basic claim") + ".", 5);
        dirty = true;
    }

    /**
     * Changes the type as GriefDefender's own claim menu does, with the player as the source: the API's changeType has none, and
     * GriefDefender then refuses admin claims as if the player weren't an administrator. The API's is used if that method isn't found.
     */
    private static ClaimResult changeType(final Claim claim, final ClaimType type, final @Nullable UUID owner, final ServerPlayer player) {
        try {
            final Object result = claim.getClass().getMethod("changeType", Object.class, ClaimType.class, UUID.class)
                .invoke(claim, player, type, owner);
            if (result instanceof final ClaimResult claimResult) {
                return claimResult;
            }
        } catch (final ReflectiveOperationException | RuntimeException e) {
            Almura.LOGGER.warn("GriefDefender's claim menu method for changing a claim type wasn't usable; admin claims may be refused", e);
        }
        return claim.changeType(type, owner);
    }

    // ---- Outlines

    private static void toggleVisuals(final ServerPlayer player, final boolean value) {
        final Claim claim = claimOf(player);
        if (value && claim != null && !claim.isWilderness()) {
            // The whole claim the player is in, with its subdivisions, even when standing in a subdivision
            final Claim top = top(claim);
            visualClaims.put(player.getUUID(), top.getUniqueId());
            sendVisuals(player, top);
        } else {
            visualClaims.remove(player.getUUID());
            sendVisuals(player, null);
        }
    }

    /**
     * Shows a claim's outline as Toggle Visuals does (the Claim Builder's new claim).
     */
    static void showVisuals(final ServerPlayer player, final Claim claim) {
        final Claim top = top(claim);
        visualClaims.put(player.getUUID(), top.getUniqueId());
        sendVisuals(player, top);
    }

    private static void sendVisuals(final ServerPlayer player, final @Nullable Claim top) {
        final List<Box> boxes = new ArrayList<>();
        if (top != null) {
            boxes.add(box(top));
            for (final Claim child : top.getChildren(true)) {
                boxes.add(box(child));
            }
        }
        PacketDistributor.sendToPlayer(player, new ClientboundVisuals(boxes));
    }

    static Box box(final Claim claim) {
        final int type = claim.isAdminClaim() ? ClientboundData.ADMIN
            : claim.isTown() ? ClientboundData.TOWN
            : claim.isSubdivision() ? ClientboundData.SUBDIVISION
            : ClientboundData.BASIC;
        final Vector3i lesser = claim.getLesserBoundaryCorner();
        final Vector3i greater = claim.getGreaterBoundaryCorner();
        return new Box(type, claim.isCuboid(), lesser.getX(), lesser.getY(), lesser.getZ(), greater.getX(), greater.getY(), greater.getZ());
    }

    // ---- Flags

    /**
     * The GriefDefender flag permissions behind each Flags checkbox, matching GriefDefender's own presets, so "Prevent Monsters" is the same
     * as {@code /cf entity-spawn #monster false}. A checkbox is on when all of its permissions are denied. Built on first use: until
     * GriefDefender has registered its flags, the {@link Flags} constants are placeholders.
     */
    private static Map<ClaimFlag, List<FlagRule>> flagRules() {
        if (flagRules == null) {
            final Map<ClaimFlag, List<FlagRule>> rules = new EnumMap<>(ClaimFlag.class);
            // Spawning, and monsters outside the claim hurting players in it (arrows included)
            rules.put(ClaimFlag.PREVENT_MONSTERS, List.of(
                new FlagRule(Flags.ENTITY_SPAWN, ContextKeys.TARGET, "#monster"),
                new FlagRule(Flags.ENTITY_DAMAGE, ContextKeys.SOURCE, "#monster", ContextKeys.TARGET, "minecraft:player"),
                new FlagRule(Flags.PROJECTILE_IMPACT_ENTITY, ContextKeys.SOURCE, "#monster", ContextKeys.TARGET, "minecraft:player")));
            rules.put(ClaimFlag.PREVENT_PVP, List.of(
                new FlagRule(Flags.ENTITY_DAMAGE, ContextKeys.SOURCE, "minecraft:player", ContextKeys.TARGET, "minecraft:player"),
                new FlagRule(Flags.PROJECTILE_IMPACT_ENTITY, ContextKeys.SOURCE, "minecraft:player", ContextKeys.TARGET, "minecraft:player")));
            // Every explosion, not only the creepers and TNT GriefDefender's presets cover
            rules.put(ClaimFlag.PREVENT_EXPLOSIONS, List.of(new FlagRule(Flags.EXPLOSION_BLOCK)));
            rules.put(ClaimFlag.PREVENT_FIRE_SPREAD, List.of(
                new FlagRule(Flags.BLOCK_SPREAD, ContextKeys.SOURCE, "minecraft:fire"),
                new FlagRule(Flags.BLOCK_SPREAD, ContextKeys.SOURCE, "minecraft:lava")));
            rules.put(ClaimFlag.PREVENT_ENDERMAN_GRIEF, List.of(
                new FlagRule(Flags.BLOCK_BREAK, ContextKeys.SOURCE, "minecraft:enderman"),
                new FlagRule(Flags.BLOCK_PLACE, ContextKeys.SOURCE, "minecraft:enderman")));
            rules.put(ClaimFlag.KEEP_OUT, List.of(new FlagRule(Flags.ENTER_CLAIM, ContextKeys.SOURCE, "minecraft:player")));
            rules.put(ClaimFlag.NO_ITEM_PICKUP, List.of(new FlagRule(Flags.ITEM_PICKUP, ContextKeys.SOURCE, "minecraft:player")));
            rules.put(ClaimFlag.PROTECT_ANIMALS, List.of(
                new FlagRule(Flags.ENTITY_DAMAGE, ContextKeys.SOURCE, "minecraft:player", ContextKeys.TARGET, "#animal")));
            rules.put(ClaimFlag.STOP_LIQUID_FLOW, List.of(new FlagRule(Flags.LIQUID_FLOW)));
            // As GriefDefender's own block-trampling preset
            rules.put(ClaimFlag.STOP_TRAMPLING, List.of(
                new FlagRule(Flags.COLLIDE_BLOCK, ContextKeys.TARGET, "minecraft:farmland"),
                new FlagRule(Flags.COLLIDE_BLOCK, ContextKeys.TARGET, "minecraft:turtle_egg")));
            rules.put(ClaimFlag.STOP_MOB_GRIEF, List.of(
                new FlagRule(Flags.BLOCK_BREAK, ContextKeys.SOURCE, "#monster"),
                new FlagRule(Flags.BLOCK_MODIFY, ContextKeys.SOURCE, "#monster"),
                new FlagRule(Flags.BLOCK_PLACE, ContextKeys.SOURCE, "#monster")));
            flagRules = rules;
        }
        return flagRules;
    }

    private record FlagRule(Flag flag, Set<Context> contexts) {

        // Context key and value pairs, as ContextKeys.SOURCE, "minecraft:enderman"
        FlagRule(final Flag flag, final String... pairs) {
            this(flag, contexts(pairs));
        }

        private static Set<Context> contexts(final String... pairs) {
            final Set<Context> contexts = new HashSet<>();
            for (int i = 0; i < pairs.length; i += 2) {
                contexts.add(new Context(pairs[i], pairs[i + 1]));
            }
            return Set.copyOf(contexts);
        }

        // A fresh copy for every call: GriefDefender adds the claim's (and the game's) contexts to the set it's given
        Set<Context> copy() {
            return new HashSet<>(this.contexts);
        }

        // The claim's own value when it has one, otherwise what GriefDefender's defaults resolve to
        boolean denied(final Claim claim) {
            Tristate value = claim.getFlagPermissionValue(this.flag, this.copy());
            if (value == Tristate.UNDEFINED) {
                value = claim.getActiveFlagPermissionValue(this.flag, GriefDefender.getCore().getDefaultSubject(), this.copy());
            }
            return value == Tristate.FALSE;
        }
    }

    private static int flags(final Claim claim) {
        int flags = 0;
        for (final Map.Entry<ClaimFlag, List<FlagRule>> entry : flagRules().entrySet()) {
            if (entry.getValue().stream().allMatch(rule -> rule.denied(claim))) {
                flags |= entry.getKey().bit();
            }
        }
        return flags;
    }

    private static boolean preventsMonsters(final Claim claim) {
        return flagRules().get(ClaimFlag.PREVENT_MONSTERS).stream().allMatch(rule -> rule.denied(claim));
    }

    private static void setFlag(final ServerPlayer player, final Claim claim, final String option, final boolean value) {
        if (ClaimFlag.KILL_MONSTERS.equals(option)) {
            // A sub-option of Prevent Monsters
            setKillMonsters(claim.getWorldUniqueId(), claim.getUniqueId(), value && preventsMonsters(claim));
            return;
        }
        final ClaimFlag flag;
        try {
            flag = ClaimFlag.valueOf(option);
        } catch (final IllegalArgumentException e) {
            return;
        }
        final List<CompletableFuture<PermissionResult>> saves = new ArrayList<>();
        for (final FlagRule rule : flagRules().get(flag)) {
            saves.add(claim.setFlagPermission(rule.flag(), value ? Tristate.FALSE : Tristate.TRUE, rule.copy()));
        }
        if (flag == ClaimFlag.PREVENT_MONSTERS && !value) {
            setKillMonsters(claim.getWorldUniqueId(), claim.getUniqueId(), false);
        }
        // GriefDefender saves through LuckPerms in the background: the new state is sent once that's done, or the window would flip back
        final MinecraftServer server = player.level().getServer();
        CompletableFuture.allOf(saves.toArray(new CompletableFuture<?>[0])).whenComplete((result, error) -> server.execute(() -> dirty = true));
    }

    /**
     * Stops monsters hurting players in claims with Prevent Monsters on: GriefDefender's damage flags only see what dealt the damage, so a
     * witch's potion or a blaze's fireball got through. Only looked at when a monster hurts a player.
     */
    static boolean monsterBlocked(final ServerPlayer player, final Entity attacker) {
        if (!(attacker instanceof Enemy)) {
            return false;
        }
        Claim claim = claimOf(player);
        while (claim != null && !claim.isWilderness()) {
            if (preventsMonsters(claim)) {
                return true;
            }
            claim = claim.getParent();
        }
        return false;
    }

    // ---- Kill monsters in claim

    private static boolean killMonsters(final Claim claim) {
        final Set<UUID> claims = killMonsterClaims.get(claim.getWorldUniqueId());
        return claims != null && claims.contains(claim.getUniqueId());
    }

    /**
     * Removes monsters standing in claims with "Kill monsters in claim" on, as 3.5: never scans claim areas, only the loaded entities of
     * worlds that have such a claim, and only asks GriefDefender about monsters. They go without drops or experience, so a claim can't be a
     * mob farm; named ones stay.
     */
    static void killMonsters(final MinecraftServer server) {
        if (killMonsterClaims.isEmpty()) {
            return;
        }
        final Core core = GriefDefender.getCore();
        for (final ServerLevel level : server.getAllLevels()) {
            final UUID world = core.getWorldUniqueId(level);
            final Set<UUID> claims = world == null ? null : killMonsterClaims.get(world);
            if (claims == null) {
                continue;
            }
            final List<Entity> monsters = new ArrayList<>();
            for (final Entity entity : level.getAllEntities()) {
                if (entity instanceof Enemy && entity.isAlive() && !entity.hasCustomName()) {
                    monsters.add(entity);
                }
            }
            for (final Entity monster : monsters) {
                Claim claim = core.getClaimAt(world, monster.getBlockX(), monster.getBlockY(), monster.getBlockZ());
                while (claim != null && !claim.isWilderness()) {
                    if (claims.contains(claim.getUniqueId())) {
                        monster.discard();
                        break;
                    }
                    claim = claim.getParent();
                }
            }
        }
    }

    private static void setKillMonsters(final UUID world, final UUID claim, final boolean value) {
        final boolean changed;
        if (value) {
            changed = killMonsterClaims.computeIfAbsent(world, key -> new HashSet<>()).add(claim);
        } else {
            final Set<UUID> claims = killMonsterClaims.get(world);
            changed = claims != null && claims.remove(claim);
            if (claims != null && claims.isEmpty()) {
                killMonsterClaims.remove(world);
            }
        }
        if (changed) {
            saveKillMonsters();
        }
    }

    private static Path killMonstersFile() {
        return FMLPaths.CONFIGDIR.get().resolve(Almura.ID).resolve("claim-kill-monsters.txt");
    }

    private static void loadKillMonsters() {
        final Path file = killMonstersFile();
        if (Files.notExists(file)) {
            return;
        }
        try {
            for (final String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                final String[] ids = line.strip().split("\\|");
                if (ids.length == 2) {
                    killMonsterClaims.computeIfAbsent(UUID.fromString(ids[0]), key -> new HashSet<>()).add(UUID.fromString(ids[1]));
                }
            }
        } catch (final IOException | IllegalArgumentException e) {
            Almura.LOGGER.error("Unable to read {}", file, e);
        }
    }

    private static void saveKillMonsters() {
        final Path file = killMonstersFile();
        final List<String> lines = new ArrayList<>();
        killMonsterClaims.forEach((world, claims) -> claims.forEach(claim -> lines.add(world + "|" + claim)));
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, lines, StandardCharsets.UTF_8);
        } catch (final IOException e) {
            Almura.LOGGER.error("Unable to write {}", file, e);
        }
    }

}
