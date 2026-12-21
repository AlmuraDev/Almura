/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim;

import com.almuradev.almura.Almura;
import com.almuradev.almura.feature.servercontrol.ServerControl;
import com.almuradev.almura.feature.claim.network.ClientboundPlayerClaimsPacket;
import com.almuradev.almura.feature.claim.network.ServerboundPlayerClaimsPacket;
import com.almuradev.almura.shared.network.NetworkConfig;
import com.griefdefender.api.Core;
import com.griefdefender.api.GriefDefender;
import com.griefdefender.api.claim.Claim;
import com.griefdefender.api.claim.ClaimType;
import com.griefdefender.api.claim.ClaimTypes;
import com.griefdefender.api.data.EconomyData;
import com.griefdefender.api.data.PlayerData;
import com.griefdefender.api.permission.option.Options;
import com.griefdefender.lib.geantyref.TypeToken;
import org.slf4j.Logger;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.entity.living.player.Player;
import org.spongepowered.api.network.ChannelBinding;
import org.spongepowered.api.network.ChannelId;
import org.spongepowered.api.service.economy.EconomyService;
import org.spongepowered.api.service.economy.account.UniqueAccount;
import org.spongepowered.api.service.economy.transaction.ResultType;
import org.spongepowered.api.text.Text;
import org.spongepowered.api.text.format.TextColors;
import org.spongepowered.api.world.Location;
import org.spongepowered.api.world.World;
import org.spongepowered.api.world.storage.WorldProperties;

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
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.inject.Singleton;

/**
 * The Player Claims window on the server, through GriefDefender: the claims a player owns (not their subdivisions), how many of each type
 * they may have, and paying the taxes their claims owe as GriefDefender's {@code /claimtax pay} does. Only bound when GriefDefender is
 * installed.
 */
@Singleton
public final class ServerPlayerClaims {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US).withZone(ZoneId.systemDefault());
    private static final DecimalFormat MONEY = new DecimalFormat("###,###,##0.00");
    // GriefDefender's permission for /claimspawn, which the centre teleport also needs
    private static final String SPAWN_PERMISSION = "griefdefender.user.claim.command.spawn";
    // How far up and around the centre of a claim a safe spot is looked for
    private static final int SAFE_HEIGHT = 16, SAFE_WIDTH = 8;

    private final ChannelBinding.IndexedMessageChannel network;
    private final ServerClaimManager manager;
    private final Logger logger;
    // Claims in worlds that aren't loaded, which GriefDefender only reads when their world loads
    private final UnloadedClaims unloaded;

    @Inject
    public ServerPlayerClaims(@ChannelId(NetworkConfig.CHANNEL) final ChannelBinding.IndexedMessageChannel network,
        final ServerClaimManager manager, final Logger logger) {
        this.network = network;
        this.manager = manager;
        this.logger = logger;
        this.unloaded = new UnloadedClaims(logger);
    }

    public void handle(final Player player, final ServerboundPlayerClaimsPacket message) {
        if (!player.hasPermission(Almura.ID + ".claim.base")) {
            this.send(player, false, "You don't have permission to manage claims.");
            return;
        }
        if (message.admin) {
            this.handleAdmin(player, message);
            return;
        }
        switch (message.action) {
            case ServerboundPlayerClaimsPacket.PAY:
                this.pay(player, message.claim);
                break;
            case ServerboundPlayerClaimsPacket.PAY_ALL:
                this.payAll(player);
                break;
            case ServerboundPlayerClaimsPacket.TELEPORT:
                this.teleport(player, message.claim);
                break;
            case ServerboundPlayerClaimsPacket.OPEN_CLAIM:
                this.openClaim(player, message.claim);
                break;
            default:
                this.send(player, true, "");
        }
    }

    /**
     * The Admin Claims window: the server's admin claims, for GriefDefender administrators, who may open Claim Management for one they
     * stand in or teleport to one. Admin claims aren't taxed, so there is nothing to pay.
     */
    private void handleAdmin(final Player player, final ServerboundPlayerClaimsPacket message) {
        if (!player.hasPermission(ServerClaimManager.adminPermission)) {
            player.sendMessage(Text.of(TextColors.RED, "Only GriefDefender administrators can see the admin claims."));
            return;
        }
        switch (message.action) {
            case ServerboundPlayerClaimsPacket.TELEPORT:
                this.teleport(player, message.claim, true);
                break;
            case ServerboundPlayerClaimsPacket.OPEN_CLAIM:
                this.openClaim(player, message.claim, true);
                break;
            default:
                this.send(player, true, "", "", true);
        }
    }

    /**
     * The server's admin claims, in every world (not their subdivisions).
     */
    private static List<Claim> adminClaims() {
        final List<Claim> claims = GriefDefender.getCore().getAllClaims();
        if (claims == null) {
            return new ArrayList<>();
        }
        return claims.stream()
            .filter(claim -> claim.isAdminClaim() && !claim.isSubdivision() && !claim.isWilderness())
            .collect(Collectors.toList());
    }

    private static List<Claim> listed(final Player player, final boolean admin) {
        return admin ? adminClaims() : owned(player.getUniqueId());
    }

    private static List<Claim> owned(final UUID player) {
        final List<Claim> claims = GriefDefender.getCore().getAllPlayerClaims(player);
        if (claims == null) {
            return new ArrayList<>();
        }
        return claims.stream()
            .filter(claim -> !claim.isWilderness() && !claim.isSubdivision() && !claim.isAdminClaim() && player.equals(claim.getOwnerUniqueId()))
            .collect(Collectors.toList());
    }

    /**
     * The claims listed that are in worlds that aren't loaded: the server's admin claims, or the player's own.
     */
    private List<UnloadedClaims.Record> unloadedListed(final Player player, final boolean admin) {
        return admin ? this.unloaded.admin() : this.unloaded.owned(player.getUniqueId());
    }

    /**
     * Whether the player may load a world by teleporting to a claim in it: server administrators only, as in World Control.
     */
    private static boolean canLoadWorlds(final Player player) {
        return player.hasPermission(ServerControl.PERMISSION);
    }

    @Nullable
    private UnloadedClaims.Record unloadedFind(final Player player, final String id, final boolean admin) {
        final UUID owner = player.getUniqueId();
        return this.unloaded.find(id, admin ? UnloadedClaims.Record::isAdmin : record -> !record.isAdmin() && owner.equals(record.owner));
    }

    @Nullable
    private static EconomyService economy() {
        return GriefDefender.getCore().isEconomyModeEnabled() ? Sponge.getServiceManager().provide(EconomyService.class).orElse(null) : null;
    }

    @Nullable
    private static UniqueAccount account(@Nullable final EconomyService service, final Player player) {
        return service == null ? null : service.getOrCreateAccount(player.getUniqueId()).orElse(null);
    }

    private static double owed(final Claim claim) {
        final EconomyData data = claim.getEconomyData();
        return data == null ? 0 : Math.max(0, data.getTaxBalance());
    }

    @Nullable
    private static Claim find(final Player player, final String id) {
        return find(player, id, false);
    }

    @Nullable
    private static Claim find(final Player player, final String id, final boolean admin) {
        return listed(player, admin).stream()
            .filter(owned -> owned.getUniqueId().toString().equals(id))
            .findFirst()
            .orElse(null);
    }

    /**
     * Opens Claim Management for a claim double-clicked in the list when the player stands in it (or in one of its subdivisions); when they
     * don't, the window asks whether to teleport there.
     */
    private void openClaim(final Player player, final String id) {
        this.openClaim(player, id, false);
    }

    private void openClaim(final Player player, final String id, final boolean admin) {
        final Claim claim = find(player, id, admin);
        if (claim == null) {
            if (this.unloadedFind(player, id, admin) != null) {
                // Its world isn't loaded, so the player isn't in it: teleporting there loads it, which only server administrators may do
                if (canLoadWorlds(player)) {
                    this.send(player, true, "", id, admin);
                } else {
                    this.send(player, false, "Its world isn't loaded, and only server administrators can load worlds.", "", admin);
                }
                return;
            }
            this.send(player, false, admin ? "That admin claim no longer exists." : "That claim isn't yours any more.", "", admin);
            return;
        }
        final Claim here = ServerClaimBuilder.claimOf(player);
        if (here != null && !here.isWilderness() && ServerClaimManager.topClaim(here).getUniqueId().equals(claim.getUniqueId())) {
            this.manager.openClientGUI(player);
            return;
        }
        this.send(player, true, "", claim.getUniqueId().toString(), admin);
    }

    /**
     * Teleports the player to their claim's spawn point with GriefDefender's {@code /claimspawn}, which charges its teleport cost, waits
     * its teleport delay and tells the player in chat.
     */
    private void teleport(final Player player, final String id) {
        this.teleport(player, id, false);
    }

    private void teleport(final Player player, final String id, final boolean admin) {
        Claim claim = find(player, id, admin);
        if (claim == null) {
            final UnloadedClaims.Record record = this.unloadedFind(player, id, admin);
            if (record != null) {
                if (!canLoadWorlds(player)) {
                    player.sendMessage(Text.of(TextColors.RED, "Its world isn't loaded, and only server administrators can load worlds."));
                    return;
                }
                claim = this.loadWorldOf(player, record, admin);
                if (claim == null) {
                    return;
                }
            }
        }
        if (claim == null) {
            // In chat: the window closed for the teleport
            player.sendMessage(Text.of(TextColors.RED, admin ? "That admin claim no longer exists." : "That claim isn't yours any more."));
            return;
        }
        if (hasSpawn(claim)) {
            Sponge.getCommandManager().process(player, "claimspawn " + claim.getUniqueId());
        } else {
            this.teleportToCentre(player, claim);
        }
    }

    /**
     * Loads the world of a claim in a world that isn't loaded, so GriefDefender reads its claims, and gives the claim as GriefDefender now
     * has it; null, having told the player in chat, when the world can't be loaded or the claim isn't in it.
     */
    @Nullable
    private Claim loadWorldOf(final Player player, final UnloadedClaims.Record record, final boolean admin) {
        final WorldProperties properties = UnloadedClaims.properties(record).orElse(null);
        if (properties == null) {
            player.sendMessage(Text.of(TextColors.RED, "The world of that claim no longer exists."));
            return null;
        }
        if (!properties.isEnabled()) {
            player.sendMessage(Text.of(TextColors.RED, "The world ", properties.getWorldName(), " is disabled, so it can't be loaded."));
            return null;
        }
        final Optional<World> world;
        try {
            world = Sponge.getServer().loadWorld(properties);
        } catch (final RuntimeException e) {
            this.logger.error("Couldn't load world " + properties.getWorldName() + " for " + player.getName() + " to teleport to a claim", e);
            player.sendMessage(Text.of(TextColors.RED, "Couldn't load ", properties.getWorldName(), "; see the server log."));
            return null;
        }
        if (!world.isPresent()) {
            player.sendMessage(Text.of(TextColors.RED, "Couldn't load ", properties.getWorldName(), "."));
            return null;
        }
        this.logger.info(player.getName() + " loaded world " + properties.getWorldName() + " to teleport to claim " + record.id);
        final Claim claim = find(player, record.id.toString(), admin);
        if (claim == null) {
            player.sendMessage(Text.of(TextColors.RED, properties.getWorldName(), " is loaded, but GriefDefender didn't load that claim."));
        }
        return claim;
    }

    /**
     * For a claim with no spawn point, which {@code /claimspawn} refuses: teleports the player to a safe spot at the claim's centre, as
     * high as the claim reaches, for the same cost as {@code /claimspawn} and with the same permission, but without its delay.
     */
    private void teleportToCentre(final Player player, final Claim claim) {
        if (!player.hasPermission(SPAWN_PERMISSION)) {
            player.sendMessage(Text.of(TextColors.RED, "You don't have permission to teleport to claims."));
            return;
        }
        final World world = Sponge.getServer().getWorld(claim.getWorldUniqueId()).orElse(null);
        if (world == null) {
            player.sendMessage(Text.of(TextColors.RED, "The world ", world(claim), " isn't loaded."));
            return;
        }
        final int[] lesser = ServerClaimManager.corner(claim, "getLesserBoundaryCorner");
        final int[] greater = ServerClaimManager.corner(claim, "getGreaterBoundaryCorner");
        final int x = (lesser[0] + greater[0]) / 2;
        final int z = (lesser[2] + greater[2]) / 2;
        // The ground at the centre, unless the claim ends below it (a claim underground)
        final int top = world.getHighestYAt(x, z);
        final int y = Math.max(lesser[1], Math.min(top, greater[1]));
        final Location<World> target = Sponge.getTeleportHelper().getSafeLocation(new Location<>(world, x, y, z), SAFE_HEIGHT, SAFE_WIDTH)
            .orElse(null);
        if (target == null) {
            player.sendMessage(Text.of(TextColors.RED, "There's no safe spot to teleport to at the centre of ", name(claim),
                ". Set a spawn point in it with Claim Management."));
            return;
        }

        final double cost = economy() == null ? 0 : teleportCost(player, claim);
        if (cost > 0) {
            final EconomyService service = economy();
            final UniqueAccount account = account(service, player);
            final BigDecimal amount = money(cost);
            if (account == null || account.getBalance(service.getDefaultCurrency()).compareTo(amount) < 0) {
                player.sendMessage(Text.of(TextColors.RED, "Teleporting to ", name(claim), " costs $", MONEY.format(amount),
                    ", which you can't afford."));
                return;
            }
            if (!this.withdraw(service, account, amount)) {
                player.sendMessage(Text.of(TextColors.RED, "The payment for the teleport didn't go through."));
                return;
            }
        }
        if (!player.setLocation(target)) {
            player.sendMessage(Text.of(TextColors.RED, "The teleport to ", name(claim), " was stopped."));
            return;
        }
        player.sendMessage(Text.of(TextColors.GREEN, "Teleported to the centre of ", name(claim), cost > 0 ? " for $" + MONEY.format(cost) : "",
            " (it has no spawn point)."));
    }

    /**
     * Whether the claim has a spawn point. GriefDefender's API has no getter for it, so it's read from the claim data by name; when that
     * can't be done, the claim is taken to have one and {@code /claimspawn} says if it hasn't.
     */
    private static boolean hasSpawn(final Claim claim) {
        try {
            final Object data = claim.getData();
            final Object spawn = data.getClass().getMethod("getSpawnPos").invoke(data);
            return spawn instanceof Optional ? ((Optional<?>) spawn).isPresent() : spawn != null;
        } catch (final ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    /**
     * What GriefDefender's {@code /claimspawn} charges the player to teleport to the claim, or -1 when it can't be read.
     */
    private static double teleportCost(final Player player, final Claim claim) {
        try {
            final Double cost = GriefDefender.getPermissionManager().getActiveOptionValue(TypeToken.get(Double.class), Options.PLAYER_TELEPORT_COST,
                GriefDefender.getCore().getUser(player.getUniqueId()), claim);
            return cost == null ? 0 : Math.max(0, cost);
        } catch (final RuntimeException | LinkageError e) {
            return -1;
        }
    }

    private void pay(final Player player, final String id) {
        final Claim claim = find(player, id);
        if (claim == null) {
            this.send(player, false, "That claim isn't yours any more.");
            return;
        }
        final double owed = owed(claim);
        if (owed <= 0) {
            this.send(player, true, "That claim owes no taxes.");
            return;
        }
        final EconomyService service = economy();
        final UniqueAccount account = account(service, player);
        if (account == null) {
            this.send(player, false, "There's no economy to pay with.");
            return;
        }
        final BigDecimal amount = money(owed);
        final BigDecimal balance = account.getBalance(service.getDefaultCurrency());
        if (balance.compareTo(amount) < 0) {
            this.send(player, false, "Not enough money: the taxes are $" + MONEY.format(amount) + " and you have $" + MONEY.format(balance) + ".");
            return;
        }
        if (!this.withdraw(service, account, amount)) {
            this.send(player, false, "The payment didn't go through.");
            return;
        }
        this.settle(claim);
        this.logger.info(player.getName() + " paid $" + MONEY.format(amount) + " in taxes on claim " + claim.getUniqueId());
        this.send(player, true, "Paid $" + MONEY.format(amount) + " in taxes on " + name(claim) + ".");
    }

    /**
     * Pays each claim's taxes in full, in the order the window lists them, while the player's money lasts.
     */
    private void payAll(final Player player) {
        final List<Claim> owing = owned(player.getUniqueId()).stream()
            .filter(claim -> owed(claim) > 0)
            .sorted(order())
            .collect(Collectors.toList());
        if (owing.isEmpty()) {
            this.send(player, true, "None of your claims owe taxes.");
            return;
        }
        final EconomyService service = economy();
        final UniqueAccount account = account(service, player);
        if (account == null) {
            this.send(player, false, "There's no economy to pay with.");
            return;
        }
        BigDecimal paid = BigDecimal.ZERO;
        int count = 0, unpaid = 0;
        for (final Claim claim : owing) {
            final BigDecimal amount = money(owed(claim));
            if (account.getBalance(service.getDefaultCurrency()).compareTo(amount) < 0 || !this.withdraw(service, account, amount)) {
                unpaid++;
                continue;
            }
            this.settle(claim);
            paid = paid.add(amount);
            count++;
        }
        if (count > 0) {
            this.logger.info(player.getName() + " paid $" + MONEY.format(paid) + " in taxes on " + count + " claim(s)");
        }
        if (unpaid == 0) {
            this.send(player, true, "Paid $" + MONEY.format(paid) + " in taxes on " + count + (count == 1 ? " claim." : " claims."));
        } else if (count == 0) {
            this.send(player, false, "Not enough money to pay the taxes on any of your claims.");
        } else {
            this.send(player, false, "Paid $" + MONEY.format(paid) + " on " + count + (count == 1 ? " claim" : " claims") + "; not enough money for "
                + unpaid + " more.");
        }
    }

    private static BigDecimal money(final double amount) {
        return BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP);
    }

    private boolean withdraw(final EconomyService service, final UniqueAccount account, final BigDecimal amount) {
        return account.withdraw(service.getDefaultCurrency(), amount, Sponge.getCauseStackManager().getCurrentCause()).getResult()
            == ResultType.SUCCESS;
    }

    /**
     * Clears what the claim owes, as GriefDefender does when its taxes are paid in full: no balance, no due date, and not expired.
     */
    private void settle(final Claim claim) {
        final EconomyData data = claim.getEconomyData();
        data.setTaxBalance(0);
        data.setTaxPastDueDate(null);
        claim.getData().setExpired(false);
        claim.getData().save();
    }

    private static Comparator<Claim> order() {
        return Comparator.comparing((Claim claim) -> world(claim).toLowerCase(Locale.ROOT))
            .thenComparing(claim -> name(claim).toLowerCase(Locale.ROOT));
    }

    private static String name(final Claim claim) {
        final String name = claim.getDisplayName();
        return name == null || name.trim().isEmpty() ? "Unnamed claim" : name.trim();
    }

    private static String world(final Claim claim) {
        return Sponge.getServer().getWorld(claim.getWorldUniqueId()).map(World::getName)
            .orElseGet(() -> Sponge.getServer().getWorldProperties(claim.getWorldUniqueId()).map(properties -> properties.getWorldName())
                .orElse("unknown"));
    }

    private static String typeName(final ClaimType type) {
        if (type == ClaimTypes.TOWN) {
            return "Town";
        }
        if (type == ClaimTypes.BASIC) {
            return "Basic";
        }
        return typeName(type.getName());
    }

    private static String typeName(final String name) {
        return name.isEmpty() ? name : name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1).toLowerCase(Locale.ROOT);
    }

    private void send(final Player player, final boolean success, final String message) {
        this.send(player, success, message, "", false);
    }

    private void send(final Player player, final boolean success, final String message, final String teleportPrompt, final boolean admin) {
        final Core core = GriefDefender.getCore();
        final List<Claim> owned = listed(player, admin);
        owned.sort(order());

        final List<ClientboundPlayerClaimsPacket.Entry> entries = new ArrayList<>();
        for (final Claim claim : owned) {
            // Read by reflection: GriefDefender's vector class isn't where its API jar says
            final int[] lesser = ServerClaimManager.corner(claim, "getLesserBoundaryCorner");
            final int[] greater = ServerClaimManager.corner(claim, "getGreaterBoundaryCorner");
            final EconomyData data = claim.getEconomyData();
            final double owed = owed(claim);
            final Instant due = data == null ? null : data.getTaxPastDueDate();
            final boolean forSale = data != null && data.isForSale();
            entries.add(new ClientboundPlayerClaimsPacket.Entry(claim.getUniqueId().toString(), name(claim), typeName(claim.getType()),
                world(claim), (lesser[0] + greater[0]) / 2, lesser[1], (lesser[2] + greater[2]) / 2, claim.getClaimBlocks(),
                this.manager.claimBlockCost(claim) * claim.getClaimBlocks(), this.manager.claimTaxes(claim), owed,
                owed > 0 && due != null ? DATE.format(due) : "", forSale, forSale ? data.getSalePrice() : 0, hasSpawn(claim),
                economy() == null ? 0 : teleportCost(player, claim)));
        }
        final List<UnloadedClaims.Record> unloaded = this.unloadedListed(player, admin);
        for (final UnloadedClaims.Record record : unloaded) {
            final Instant due = record.due();
            final ClientboundPlayerClaimsPacket.Entry entry = new ClientboundPlayerClaimsPacket.Entry(record.id.toString(),
                record.name.isEmpty() ? "Unnamed claim" : record.name, typeName(record.type),
                UnloadedClaims.properties(record).map(WorldProperties::getWorldName).orElse("unknown"),
                (record.lesser[0] + record.greater[0]) / 2, record.lesser[1], (record.lesser[2] + record.greater[2]) / 2, record.blocks(),
                0, 0, record.taxOwed, record.taxOwed > 0 && due != null ? DATE.format(due) : "", record.forSale, record.salePrice,
                record.hasSpawn, -1);
            // GriefDefender reads the claim when its world loads: until then its value and taxes per day can't be worked out
            entry.loaded = false;
            entries.add(entry);
        }
        entries.sort(Comparator.comparing((ClientboundPlayerClaimsPacket.Entry entry) -> entry.world.toLowerCase(Locale.ROOT))
            .thenComparing(entry -> entry.name.toLowerCase(Locale.ROOT)));

        // GriefDefender limits how many claims of each type a player may own, wherever they are
        final List<ClientboundPlayerClaimsPacket.Limit> limits = new ArrayList<>();
        final PlayerData data = core.getPlayerData(player.getWorld().getUniqueId(), player.getUniqueId());
        for (final ClaimType type : admin ? new ClaimType[0] : new ClaimType[] {ClaimTypes.BASIC, ClaimTypes.TOWN}) {
            final int count = (int) owned.stream().filter(claim -> claim.getType() == type).count()
                + (int) unloaded.stream().filter(record -> typeName(record.type).equals(typeName(type))).count();
            limits.add(new ClientboundPlayerClaimsPacket.Limit(typeName(type), count, data == null ? 0 : Math.max(0, data.getCreateClaimLimit(type))));
        }

        final EconomyService service = economy();
        final UniqueAccount account = account(service, player);
        final double balance = account == null ? 0 : account.getBalance(service.getDefaultCurrency()).doubleValue();
        final ClientboundPlayerClaimsPacket packet = new ClientboundPlayerClaimsPacket(account != null, balance, limits, entries, success, message);
        packet.teleportPrompt = teleportPrompt;
        packet.admin = admin;
        packet.canLoadWorlds = canLoadWorlds(player);
        this.network.sendTo(player, packet);
    }
}
