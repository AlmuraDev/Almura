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
import com.almuradev.almura.feature.claim.network.PlayerClaimsMessages.ClientboundPlayerClaims;
import com.almuradev.almura.feature.claim.network.PlayerClaimsMessages.Entry;
import com.almuradev.almura.feature.claim.network.PlayerClaimsMessages.Limit;
import com.almuradev.almura.feature.claim.network.PlayerClaimsMessages.ServerboundPlayerClaims;
import com.almuradev.almura.feature.economy.Economy;
import com.almuradev.almura.feature.economy.EconomyAccounts;
import com.almuradev.almura.feature.notification.server.ServerNotifications;
import com.almuradev.almura.shared.WorldNames;
import com.griefdefender.api.Core;
import com.griefdefender.api.GriefDefender;
import com.griefdefender.api.claim.Claim;
import com.griefdefender.api.claim.ClaimType;
import com.griefdefender.api.claim.ClaimTypes;
import com.griefdefender.api.data.ClaimData;
import com.griefdefender.api.data.EconomyData;
import com.griefdefender.api.data.PlayerData;
import com.griefdefender.api.permission.option.Options;
import com.griefdefender.lib.flowpowered.math.vector.Vector3i;
import com.griefdefender.lib.geantyref.TypeToken;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The Player Claims and Admin Claims windows on the server, as 3.5's {@code ServerPlayerClaims}: the claims a player owns (not their
 * subdivisions), how many of each type they may have, and paying the taxes their claims owe as GriefDefender's {@code /claimtax pay} does;
 * for GriefDefender administrators, the server's admin claims. Claims in worlds that aren't loaded are listed from GriefDefender's files
 * ({@link GriefDefenderUnloadedClaims}); teleporting to one loads its world, for GriefDefender administrators only. Only loaded (through {@link ServerClaims}) when GriefDefender
 * is installed.
 */
final class GriefDefenderPlayerClaims {

    private static final String TITLE = "Player Claims";
    private static final String BASE = "almura.claim.base";
    // GriefDefender's permission for /claimspawn, which the centre teleport also needs
    private static final String SPAWN_PERMISSION = "griefdefender.user.claim.command.spawn";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US).withZone(ZoneId.systemDefault());
    private static final DecimalFormat MONEY = new DecimalFormat("###,###,##0.00");
    // How far up and down, and around, the centre of a claim a safe spot is looked for
    private static final int SAFE_HEIGHT = 16, SAFE_WIDTH = 8;

    private GriefDefenderPlayerClaims() {
    }

    static void handle(final ServerPlayer player, final ServerboundPlayerClaims message) {
        if (!RuntimePermissions.has(player, BASE)) {
            ServerNotifications.sendPopup(player, TITLE, "You don't have permission to manage claims.", 3);
            return;
        }
        if (message.admin()) {
            handleAdmin(player, message);
            return;
        }
        switch (message.action()) {
            case ServerboundPlayerClaims.PAY -> pay(player, message.claim());
            case ServerboundPlayerClaims.PAY_ALL -> payAll(player);
            case ServerboundPlayerClaims.TELEPORT -> teleport(player, message.claim(), false);
            case ServerboundPlayerClaims.OPEN_CLAIM -> openClaim(player, message.claim(), false);
            default -> send(player, true, "", "", false);
        }
    }

    /**
     * The Admin Claims window: the server's admin claims, for GriefDefender administrators, who may open Claim Management for one they stand
     * in or teleport to one. Admin claims aren't taxed, so there is nothing to pay.
     */
    private static void handleAdmin(final ServerPlayer player, final ServerboundPlayerClaims message) {
        if (!RuntimePermissions.has(player, GriefDefenderClaims.ADMIN_PERMISSION)) {
            chat(player, ChatFormatting.RED, "Only GriefDefender administrators can see the admin claims.");
            return;
        }
        switch (message.action()) {
            case ServerboundPlayerClaims.TELEPORT -> teleport(player, message.claim(), true);
            case ServerboundPlayerClaims.OPEN_CLAIM -> openClaim(player, message.claim(), true);
            default -> send(player, true, "", "", true);
        }
    }

    // ---- The claims listed

    /**
     * The server's admin claims, in every loaded world (not their subdivisions).
     */
    private static List<Claim> adminClaims() {
        final List<Claim> claims = GriefDefender.getCore().getAllClaims();
        final List<Claim> admin = new ArrayList<>();
        if (claims != null) {
            for (final Claim claim : claims) {
                if (claim.isAdminClaim() && !claim.isSubdivision() && !claim.isWilderness()) {
                    admin.add(claim);
                }
            }
        }
        return admin;
    }

    /**
     * The player's own claims in the loaded worlds: basic and town, not their subdivisions.
     */
    private static List<Claim> owned(final UUID player) {
        final List<Claim> claims = GriefDefender.getCore().getAllPlayerClaims(player);
        final List<Claim> owned = new ArrayList<>();
        if (claims != null) {
            for (final Claim claim : claims) {
                if (!claim.isWilderness() && !claim.isSubdivision() && !claim.isAdminClaim() && player.equals(claim.getOwnerUniqueId())) {
                    owned.add(claim);
                }
            }
        }
        return owned;
    }

    private static List<Claim> listed(final ServerPlayer player, final boolean admin) {
        return admin ? adminClaims() : owned(player.getUUID());
    }

    private static @Nullable Claim find(final ServerPlayer player, final String id, final boolean admin) {
        for (final Claim claim : listed(player, admin)) {
            if (claim.getUniqueId().toString().equals(id)) {
                return claim;
            }
        }
        return null;
    }

    private static Predicate<GriefDefenderUnloadedClaims.Record> unloadedFilter(final ServerPlayer player, final boolean admin) {
        final UUID owner = player.getUUID();
        return admin ? GriefDefenderUnloadedClaims.Record::isAdmin : record -> !record.isAdmin() && owner.equals(record.owner());
    }

    private static GriefDefenderUnloadedClaims.@Nullable Record unloadedFind(final ServerPlayer player, final String id, final boolean admin) {
        return GriefDefenderUnloadedClaims.find(server(player), id, unloadedFilter(player, admin));
    }

    // ---- Opening a claim

    /**
     * Opens Claim Management for a claim double-clicked in the list when the player stands in it (or in one of its subdivisions); when they
     * don't, the window asks whether to teleport there.
     */
    private static void openClaim(final ServerPlayer player, final String id, final boolean admin) {
        final Claim claim = find(player, id, admin);
        if (claim == null) {
            if (unloadedFind(player, id, admin) != null) {
                // Its world isn't loaded, so the player isn't in it
                send(player, true, "", id, admin);
                return;
            }
            send(player, false, admin ? "That admin claim no longer exists." : "That claim isn't yours any more.", "", admin);
            return;
        }
        final Claim here = GriefDefenderClaims.claimOf(player);
        if (here != null && !here.isWilderness() && GriefDefenderClaims.top(here).getUniqueId().equals(claim.getUniqueId())) {
            GriefDefenderClaims.open(player);
            return;
        }
        send(player, true, "", claim.getUniqueId().toString(), admin);
    }

    // ---- Teleporting

    /**
     * Teleports the player to the claim's spawn point with GriefDefender's {@code /claimspawn}, which charges its teleport cost, waits its
     * teleport delay and tells the player in chat; to a safe spot at its centre when it has no spawn point. A claim in a world that isn't
     * loaded has its world loaded first. The window closes for the teleport, so how it went is said in chat.
     */
    private static void teleport(final ServerPlayer player, final String id, final boolean admin) {
        final Claim claim = find(player, id, admin);
        if (claim != null) {
            teleport(player, claim);
            return;
        }
        final GriefDefenderUnloadedClaims.Record record = unloadedFind(player, id, admin);
        if (record == null) {
            chat(player, ChatFormatting.RED, admin ? "That admin claim no longer exists." : "That claim isn't yours any more.");
            return;
        }
        // Only GriefDefender administrators load worlds
        if (!RuntimePermissions.has(player, GriefDefenderClaims.ADMIN_PERMISSION)) {
            chat(player, ChatFormatting.RED, "That world isn't loaded; ask an administrator.");
            return;
        }
        loadWorldOf(player, record, admin);
    }

    private static void teleport(final ServerPlayer player, final Claim claim) {
        if (hasSpawn(claim)) {
            final MinecraftServer server = server(player);
            server.getCommands().performPrefixedCommand(player.createCommandSourceStack(), "claimspawn " + claim.getUniqueId());
        } else {
            teleportToCentre(player, claim);
        }
    }

    /**
     * Loads the world of a claim in a world that isn't loaded, so GriefDefender reads its claims, then teleports the player to the claim as
     * GriefDefender now has it. Sponge loads the world in the background; the teleport follows on the server's thread.
     */
    private static void loadWorldOf(final ServerPlayer player, final GriefDefenderUnloadedClaims.Record record, final boolean admin) {
        final String world = worldName(server(player), record.world());
        if (!Economy.available() || !SpongeClaimWorlds.exists(record.world())) {
            chat(player, ChatFormatting.RED, "The world of that claim no longer exists.");
            return;
        }
        final MinecraftServer server = server(player);
        final UUID playerId = player.getUUID();
        final String id = record.id().toString();
        chat(player, ChatFormatting.GRAY, "Loading " + world + "...");
        SpongeClaimWorlds.load(record.world()).whenComplete((loaded, error) -> server.execute(() -> {
            final ServerPlayer online = server.getPlayerList().getPlayer(playerId);
            if (error != null) {
                Almura.LOGGER.error("Couldn't load world {} for {} to teleport to a claim", record.world(), playerId, error);
            }
            if (online == null) {
                return;
            }
            if (error != null) {
                chat(online, ChatFormatting.RED, "Couldn't load " + world + "; see the server log.");
                return;
            }
            if (!Boolean.TRUE.equals(loaded)) {
                chat(online, ChatFormatting.RED, "Couldn't load " + world + ".");
                return;
            }
            Almura.LOGGER.info("{} loaded world {} to teleport to claim {}", online.getName().getString(), record.world(), id);
            final Claim claim = find(online, id, admin);
            if (claim == null) {
                chat(online, ChatFormatting.RED, world + " is loaded, but GriefDefender didn't load that claim.");
                return;
            }
            teleport(online, claim);
        }));
    }

    /**
     * For a claim with no spawn point, which {@code /claimspawn} refuses: teleports the player to a safe spot at the claim's centre, as high
     * as the claim reaches, for the same cost as {@code /claimspawn} and with the same permission, but without its delay.
     */
    private static void teleportToCentre(final ServerPlayer player, final Claim claim) {
        if (!RuntimePermissions.has(player, SPAWN_PERMISSION)) {
            chat(player, ChatFormatting.RED, "You don't have permission to teleport to claims.");
            return;
        }
        final ServerLevel level = levelOf(server(player), claim);
        if (level == null) {
            chat(player, ChatFormatting.RED, "The world of " + name(claim) + " isn't loaded.");
            return;
        }
        final Vector3i lesser = claim.getLesserBoundaryCorner();
        final Vector3i greater = claim.getGreaterBoundaryCorner();
        final int x = Math.floorDiv(lesser.getX() + greater.getX(), 2);
        final int z = Math.floorDiv(lesser.getZ() + greater.getZ(), 2);
        // The ground at the centre, unless the claim ends below it (a claim underground)
        final int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        final int y = Math.max(lesser.getY(), Math.min(top, greater.getY()));
        final BlockPos target = safeSpot(level, x, y, z);
        if (target == null) {
            chat(player, ChatFormatting.RED, "There's no safe spot to teleport to at the centre of " + name(claim)
                + ". Set a spawn point in it with Claim Management.");
            return;
        }

        final EconomyAccounts accounts = economy();
        final double cost = accounts == null ? 0 : Math.max(0, teleportCost(player, claim));
        final BigDecimal amount = money(cost);
        if (accounts != null && amount.signum() > 0) {
            final BigDecimal balance = accounts.balance(EconomyAccounts.Account.player(player.getUUID()));
            if (balance == null || balance.compareTo(amount) < 0) {
                chat(player, ChatFormatting.RED, "Teleporting to " + name(claim) + " costs $" + MONEY.format(amount) + ", which you can't afford.");
                return;
            }
            if (!accounts.withdraw(EconomyAccounts.Account.player(player.getUUID()), amount)) {
                chat(player, ChatFormatting.RED, "The payment for the teleport didn't go through.");
                return;
            }
        }
        if (!player.teleportTo(level, target.getX() + 0.5, target.getY(), target.getZ() + 0.5, Set.of(), player.getYRot(), player.getXRot(),
            true)) {
            if (accounts != null && amount.signum() > 0) {
                accounts.deposit(EconomyAccounts.Account.player(player.getUUID()), amount);
            }
            chat(player, ChatFormatting.RED, "The teleport to " + name(claim) + " was stopped.");
            return;
        }
        chat(player, ChatFormatting.GREEN, "Teleported to the centre of " + name(claim) + (amount.signum() > 0 ? " for $" + MONEY.format(amount)
            : "") + " (it has no spawn point).");
    }

    /**
     * A spot near the given one a player can stand in: the nearest column first (up to {@link #SAFE_WIDTH} away), in each the nearest height
     * (up to {@link #SAFE_HEIGHT} up or down), as Sponge's teleport helper looked on 3.5.
     */
    private static @Nullable BlockPos safeSpot(final ServerLevel level, final int x, final int y, final int z) {
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int ring = 0; ring <= SAFE_WIDTH; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                        continue;
                    }
                    for (int step = 0; step <= SAFE_HEIGHT * 2; step++) {
                        // 0, +1, -1, +2, -2...
                        final int dy = (step + 1) / 2 * (step % 2 == 1 ? 1 : -1);
                        pos.set(x + dx, y + dy, z + dz);
                        if (safe(level, pos)) {
                            return pos.immutable();
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * Whether a player can stand at the position: solid ground below that doesn't burn, and room for them that isn't in a liquid or fire.
     */
    private static boolean safe(final ServerLevel level, final BlockPos pos) {
        if (pos.getY() - 1 < level.getMinY() || pos.getY() + 1 > level.getMaxY()) {
            return false;
        }
        final BlockPos below = pos.below();
        final BlockState ground = level.getBlockState(below);
        if (!ground.isFaceSturdy(level, below, Direction.UP) || !ground.getFluidState().isEmpty() || ground.is(Blocks.MAGMA_BLOCK)
            || ground.is(BlockTags.CAMPFIRES) || ground.is(BlockTags.FIRE)) {
            return false;
        }
        return free(level, pos) && free(level, pos.above());
    }

    private static boolean free(final ServerLevel level, final BlockPos pos) {
        final BlockState state = level.getBlockState(pos);
        return state.getCollisionShape(level, pos).isEmpty() && state.getFluidState().isEmpty() && !state.is(BlockTags.FIRE)
            && !state.is(Blocks.COBWEB) && !state.is(Blocks.POWDER_SNOW) && !state.is(Blocks.SWEET_BERRY_BUSH);
    }

    /**
     * Whether the claim has a spawn point, which {@code /claimspawn} teleports to.
     */
    private static boolean hasSpawn(final Claim claim) {
        final ClaimData data = claim.getData();
        return data != null && data.getSpawnPos() != null;
    }

    /**
     * What GriefDefender's {@code /claimspawn} charges the player to teleport to the claim, or -1 when it can't be read.
     */
    private static double teleportCost(final ServerPlayer player, final Claim claim) {
        try {
            final Double cost = GriefDefender.getPermissionManager().getActiveOptionValue(TypeToken.get(Double.class),
                Options.PLAYER_TELEPORT_COST, GriefDefender.getCore().getUser(player.getUUID()), claim);
            return cost == null ? 0 : Math.max(0, cost);
        } catch (final RuntimeException | LinkageError e) {
            return -1;
        }
    }

    // ---- Taxes

    private static void pay(final ServerPlayer player, final String id) {
        final Claim claim = find(player, id, false);
        if (claim == null) {
            send(player, false, unloadedFind(player, id, false) != null
                ? "Its world isn't loaded; taxes can be paid once it is." : "That claim isn't yours any more.", "", false);
            return;
        }
        final double owed = owed(claim);
        if (owed <= 0) {
            send(player, true, "That claim owes no taxes.", "", false);
            return;
        }
        final EconomyAccounts accounts = economy();
        final BigDecimal balance = accounts == null ? null : accounts.balance(EconomyAccounts.Account.player(player.getUUID()));
        if (accounts == null || balance == null) {
            send(player, false, "There's no economy to pay with.", "", false);
            return;
        }
        final BigDecimal amount = money(owed);
        if (balance.compareTo(amount) < 0) {
            send(player, false, "Not enough money: the taxes are $" + MONEY.format(amount) + " and you have $" + MONEY.format(balance) + ".",
                "", false);
            return;
        }
        if (!accounts.withdraw(EconomyAccounts.Account.player(player.getUUID()), amount)) {
            send(player, false, "The payment didn't go through.", "", false);
            return;
        }
        settle(claim);
        Almura.LOGGER.info("{} paid ${} in taxes on claim {}", player.getName().getString(), MONEY.format(amount), claim.getUniqueId());
        send(player, true, "Paid $" + MONEY.format(amount) + " in taxes on " + name(claim) + ".", "", false);
    }

    /**
     * Pays each claim's taxes in full, in the order the window lists them, while the player's money lasts. Claims in worlds that aren't
     * loaded are left out: GriefDefender hasn't read them.
     */
    private static void payAll(final ServerPlayer player) {
        final MinecraftServer server = server(player);
        final List<Claim> owing = new ArrayList<>();
        for (final Claim claim : owned(player.getUUID())) {
            if (owed(claim) > 0) {
                owing.add(claim);
            }
        }
        owing.sort(Comparator.comparing((Claim claim) -> world(server, claim).toLowerCase(Locale.ROOT))
            .thenComparing(claim -> name(claim).toLowerCase(Locale.ROOT)));
        if (owing.isEmpty()) {
            send(player, true, "None of your claims owe taxes.", "", false);
            return;
        }
        final EconomyAccounts accounts = economy();
        final EconomyAccounts.Account account = EconomyAccounts.Account.player(player.getUUID());
        if (accounts == null || accounts.balance(account) == null) {
            send(player, false, "There's no economy to pay with.", "", false);
            return;
        }
        BigDecimal paid = BigDecimal.ZERO;
        int count = 0, unpaid = 0;
        for (final Claim claim : owing) {
            final BigDecimal amount = money(owed(claim));
            final BigDecimal balance = accounts.balance(account);
            if (balance == null || balance.compareTo(amount) < 0 || !accounts.withdraw(account, amount)) {
                unpaid++;
                continue;
            }
            settle(claim);
            paid = paid.add(amount);
            count++;
        }
        if (count > 0) {
            Almura.LOGGER.info("{} paid ${} in taxes on {} claim(s)", player.getName().getString(), MONEY.format(paid), count);
        }
        if (unpaid == 0) {
            send(player, true, "Paid $" + MONEY.format(paid) + " in taxes on " + count + (count == 1 ? " claim." : " claims."), "", false);
        } else if (count == 0) {
            send(player, false, "Not enough money to pay the taxes on any of your claims.", "", false);
        } else {
            send(player, false, "Paid $" + MONEY.format(paid) + " on " + count + (count == 1 ? " claim" : " claims") + "; not enough money for "
                + unpaid + " more.", "", false);
        }
    }

    private static double owed(final Claim claim) {
        final EconomyData data = claim.getEconomyData();
        return data == null ? 0 : Math.max(0, data.getTaxBalance());
    }

    /**
     * Clears what the claim owes, as GriefDefender does when its taxes are paid in full: no balance, no due date, and not expired.
     */
    private static void settle(final Claim claim) {
        final EconomyData data = claim.getEconomyData();
        data.setTaxBalance(0);
        data.setTaxPastDueDate(null);
        claim.getData().setExpired(false);
        claim.getData().save();
        GriefDefenderClaims.claimsChanged();
    }

    /**
     * The server's economy when GriefDefender's economy mode is on (claims cost money), or null.
     */
    private static @Nullable EconomyAccounts economy() {
        return GriefDefender.getCore().isEconomyModeEnabled() ? Economy.accounts() : null;
    }

    private static BigDecimal money(final double amount) {
        return BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP);
    }

    // ---- What the window is sent

    private static void send(final ServerPlayer player, final boolean success, final String message, final String teleportPrompt,
        final boolean admin) {
        final Core core = GriefDefender.getCore();
        final MinecraftServer server = server(player);
        final EconomyAccounts accounts = economy();
        final List<Claim> claims = listed(player, admin);

        final List<Entry> entries = new ArrayList<>();
        for (final Claim claim : claims) {
            try {
                entries.add(entry(server, player, claim, accounts != null));
            } catch (final RuntimeException e) {
                Almura.LOGGER.warn("Unable to read GriefDefender claim {}", claim.getUniqueId(), e);
            }
        }
        final List<GriefDefenderUnloadedClaims.Record> unloaded = admin ? GriefDefenderUnloadedClaims.admin(server)
            : GriefDefenderUnloadedClaims.owned(server, player.getUUID());
        for (final GriefDefenderUnloadedClaims.Record record : unloaded) {
            final Instant due = record.due();
            // GriefDefender reads the claim when its world loads: until then its value and taxes per day can't be worked out
            entries.add(new Entry(record.id().toString(), record.name().isEmpty() ? "Unnamed claim" : record.name(), typeName(record.type()),
                worldName(server, record.world()), Math.floorDiv(record.lesser()[0] + record.greater()[0], 2), record.lesser()[1],
                Math.floorDiv(record.lesser()[2] + record.greater()[2], 2), record.blocks(), 0, 0, record.taxOwed(),
                record.taxOwed() > 0 && due != null ? DATE.format(due) : "", record.forSale(), record.salePrice(), record.hasSpawn(), -1,
                false));
        }
        entries.sort(Comparator.comparing((Entry entry) -> entry.world().toLowerCase(Locale.ROOT))
            .thenComparing(entry -> entry.name().toLowerCase(Locale.ROOT)));

        // GriefDefender limits how many claims of each type a player may own, wherever they are
        final List<Limit> limits = new ArrayList<>();
        if (!admin) {
            final UUID world = core.getWorldUniqueId(player.level());
            final PlayerData data = world == null ? null : core.getPlayerData(world, player.getUUID());
            for (final ClaimType type : new ClaimType[] {ClaimTypes.BASIC, ClaimTypes.TOWN}) {
                final String name = typeName(type);
                final int count = (int) claims.stream().filter(claim -> claim.getType() == type).count()
                    + (int) unloaded.stream().filter(record -> typeName(record.type()).equals(name)).count();
                limits.add(new Limit(name, count, data == null ? 0 : Math.max(0, data.getCreateClaimLimit(type))));
            }
        }

        final BigDecimal balance = accounts == null ? null : accounts.balance(EconomyAccounts.Account.player(player.getUUID()));
        PacketDistributor.sendToPlayer(player, new ClientboundPlayerClaims(balance != null, balance == null ? 0 : balance.doubleValue(), limits,
            entries, success, message, teleportPrompt, admin, RuntimePermissions.has(player, GriefDefenderClaims.ADMIN_PERMISSION)));
    }

    /**
     * A claim GriefDefender has: where it is, what its blocks cost and its taxes per day at its owner's price and rate, what it owes, its
     * sale, spawn point and teleport cost. Admin claims have no owner to price them, and aren't taxed.
     */
    private static Entry entry(final MinecraftServer server, final ServerPlayer player, final Claim claim, final boolean economy) {
        final Vector3i lesser = claim.getLesserBoundaryCorner();
        final Vector3i greater = claim.getGreaterBoundaryCorner();
        final EconomyData data = claim.getEconomyData();
        final double owed = owed(claim);
        final Instant due = data == null ? null : data.getTaxPastDueDate();
        final boolean forSale = data != null && data.isForSale();
        final UUID ownerId = claim.getOwnerUniqueId();
        final PlayerData owner = claim.isAdminClaim() || ownerId == null ? null
            : GriefDefender.getCore().getPlayerData(claim.getWorldUniqueId(), ownerId);
        final int blocks = claim.getClaimBlocks();
        // GriefDefender's daily tax skips admin claims (only the claims inside them are taxed), subdivisions (their claim is) and the wilderness
        final boolean taxed = !claim.isAdminClaim() && !claim.isSubdivision() && !claim.isWilderness();
        final double value = owner == null ? 0 : owner.getEconomyClaimBlockCost() * blocks;
        final double taxPerDay = owner == null || !taxed ? 0 : owner.getTaxRate(claim.getType()) * blocks;
        return new Entry(claim.getUniqueId().toString(), name(claim), typeName(claim.getType()), world(server, claim),
            Math.floorDiv(lesser.getX() + greater.getX(), 2), lesser.getY(), Math.floorDiv(lesser.getZ() + greater.getZ(), 2), blocks, value,
            taxPerDay, owed, owed > 0 && due != null ? DATE.format(due) : "", forSale, forSale ? data.getSalePrice() : 0, hasSpawn(claim),
            economy ? teleportCost(player, claim) : 0, true);
    }

    // ---- Names

    private static String name(final Claim claim) {
        final String name = claim.getDisplayName();
        final String plain = name == null ? "" : name.replaceAll("(?i)[&\\u00a7][0-9a-fk-or]", "").strip();
        return plain.isEmpty() ? "Unnamed claim" : plain;
    }

    private static @Nullable ServerLevel levelOf(final MinecraftServer server, final Claim claim) {
        final Core core = GriefDefender.getCore();
        final UUID world = claim.getWorldUniqueId();
        for (final ServerLevel level : server.getAllLevels()) {
            if (world != null && world.equals(core.getWorldUniqueId(level))) {
                return level;
            }
        }
        return null;
    }

    private static String world(final MinecraftServer server, final Claim claim) {
        final ServerLevel level = levelOf(server, claim);
        return level == null ? "unknown" : WorldNames.of(server, level.dimension());
    }

    /**
     * The name Almura shows for a world by its key, such as "Orilla" for {@code terraincontrol:orilla}.
     */
    private static String worldName(final MinecraftServer server, final String key) {
        final Identifier identifier = Identifier.tryParse(key);
        return identifier == null ? key : WorldNames.of(server, ResourceKey.create(Registries.DIMENSION, identifier));
    }

    private static String typeName(final @Nullable ClaimType type) {
        if (type == ClaimTypes.TOWN) {
            return "Town";
        }
        if (type == ClaimTypes.BASIC) {
            return "Basic";
        }
        if (type == ClaimTypes.ADMIN) {
            return "Admin";
        }
        return type == null ? "" : typeName(type.getName());
    }

    private static String typeName(final String name) {
        return name.isEmpty() ? name : name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1).toLowerCase(Locale.ROOT);
    }

    // ---- Helpers

    private static MinecraftServer server(final ServerPlayer player) {
        return player.level().getServer();
    }

    private static void chat(final ServerPlayer player, final ChatFormatting colour, final String message) {
        player.sendSystemMessage(Component.literal(message).withStyle(colour));
    }
}
