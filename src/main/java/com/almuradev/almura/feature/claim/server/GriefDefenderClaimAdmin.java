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
import com.almuradev.almura.feature.claim.ClaimAdminOption;
import com.almuradev.almura.feature.claim.network.ClaimMessages.AdminValue;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundAdmin;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundAdmin;
import com.almuradev.almura.feature.notification.server.ServerNotifications;
import com.griefdefender.api.GriefDefender;
import com.griefdefender.api.Group;
import com.griefdefender.api.permission.Context;
import com.griefdefender.api.permission.ContextKeys;
import com.griefdefender.api.permission.PermissionResult;
import com.griefdefender.api.permission.option.Option;
import com.griefdefender.api.permission.option.Options;
import net.luckperms.api.node.types.MetaNode;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Admin Control on the server: GriefDefender's options for a LuckPerms group, for all claims or one claim type, read and set through
 * GriefDefender (which keeps them as the group's LuckPerms meta, {@code gd_claim_default} giving the claim type). Only GriefDefender
 * administrators may see or change them.
 */
final class GriefDefenderClaimAdmin {

    private static final String TITLE = "Admin Control";
    // GriefDefender's value that takes an option away
    private static final String UNSET = "undefined";
    // How long LuckPerms gets to save a change before the window is told it may not have
    private static final long WAIT_SECONDS = 5;

    private GriefDefenderClaimAdmin() {
    }

    static void handle(final ServerPlayer player, final ServerboundAdmin message) {
        if (!RuntimePermissions.has(player, GriefDefenderClaims.ADMIN_PERMISSION)) {
            ServerNotifications.sendPopup(player, TITLE, "Only GriefDefender administrators can use Admin Control.", 3);
            return;
        }
        final List<String> groups = ClaimDefaults.groups();
        if (groups.isEmpty()) {
            ServerNotifications.sendPopup(player, TITLE, "Admin Control needs LuckPerms, which this server doesn't have.", 4);
            return;
        }
        final String groupName = groups.stream().filter(name -> name.equalsIgnoreCase(message.group())).findFirst()
            .orElse(groups.contains("default") ? "default" : groups.get(0));
        final String scope = List.of(ClaimAdminOption.SCOPES).contains(message.scope()) ? message.scope() : ClaimAdminOption.ALL;
        final Group group = GriefDefender.getCore().getGroup(groupName);
        if (group == null) {
            send(player, groups, groupName, scope, List.of(), "GriefDefender doesn't know the group " + groupName + ".", true);
            return;
        }

        final List<String> failed = new ArrayList<>();
        final List<CompletableFuture<Boolean>> saves = new ArrayList<>();
        for (final Map.Entry<String, String> change : message.changes().entrySet()) {
            final ClaimAdminOption option = ClaimAdminOption.byId(change.getKey());
            final Option<?> gdOption = option == null ? null : option(option);
            if (gdOption == null || (gdOption.isGlobal() && !ClaimAdminOption.ALL.equals(scope))) {
                continue;
            }
            final String value = change.getValue().strip();
            final String error = value.isEmpty() ? null : validate(gdOption, value);
            if (error != null) {
                failed.add(option.label + ": " + error);
                continue;
            }
            Almura.LOGGER.info("{} set GriefDefender option {} to {} for group {} ({})", player.getScoreboardName(), option.id,
                value.isEmpty() ? "its default" : value, groupName, ClaimAdminOption.scopeLabel(scope));
            // All claim types is kept with no claim type, as GriefDefender reads it; a global one beside it (read only on the default group)
            // goes, so it doesn't look like it counts
            final String key = gdOption.getPermission();
            final boolean allTypes = ClaimAdminOption.ALL.equals(scope);
            final MetaNode own = LuckPermsClaimOptions.ownNode(groupName, key, scope);
            final MetaNode ignored = allTypes ? LuckPermsClaimOptions.ignoredNode(groupName, key) : null;
            if (ignored != null) {
                saved(LuckPermsClaimOptions.remove(groupName, ignored), key, groupName);
            }
            final CompletableFuture<Boolean> save;
            if (value.isEmpty()) {
                save = own == null ? CompletableFuture.completedFuture(true) : saved(LuckPermsClaimOptions.remove(groupName, own), key, groupName);
            } else if (allTypes) {
                save = saved(LuckPermsClaimOptions.setOwn(groupName, key, value), key, groupName);
            } else {
                save = set(gdOption, group, value, contexts(scope));
            }
            saves.add(save.thenApply(saved -> {
                if (!saved) {
                    synchronized (failed) {
                        failed.add(option.label + ": GriefDefender refused it");
                    }
                }
                return saved;
            }));
        }
        if (saves.isEmpty()) {
            sendValues(player, groups, group, groupName, scope, failed, 0);
            return;
        }
        // LuckPerms saves off the server thread; the values are read back once it has
        final MinecraftServer server = player.level().getServer();
        CompletableFuture.allOf(saves.toArray(CompletableFuture[]::new)).orTimeout(WAIT_SECONDS, TimeUnit.SECONDS)
            .whenComplete((ignored, thrown) -> server.execute(() -> {
                if (thrown != null) {
                    synchronized (failed) {
                        failed.add("LuckPerms didn't save in time; reopen to check");
                    }
                }
                final int changed = (int) saves.stream().filter(save -> save.isDone() && !save.isCompletedExceptionally() && save.join()).count();
                if (!player.hasDisconnected()) {
                    sendValues(player, groups, group, groupName, scope, failed, changed);
                }
            }));
    }

    private static void sendValues(final ServerPlayer player, final List<String> groups, final Group group, final String groupName,
        final String scope, final List<String> failed, final int changed) {
        final List<AdminValue> values = new ArrayList<>();
        for (final ClaimAdminOption option : ClaimAdminOption.values()) {
            final Option<?> gdOption = option(option);
            if (gdOption == null) {
                continue;
            }
            final String key = gdOption.getPermission();
            final String read = gdOption.isGlobal() ? ClaimAdminOption.ALL : scope;
            final boolean all = ClaimAdminOption.ALL.equals(read);
            // As GriefDefender looks: the group (with its parents) with no claim type or with this one, then the default group's global
            final String own = text(meta(LuckPermsClaimOptions.ownNode(groupName, key, read)));
            final String inherited = text(LuckPermsClaimOptions.resolved(groupName, key, read));
            final String ownAll = all ? "" : text(meta(LuckPermsClaimOptions.ownNode(groupName, key, ClaimAdminOption.ALL)));
            final String fallback = text(LuckPermsClaimOptions.defaultValue(key));
            final String ignored = all ? text(meta(LuckPermsClaimOptions.ignoredNode(groupName, key))) : "";
            final String effective, source;
            if (!own.isEmpty()) {
                effective = own;
                source = "this group";
            } else if (!inherited.isEmpty()) {
                effective = inherited;
                source = !ownAll.isEmpty() && ownAll.equals(inherited) ? "all types" : "parent group";
            } else if (!fallback.isEmpty()) {
                effective = fallback;
                source = "default group";
            } else {
                effective = "";
                source = "not set";
            }
            // For all claim types, the values set for single claim types too: they win for those claims, so "not set" alone would mislead
            final List<String> byType = new ArrayList<>();
            if (all && !gdOption.isGlobal()) {
                for (int i = 1; i < ClaimAdminOption.SCOPES.length; i++) {
                    final String type = ClaimAdminOption.SCOPES[i];
                    final String typeValue = text(LuckPermsClaimOptions.resolved(groupName, key, type));
                    if (!typeValue.isEmpty() && !typeValue.equals(effective)) {
                        byType.add(ClaimAdminOption.scopeLabel(type).replace(" claims", "") + " " + option.show(typeValue));
                    }
                }
            }
            values.add(new AdminValue(option.id, own, effective, source, gdOption.isGlobal(), String.join(", ", byType),
                option.show(ignored)));
        }
        final String result;
        if (!failed.isEmpty()) {
            result = String.join("; ", failed);
        } else if (changed > 0) {
            result = "Saved " + changed + (changed == 1 ? " option" : " options") + " for " + groupName + ".";
        } else {
            result = "";
        }
        send(player, groups, groupName, scope, values, result, !failed.isEmpty());
    }

    private static void send(final ServerPlayer player, final List<String> groups, final String group, final String scope,
        final List<AdminValue> values, final String message, final boolean error) {
        PacketDistributor.sendToPlayer(player, new ClientboundAdmin(groups, group, scope, values, message, error));
    }

    /**
     * A new, changeable set each time: GriefDefender adds the server's context to the set it's given.
     */
    private static Set<Context> contexts(final String scope) {
        final Set<Context> contexts = new HashSet<>();
        if (!ClaimAdminOption.ALL.equals(scope)) {
            contexts.add(new Context(ContextKeys.CLAIM_DEFAULT, scope));
        }
        return contexts;
    }

    private static @Nullable String meta(final @Nullable MetaNode node) {
        return node == null ? null : node.getMetaValue();
    }

    /**
     * A LuckPerms save as a success flag, logged when it fails.
     */
    private static CompletableFuture<Boolean> saved(final CompletableFuture<Void> save, final String key, final String group) {
        return save.handle((ignored, thrown) -> {
            if (thrown != null) {
                Almura.LOGGER.warn("Couldn't change GriefDefender option {} for group {}", key, group, thrown);
                return false;
            }
            return true;
        });
    }

    private static CompletableFuture<Boolean> set(final Option<?> option, final Group group, final String value, final Set<Context> contexts) {
        try {
            return GriefDefender.getPermissionManager().setOption(option, group, value, contexts)
                .handle((result, thrown) -> {
                    if (thrown != null) {
                        Almura.LOGGER.warn("Couldn't set GriefDefender option {} for group {}", option.getName(), group.getName(), thrown);
                        return false;
                    }
                    return result == null || result.successful();
                });
        } catch (final RuntimeException e) {
            Almura.LOGGER.warn("Couldn't set GriefDefender option {} for group {}", option.getName(), group.getName(), e);
            return CompletableFuture.completedFuture(false);
        }
    }

    private static @Nullable String validate(final Option<?> gdOption, final String value) {
        try {
            if (gdOption.getAllowedType() == Integer.class) {
                Integer.parseInt(value);
            } else {
                final double number = Double.parseDouble(value);
                if (Double.isNaN(number) || Double.isInfinite(number)) {
                    return "not a number";
                }
            }
        } catch (final NumberFormatException e) {
            return gdOption.getAllowedType() == Integer.class ? "needs a whole number" : "not a number";
        }
        return null;
    }

    private static String text(final @Nullable String value) {
        return value == null || UNSET.equalsIgnoreCase(value) ? "" : value;
    }

    private static @Nullable Option<?> option(final ClaimAdminOption option) {
        return switch (option) {
            case BLOCK_COST -> Options.ECONOMY_BLOCK_COST;
            case SELL_RETURN -> Options.ECONOMY_BLOCK_SELL_RETURN;
            case ABANDON_RETURN -> Options.ABANDON_RETURN_RATIO;
            case TAX_RATE -> Options.TAX_RATE;
            case TELEPORT_COST -> Options.PLAYER_TELEPORT_COST;
            case MIN_SIZE_X -> Options.MIN_SIZE_X;
            case MAX_SIZE_X -> Options.MAX_SIZE_X;
            case MIN_SIZE_Z -> Options.MIN_SIZE_Z;
            case MAX_SIZE_Z -> Options.MAX_SIZE_Z;
            case MIN_SIZE_Y -> Options.MIN_SIZE_Y;
            case MAX_SIZE_Y -> Options.MAX_SIZE_Y;
            case MIN_LEVEL -> Options.MIN_LEVEL;
            case MAX_LEVEL -> Options.MAX_LEVEL;
            case CREATE_LIMIT -> Options.CREATE_LIMIT;
            case MAX_CLAIMABLE -> Options.MAX_CLAIMABLE_BLOCKS;
            case INITIAL_BLOCKS -> Options.INITIAL_BLOCKS;
            case ACCRUED_PER_HOUR -> Options.BLOCKS_ACCRUED_PER_HOUR;
            case MAX_ACCRUED -> Options.MAX_ACCRUED_BLOCKS;
            case EXPIRATION -> Options.EXPIRATION;
            case ABANDON_DELAY -> Options.ABANDON_DELAY;
        };
    }
}
