/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim;

import com.almuradev.almura.feature.claim.network.ClientboundClaimAdminPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimAdminPacket;
import com.almuradev.almura.shared.network.NetworkConfig;
import com.griefdefender.api.GriefDefender;
import com.griefdefender.api.Group;
import com.griefdefender.api.permission.Context;
import com.griefdefender.api.permission.ContextKeys;
import com.griefdefender.api.permission.PermissionResult;
import com.griefdefender.api.permission.option.Option;
import com.griefdefender.api.permission.option.Options;
import net.luckperms.api.node.types.MetaNode;
import org.slf4j.Logger;
import org.spongepowered.api.entity.living.player.Player;
import org.spongepowered.api.network.ChannelBinding;
import org.spongepowered.api.network.ChannelId;
import org.spongepowered.api.plugin.PluginContainer;
import org.spongepowered.api.scheduler.Task;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.inject.Singleton;

/**
 * Admin Control on the server: GriefDefender's options for a LuckPerms group, for all claims or one claim type, read and set through
 * GriefDefender (which keeps them as the group's LuckPerms meta, {@code gd_claim_default} giving the claim type). Only GriefDefender
 * administrators may see or change them. Only bound when GriefDefender is installed.
 */
@Singleton
public final class ServerClaimAdmin {

    private static final String TITLE = "Admin Control";
    // GriefDefender's value that takes an option away
    private static final String UNSET = "undefined";
    // How long LuckPerms gets to save a change before the window is told it may not have
    private static final long WAIT_SECONDS = 5;

    private final ChannelBinding.IndexedMessageChannel network;
    private final ServerClaimBuilder builder;
    private final PluginContainer container;
    private final Logger logger;

    @Inject
    public ServerClaimAdmin(@ChannelId(NetworkConfig.CHANNEL) final ChannelBinding.IndexedMessageChannel network,
        final ServerClaimBuilder builder, final PluginContainer container, final Logger logger) {
        this.network = network;
        this.builder = builder;
        this.container = container;
        this.logger = logger;
    }

    public void handle(final Player player, final ServerboundClaimAdminPacket message) {
        if (!ServerClaimBuilder.admin(player)) {
            this.builder.popup(player, "Only GriefDefender administrators can use Admin Control.", 3);
            return;
        }
        final List<String> groups = ClaimGroups.names();
        if (groups.isEmpty()) {
            this.builder.popup(player, "Admin Control needs LuckPerms groups, and none were found.", 4);
            return;
        }
        String groupName = groups.contains("default") ? "default" : groups.get(0);
        for (final String known : groups) {
            if (known.equalsIgnoreCase(message.group)) {
                groupName = known;
            }
        }
        final String scope = ClaimAdminOption.isScope(message.scope) ? message.scope : ClaimAdminOption.ALL;
        final Group group = GriefDefender.getCore().getGroup(groupName);
        if (group == null) {
            this.send(player, groups, groupName, scope, Collections.emptyList(), "GriefDefender doesn't know the group " + groupName + ".", true);
            return;
        }

        final List<String> failed = Collections.synchronizedList(new ArrayList<>());
        final List<CompletableFuture<Boolean>> saves = new ArrayList<>();
        for (final Map.Entry<String, String> change : message.changes.entrySet()) {
            final ClaimAdminOption option = ClaimAdminOption.byId(change.getKey());
            final Option<?> gdOption = option == null ? null : option(option);
            if (gdOption == null || (gdOption.isGlobal() && !ClaimAdminOption.ALL.equals(scope))) {
                continue;
            }
            final String value = change.getValue().trim();
            final String error = value.isEmpty() ? null : validate(gdOption, value);
            if (error != null) {
                failed.add(option.label + ": " + error);
                continue;
            }
            this.logger.info(player.getName() + " set GriefDefender option " + option.id + " to " + (value.isEmpty() ? "its default" : value)
                + " for group " + groupName + " (" + ClaimAdminOption.scopeLabel(scope) + ")");
            // All claim types is kept with no claim type, as GriefDefender 3.0 reads it; a global one beside it (read only on the default
            // group) goes, so it doesn't look like it counts
            final String key = gdOption.getPermission();
            final boolean allTypes = ClaimAdminOption.ALL.equals(scope);
            final MetaNode own = ClaimGroups.ownNode(groupName, key, scope);
            final MetaNode ignored = allTypes ? ClaimGroups.ignoredNode(groupName, key) : null;
            if (ignored != null) {
                this.remove(groupName, ignored);
            }
            final CompletableFuture<Boolean> save;
            if (value.isEmpty()) {
                save = own == null ? CompletableFuture.completedFuture(true) : this.remove(groupName, own);
            } else if (allTypes) {
                save = this.setOwn(groupName, key, value);
            } else {
                save = this.set(gdOption, group, value, contexts(scope));
            }
            saves.add(save.thenApply(saved -> {
                if (!saved) {
                    failed.add(option.label + ": GriefDefender refused it");
                }
                return saved;
            }));
        }
        if (saves.isEmpty()) {
            this.sendValues(player, groups, group, groupName, scope, failed, 0);
            return;
        }
        // LuckPerms saves off the server thread; the values are read back on it once it has
        final String shownGroup = groupName;
        final CompletableFuture<Void> all = CompletableFuture.allOf(saves.toArray(new CompletableFuture<?>[0]));
        final Task timeout = Task.builder().delay(WAIT_SECONDS, TimeUnit.SECONDS).execute(() -> all.cancel(false)).submit(this.container);
        all.whenComplete((ignored, thrown) -> Task.builder().execute(() -> {
            timeout.cancel();
            if (thrown != null) {
                failed.add("LuckPerms didn't save in time; reopen to check");
            }
            int changed = 0;
            for (final CompletableFuture<Boolean> save : saves) {
                if (save.isDone() && !save.isCompletedExceptionally() && save.join()) {
                    changed++;
                }
            }
            if (player.isOnline()) {
                this.sendValues(player, groups, group, shownGroup, scope, failed, changed);
            }
        }).submit(this.container));
    }

    private void sendValues(final Player player, final List<String> groups, final Group group, final String groupName, final String scope,
        final List<String> failed, final int changed) {
        final List<ClientboundClaimAdminPacket.Value> values = new ArrayList<>();
        for (final ClaimAdminOption option : ClaimAdminOption.values()) {
            final Option<?> gdOption = option(option);
            if (gdOption == null) {
                continue;
            }
            final String key = gdOption.getPermission();
            final String read = gdOption.isGlobal() ? ClaimAdminOption.ALL : scope;
            final boolean all = ClaimAdminOption.ALL.equals(read);
            // As GriefDefender 3.0 looks: the group (with its parents) with no claim type or with this one, then the default group's global
            final String own = text(meta(ClaimGroups.ownNode(groupName, key, read)));
            final String inherited = text(ClaimGroups.resolved(groupName, key, read));
            final String ownAll = all ? "" : text(meta(ClaimGroups.ownNode(groupName, key, ClaimAdminOption.ALL)));
            final String fallback = text(ClaimGroups.defaultValue(key));
            final String ignored = all ? text(meta(ClaimGroups.ignoredNode(groupName, key))) : "";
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
                    final String typeValue = text(ClaimGroups.resolved(groupName, key, type));
                    if (!typeValue.isEmpty() && !typeValue.equals(effective)) {
                        byType.add(ClaimAdminOption.scopeLabel(type).replace(" claims", "") + " " + option.show(typeValue));
                    }
                }
            }
            values.add(new ClientboundClaimAdminPacket.Value(option.id, own, effective, source, gdOption.isGlobal(), String.join(", ", byType),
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
        this.send(player, groups, groupName, scope, values, result, !failed.isEmpty());
    }

    private void send(final Player player, final List<String> groups, final String group, final String scope,
        final List<ClientboundClaimAdminPacket.Value> values, final String message, final boolean error) {
        this.network.sendTo(player, new ClientboundClaimAdminPacket(groups, group, scope, values, message, error));
    }

    @Nullable
    private static String meta(@Nullable final MetaNode node) {
        return node == null ? null : node.getMetaValue();
    }

    /**
     * A new, changeable set each time, with a single claim type: GriefDefender adds the server's context to the set it's given.
     */
    private static Set<Context> contexts(final String scope) {
        final Set<Context> contexts = new HashSet<>();
        contexts.add(new Context(ContextKeys.CLAIM_DEFAULT, scope));
        return contexts;
    }

    private CompletableFuture<Boolean> setOwn(final String groupName, final String key, final String value) {
        try {
            return ClaimGroups.setOwn(groupName, key, value).handle((ignored, thrown) -> {
                if (thrown != null) {
                    this.logger.warn("Couldn't set GriefDefender option " + key + " for group " + groupName, thrown);
                    return false;
                }
                return true;
            });
        } catch (final RuntimeException e) {
            this.logger.warn("Couldn't set GriefDefender option " + key + " for group " + groupName, e);
            return CompletableFuture.completedFuture(false);
        }
    }

    private CompletableFuture<Boolean> remove(final String groupName, final MetaNode node) {
        try {
            return ClaimGroups.remove(groupName, node).handle((ignored, thrown) -> {
                if (thrown != null) {
                    this.logger.warn("Couldn't remove GriefDefender option " + node.getMetaKey() + " from group " + groupName, thrown);
                    return false;
                }
                return true;
            });
        } catch (final RuntimeException e) {
            this.logger.warn("Couldn't remove GriefDefender option " + node.getMetaKey() + " from group " + groupName, e);
            return CompletableFuture.completedFuture(false);
        }
    }

    private CompletableFuture<Boolean> set(final Option<?> option, final Group group, final String value, final Set<Context> contexts) {
        try {
            return GriefDefender.getPermissionManager().setOption(option, group, value, contexts)
                .handle((PermissionResult result, Throwable thrown) -> {
                    if (thrown != null) {
                        this.logger.warn("Couldn't set GriefDefender option " + option.getName() + " for group " + group.getName(), thrown);
                        return false;
                    }
                    return result == null || result.successful();
                });
        } catch (final RuntimeException e) {
            this.logger.warn("Couldn't set GriefDefender option " + option.getName() + " for group " + group.getName(), e);
            return CompletableFuture.completedFuture(false);
        }
    }

    @Nullable
    private static String validate(final Option<?> gdOption, final String value) {
        final boolean whole = gdOption.getAllowedType() == Integer.class;
        try {
            if (whole) {
                Integer.parseInt(value);
            } else {
                final double number = Double.parseDouble(value);
                if (Double.isNaN(number) || Double.isInfinite(number)) {
                    return "not a number";
                }
            }
        } catch (final NumberFormatException e) {
            return whole ? "needs a whole number" : "not a number";
        }
        return null;
    }

    private static String text(@Nullable final String value) {
        return value == null || UNSET.equalsIgnoreCase(value) ? "" : value;
    }

    // Looked up on use: until GriefDefender has registered its options, the Options constants are placeholders
    @Nullable
    private static Option<?> option(final ClaimAdminOption option) {
        switch (option) {
            case BLOCK_COST:
                return Options.ECONOMY_BLOCK_COST;
            case SELL_RETURN:
                return Options.ECONOMY_BLOCK_SELL_RETURN;
            case ABANDON_RETURN:
                return Options.ABANDON_RETURN_RATIO;
            case TAX_RATE:
                return Options.TAX_RATE;
            case TELEPORT_COST:
                return Options.PLAYER_TELEPORT_COST;
            case MIN_SIZE_X:
                return Options.MIN_SIZE_X;
            case MAX_SIZE_X:
                return Options.MAX_SIZE_X;
            case MIN_SIZE_Z:
                return Options.MIN_SIZE_Z;
            case MAX_SIZE_Z:
                return Options.MAX_SIZE_Z;
            case MIN_SIZE_Y:
                return Options.MIN_SIZE_Y;
            case MAX_SIZE_Y:
                return Options.MAX_SIZE_Y;
            case MIN_LEVEL:
                return Options.MIN_LEVEL;
            case MAX_LEVEL:
                return Options.MAX_LEVEL;
            case CREATE_LIMIT:
                return Options.CREATE_LIMIT;
            case MAX_CLAIMABLE:
                return Options.MAX_CLAIMABLE_BLOCKS;
            case INITIAL_BLOCKS:
                return Options.INITIAL_BLOCKS;
            case ACCRUED_PER_HOUR:
                return Options.BLOCKS_ACCRUED_PER_HOUR;
            case MAX_ACCRUED:
                return Options.MAX_ACCRUED_BLOCKS;
            case EXPIRATION:
                return Options.EXPIRATION;
            case ABANDON_DELAY:
                return Options.ABANDON_DELAY;
            default:
                return null;
        }
    }
}
