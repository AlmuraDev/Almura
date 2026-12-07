/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.context.Context;
import net.luckperms.api.context.DefaultContextKeys;
import net.luckperms.api.context.ImmutableContextSet;
import net.luckperms.api.model.PermissionHolder;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.types.MetaNode;
import net.luckperms.api.query.QueryMode;
import net.luckperms.api.query.QueryOptions;
import net.luckperms.api.query.dataorder.DataQueryOrder;
import net.luckperms.api.query.dataorder.DataQueryOrderFunction;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import javax.annotation.Nullable;

/**
 * LuckPerms' groups, for the Trust tab and Admin Control. GriefDefender keeps its options as the groups' LuckPerms meta. GriefDefender 3.0
 * looks an option up on the player (with their groups) with no claim type or the claim's type as a {@code gd_claim_default} context,
 * then on the {@code default} group alone with {@code gd_claim_default=global}: so a group's value for all claim types has no claim-type
 * context, and a {@code global} one counts only on the default group.
 */
final class ClaimGroups {

    static final String CLAIM_DEFAULT = "gd_claim_default", GLOBAL = "global", USER = "user", DEFAULT_GROUP = "default";
    // GriefDefender's own order: transient values (its config defaults) come last on the default group and its own groups
    private static final DataQueryOrderFunction ORDER = identifier -> identifier.getType().equals(PermissionHolder.Identifier.GROUP_TYPE)
        && (identifier.getName().equalsIgnoreCase("default") || identifier.getName().startsWith("griefdefender_"))
        ? DataQueryOrder.TRANSIENT_LAST : DataQueryOrder.TRANSIENT_FIRST;

    private static final Set<String> BOTH = new HashSet<>(Arrays.asList(GLOBAL, USER));

    private ClaimGroups() {
    }

    /**
     * @return LuckPerms' groups that hold players (GriefDefender's own groups hold its defaults), sorted; none without LuckPerms
     */
    static List<String> names() {
        final List<String> names = new ArrayList<>();
        try {
            for (final Group group : LuckPermsProvider.get().getGroupManager().getLoadedGroups()) {
                if (!group.getName().toLowerCase(Locale.ROOT).startsWith("griefdefender")) {
                    names.add(group.getName());
                }
            }
        } catch (final IllegalStateException | NoClassDefFoundError e) {
            return Collections.emptyList();
        }
        Collections.sort(names);
        return names;
    }

    /**
     * @return the meta node a group itself has for an option and claim type ({@link #GLOBAL} for all), not one it inherits; null for
     *     none. For all claim types that is the node with no claim type; on the default group a {@code global} one counts too.
     */
    @Nullable
    static MetaNode ownNode(final String groupName, final String key, final String scope) {
        MetaNode found = null;
        for (final MetaNode node : nodes(groupName, key)) {
            final Set<String> types = types(node);
            if (types == null) {
                continue;
            }
            if (GLOBAL.equals(scope)) {
                if (types.isEmpty()) {
                    return node;
                }
                if (found == null && DEFAULT_GROUP.equalsIgnoreCase(groupName) && isGlobal(types)) {
                    found = node;
                }
            } else if (types.equals(Collections.singleton(scope))) {
                return node;
            }
        }
        return found;
    }

    /**
     * @return a group's value kept as {@code gd_claim_default=global}, which GriefDefender 3.0 reads only on the default group; null for
     *     none, and always for the default group
     */
    @Nullable
    static MetaNode ignoredNode(final String groupName, final String key) {
        if (DEFAULT_GROUP.equalsIgnoreCase(groupName)) {
            return null;
        }
        for (final MetaNode node : nodes(groupName, key)) {
            final Set<String> types = types(node);
            if (types != null && isGlobal(types)) {
                return node;
            }
        }
        return null;
    }

    /**
     * @return the value a group (with its parents) has for an option, as GriefDefender's first look finds it: for all claim types
     *     ({@link #GLOBAL}) with no claim type, else with the claim type (where a value with no claim type also counts); null for none
     */
    @Nullable
    static String resolved(final String groupName, final String key, final String scope) {
        return query(groupName, key, GLOBAL.equals(scope) ? null : scope);
    }

    /**
     * @return the value GriefDefender falls back to when a player's groups have none: the default group's with
     *     {@code gd_claim_default=global} (where GriefDefender's config defaults are); null for none
     */
    @Nullable
    static String defaultValue(final String key) {
        return query(DEFAULT_GROUP, key, GLOBAL);
    }

    /**
     * Gives a group its own value for all claim types (no claim type), in place of any it had, and saves it.
     */
    static CompletableFuture<Void> setOwn(final String groupName, final String key, final String value) {
        final Group group = group(groupName);
        if (group == null) {
            return CompletableFuture.completedFuture(null);
        }
        final MetaNode own = ownNode(groupName, key, GLOBAL);
        if (own != null && types(own) != null && types(own).isEmpty()) {
            group.data().remove(own);
        }
        group.data().add(MetaNode.builder(key, value).build());
        return LuckPermsProvider.get().getGroupManager().saveGroup(group);
    }

    @Nullable
    private static String query(final String groupName, final String key, @Nullable final String type) {
        final Group group = group(groupName);
        if (group == null) {
            return null;
        }
        final LuckPerms luckPerms = LuckPermsProvider.get();
        final String server = luckPerms.getServerName();
        final ImmutableContextSet.Builder contexts = ImmutableContextSet.builder()
            .add(DefaultContextKeys.SERVER_KEY, server == null ? GLOBAL : server);
        if (type != null) {
            contexts.add(CLAIM_DEFAULT, type);
        }
        final QueryOptions query = QueryOptions.builder(QueryMode.CONTEXTUAL)
            .context(contexts.build())
            .option(DataQueryOrderFunction.KEY, ORDER)
            .build();
        return group.getCachedData().getMetaData(query).getMetaValue(key);
    }

    private static List<MetaNode> nodes(final String groupName, final String key) {
        final Group group = group(groupName);
        final List<MetaNode> nodes = new ArrayList<>();
        if (group != null) {
            for (final MetaNode node : group.getNodes(NodeType.META)) {
                if (node.getMetaKey().equalsIgnoreCase(key) && !node.hasExpired()) {
                    nodes.add(node);
                }
            }
        }
        return nodes;
    }

    /**
     * @return a node's claim types (empty for none); null when it has contexts other than those and the server, so isn't one of ours
     */
    @Nullable
    private static Set<String> types(final MetaNode node) {
        final Set<String> types = new HashSet<>();
        for (final Context context : node.getContexts()) {
            if (CLAIM_DEFAULT.equals(context.getKey())) {
                types.add(context.getValue().toLowerCase(Locale.ROOT));
            } else if (!DefaultContextKeys.SERVER_KEY.equals(context.getKey())) {
                return null;
            }
        }
        return types;
    }

    private static boolean isGlobal(final Set<String> types) {
        return !types.isEmpty() && BOTH.containsAll(types) && types.contains(GLOBAL);
    }

    /**
     * Takes a meta node off a group and saves it.
     */
    static CompletableFuture<Void> remove(final String groupName, final MetaNode node) {
        final Group group = group(groupName);
        if (group == null) {
            return CompletableFuture.completedFuture(null);
        }
        group.data().remove(node);
        return LuckPermsProvider.get().getGroupManager().saveGroup(group);
    }

    @Nullable
    private static Group group(final String groupName) {
        try {
            return LuckPermsProvider.get().getGroupManager().getGroup(groupName);
        } catch (final IllegalStateException e) {
            return null;
        }
    }
}
