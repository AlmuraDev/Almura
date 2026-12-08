/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.server;

import com.almuradev.almura.Almura;
import com.almuradev.almura.feature.economy.Economy;
import com.griefdefender.api.Core;
import com.griefdefender.api.GriefDefender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.loading.FMLPaths;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The claims of worlds that aren't loaded, as 3.5's {@code UnloadedClaims}. GriefDefender reads a world's claims only when the world loads,
 * so its API knows nothing of them until then; these are read from its claim files instead,
 * {@code config/griefdefender/worlds/<namespace>/<world>/ClaimData/<type>/<claim id>}. A claim's world is the one its file's
 * {@code world-uuid} names in GriefDefender's {@code world_uuid.conf} (the folders only when that doesn't have it). Only top-level admin,
 * basic and town claims are read, and each file is read again only when it changes. Needs Sponge, which loads worlds; without it none are
 * listed.
 */
final class GriefDefenderUnloadedClaims {

    private static final String[] TYPES = {"admin", "basic", "town"};
    // A setting on a line of its own in a claim file, key=value, as GriefDefender writes them
    private static final Pattern SETTING = Pattern.compile("^\\s*([a-z-]+)\\s*=\\s*(.*?)\\s*$");
    // A world in world_uuid.conf: "namespace:path"=uuid
    private static final Pattern WORLD = Pattern.compile("^\\s*\"?([a-z0-9_.-]+:[a-z0-9_./-]+)\"?\\s*=\\s*\"?([0-9a-fA-F-]{36})\"?\\s*$");

    private static final Map<Path, Cached> cache = new HashMap<>();
    // Files that couldn't be read, so the log says so once rather than at every refresh
    private static final Set<Path> unreadable = new HashSet<>();

    private GriefDefenderUnloadedClaims() {
    }

    /**
     * A claim read from its file: its id, name, type (admin, basic or town), owner, world (GriefDefender's id and its key), corners, whether it is a 3D claim and has a
     * spawn point, and its taxes and sale.
     */
    record Record(UUID id, @Nullable UUID owner, @Nullable UUID worldId, String world, String name, String type, int[] lesser,
        int[] greater, boolean cuboid, boolean hasSpawn, double taxOwed, String taxDue, boolean forSale, double salePrice) {

        boolean isAdmin() {
            return "admin".equals(this.type);
        }

        /**
         * Its size in blocks: a 3D claim's volume, or the area of a 2D one.
         */
        int blocks() {
            final long width = this.greater[0] - this.lesser[0] + 1L, length = this.greater[2] - this.lesser[2] + 1L;
            final long blocks = this.cuboid ? width * length * (this.greater[1] - this.lesser[1] + 1L) : width * length;
            return (int) Math.min(Integer.MAX_VALUE, Math.max(0, blocks));
        }

        /**
         * When the taxes it owes fell due, or null when it owes none or the date can't be read.
         */
        @Nullable Instant due() {
            if (this.taxDue.isEmpty()) {
                return null;
            }
            try {
                return Instant.parse(this.taxDue);
            } catch (final DateTimeParseException e) {
                return null;
            }
        }
    }

    private record Cached(long modified, @Nullable Record record) {
    }

    /**
     * The admin claims of the worlds that aren't loaded.
     */
    static List<Record> admin(final MinecraftServer server) {
        return read(server, Record::isAdmin);
    }

    /**
     * The player's basic and town claims in the worlds that aren't loaded.
     */
    static List<Record> owned(final MinecraftServer server, final UUID player) {
        return read(server, record -> !record.isAdmin() && player.equals(record.owner()));
    }

    static @Nullable Record find(final MinecraftServer server, final String id, final Predicate<Record> filter) {
        return read(server, filter).stream().filter(record -> record.id().toString().equals(id)).findFirst().orElse(null);
    }

    private static List<Record> read(final MinecraftServer server, final Predicate<Record> filter) {
        final List<Record> records = new ArrayList<>();
        final Path worlds = FMLPaths.CONFIGDIR.get().resolve("griefdefender").resolve("worlds");
        if (!Economy.available() || !Files.isDirectory(worlds)) {
            return records;
        }
        final Path griefDefender = worlds.getParent();
        final Map<UUID, String> keys = worldKeys(griefDefender.resolve("world_uuid.conf"));
        final Set<UUID> loaded = new HashSet<>();
        final Set<String> loadedKeys = new HashSet<>();
        final Core core = GriefDefender.getCore();
        for (final ServerLevel level : server.getAllLevels()) {
            loadedKeys.add(level.dimension().identifier().toString());
            final UUID id = core == null ? null : core.getWorldUniqueId(level);
            if (id != null) {
                loaded.add(id);
            }
        }
        final Set<Path> seen = new HashSet<>();
        // The worlds' folders, worlds/<namespace>/<world>, are the ones with claims in them
        try (Stream<Path> folders = Files.walk(worlds, 3)) {
            folders.filter(folder -> Files.isDirectory(folder.resolve("ClaimData"))).forEach(folder -> {
                final Path relative = worlds.relativize(folder);
                final String folderKey = relative.getNameCount() >= 2
                    ? relative.getName(0) + ":" + relative.subpath(1, relative.getNameCount()).toString().replace('\\', '/')
                    : relative.toString();
                for (final String type : TYPES) {
                    final Path claims = folder.resolve("ClaimData").resolve(type);
                    if (!Files.isDirectory(claims)) {
                        continue;
                    }
                    try (Stream<Path> files = Files.list(claims)) {
                        files.filter(Files::isRegularFile).forEach(file -> {
                            seen.add(file);
                            final Record record = record(file, keys, folderKey);
                            if (record == null || filter.negate().test(record)
                                || (record.worldId() != null ? loaded.contains(record.worldId()) : loadedKeys.contains(record.world()))
                                || !SpongeClaimWorlds.exists(record.world())) {
                                return;
                            }
                            records.add(record);
                        });
                    } catch (final IOException e) {
                        Almura.LOGGER.warn("Couldn't list GriefDefender claims in {}", claims, e);
                    }
                }
            });
        } catch (final IOException | RuntimeException e) {
            Almura.LOGGER.warn("Couldn't list GriefDefender's worlds in {}", worlds, e);
        }
        // Forget the files that are gone, or whose worlds have loaded
        cache.keySet().retainAll(seen);
        unreadable.retainAll(seen);
        return records;
    }

    /**
     * GriefDefender's ids for the worlds, by world key, from its {@code world_uuid.conf}: uuid to key.
     */
    private static Map<UUID, String> worldKeys(final Path file) {
        final Map<UUID, String> keys = new HashMap<>();
        if (!Files.isRegularFile(file)) {
            return keys;
        }
        try {
            for (final String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                final Matcher matcher = WORLD.matcher(line);
                if (matcher.matches()) {
                    final UUID id = uuid(matcher.group(2));
                    if (id != null) {
                        keys.put(id, matcher.group(1));
                    }
                }
            }
        } catch (final IOException | RuntimeException e) {
            Almura.LOGGER.warn("Couldn't read GriefDefender's world ids from {}", file, e);
        }
        return keys;
    }

    private static @Nullable Record record(final Path file, final Map<UUID, String> keys, final String folderKey) {
        final long modified;
        try {
            modified = Files.getLastModifiedTime(file).toMillis();
        } catch (final IOException e) {
            return null;
        }
        final Cached cached = cache.get(file);
        if (cached != null && cached.modified() == modified) {
            return withWorld(cached.record(), keys, folderKey);
        }
        Record record = null;
        try {
            record = parse(file);
            unreadable.remove(file);
        } catch (final IOException | RuntimeException e) {
            if (unreadable.add(file)) {
                Almura.LOGGER.warn("Couldn't read the GriefDefender claim file {}: {}", file, e.getMessage());
            }
        }
        cache.put(file, new Cached(modified, record));
        return withWorld(record, keys, folderKey);
    }

    /**
     * The record with its world's key: the one GriefDefender has for its world id, otherwise its folders'.
     */
    private static @Nullable Record withWorld(final @Nullable Record record, final Map<UUID, String> keys, final String folderKey) {
        if (record == null) {
            return null;
        }
        final String world = record.worldId() == null ? folderKey : keys.getOrDefault(record.worldId(), folderKey);
        return new Record(record.id(), record.owner(), record.worldId(), world, record.name(), record.type(), record.lesser(),
            record.greater(), record.cuboid(), record.hasSpawn(), record.taxOwed(), record.taxDue(), record.forSale(), record.salePrice());
    }

    /**
     * Reads the settings the window needs from the claim's file, GriefDefender's HOCON. Each is on a line of its own, and none of them is
     * named the same as another setting in the file, so the first of each name is the one.
     */
    private static @Nullable Record parse(final Path file) throws IOException {
        final Map<String, String> settings = new HashMap<>();
        for (final String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            final Matcher matcher = SETTING.matcher(line);
            if (matcher.matches()) {
                settings.putIfAbsent(matcher.group(1), unquote(matcher.group(2)));
            }
        }
        final String type = settings.getOrDefault("claim-type", "").toLowerCase(Locale.ROOT);
        if (!"admin".equals(type) && !"basic".equals(type) && !"town".equals(type)) {
            return null;
        }
        final UUID id = uuid(file.getFileName().toString());
        final int[] lesser = corner(settings.getOrDefault("lesser-boundary-corner", ""));
        final int[] greater = corner(settings.getOrDefault("greater-boundary-corner", ""));
        if (id == null || lesser == null || greater == null) {
            return null;
        }
        final double owed = Math.max(0, number(settings.get("tax-balance")));
        final boolean forSale = Boolean.parseBoolean(settings.getOrDefault("for-sale", "false"));
        return new Record(id, uuid(settings.getOrDefault("owner-uuid", "")), uuid(settings.getOrDefault("world-uuid", "")), "", name(settings.getOrDefault("claim-name", "")), type,
            lesser, greater, Boolean.parseBoolean(settings.getOrDefault("cuboid", "false")),
            !settings.getOrDefault("claim-spawn", "").isEmpty(), owed, owed > 0 ? settings.getOrDefault("tax-past-due-date", "") : "",
            forSale, forSale ? number(settings.get("sale-price")) : 0);
    }

    private static String unquote(final String value) {
        return value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"") ? value.substring(1, value.length() - 1) : value;
    }

    private static double number(final @Nullable String value) {
        if (value == null) {
            return 0;
        }
        try {
            return Double.parseDouble(value);
        } catch (final NumberFormatException e) {
            return 0;
        }
    }

    /**
     * The claim's name without its colour codes (an ampersand or a section sign), as GriefDefender shows names in plain text.
     */
    private static String name(final String name) {
        return name.replaceAll("(?i)[&\\u00a7][0-9a-fk-or]", "").strip();
    }

    private static @Nullable UUID uuid(final String text) {
        try {
            return UUID.fromString(text.strip());
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * A corner as GriefDefender writes it, {@code "x;y;z"}.
     */
    private static int @Nullable [] corner(final String text) {
        final String[] parts = text.split(";");
        if (parts.length != 3) {
            return null;
        }
        try {
            return new int[] {Integer.parseInt(parts[0].strip()), Integer.parseInt(parts[1].strip()), Integer.parseInt(parts[2].strip())};
        } catch (final NumberFormatException e) {
            return null;
        }
    }
}
