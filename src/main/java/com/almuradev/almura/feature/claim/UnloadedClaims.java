/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim;

import ninja.leaping.configurate.ConfigurationNode;
import ninja.leaping.configurate.hocon.HoconConfigurationLoader;
import org.slf4j.Logger;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.world.storage.WorldProperties;

import java.io.IOException;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

import javax.annotation.Nullable;

/**
 * The claims of worlds that aren't loaded. GriefDefender reads a world's claims only when the world loads, so its API knows nothing of
 * them until then; these are read from its claim files instead, {@code config/griefdefender/worlds/<mod>/<dimension>/<world>/ClaimData/
 * <type>/<claim id>}. Only top-level admin, basic and town claims are read (subdivisions sit in folders below them), and each file is read
 * again only when it changes.
 */
final class UnloadedClaims {

    private static final String[] TYPES = {"admin", "basic", "town"};

    private final Logger logger;
    private final Map<Path, Cached> cache = new HashMap<>();
    // Files that couldn't be read, so the log says so once rather than at every refresh
    private final Set<Path> unreadable = new HashSet<>();

    UnloadedClaims(final Logger logger) {
        this.logger = logger;
    }

    /**
     * A claim read from its file: its id, name, type (admin, basic or town), owner, world, corners, whether it is a 3D claim and has a
     * spawn point, and its taxes and sale.
     */
    static final class Record {

        final UUID id, owner, world;
        final String name, type, taxDue;
        final int[] lesser, greater;
        final boolean cuboid, hasSpawn, forSale;
        final double taxOwed, salePrice;

        Record(final UUID id, final UUID owner, final UUID world, final String name, final String type, final int[] lesser, final int[] greater,
            final boolean cuboid, final boolean hasSpawn, final double taxOwed, final String taxDue, final boolean forSale, final double salePrice) {
            this.id = id;
            this.owner = owner;
            this.world = world;
            this.name = name;
            this.type = type;
            this.lesser = lesser;
            this.greater = greater;
            this.cuboid = cuboid;
            this.hasSpawn = hasSpawn;
            this.taxOwed = taxOwed;
            this.taxDue = taxDue;
            this.forSale = forSale;
            this.salePrice = salePrice;
        }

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
        @Nullable
        Instant due() {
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

    private static final class Cached {

        final long modified;
        @Nullable final Record record;

        Cached(final long modified, @Nullable final Record record) {
            this.modified = modified;
            this.record = record;
        }
    }

    /**
     * The admin claims of the worlds that aren't loaded.
     */
    List<Record> admin() {
        return this.read(Record::isAdmin);
    }

    /**
     * The player's basic and town claims in the worlds that aren't loaded.
     */
    List<Record> owned(final UUID player) {
        return this.read(record -> !record.isAdmin() && player.equals(record.owner));
    }

    @Nullable
    Record find(final String id, final Predicate<Record> filter) {
        return this.read(filter).stream().filter(record -> record.id.toString().equals(id)).findFirst().orElse(null);
    }

    private List<Record> read(final Predicate<Record> filter) {
        final List<Record> records = new ArrayList<>();
        final Path worlds = directory().resolve("worlds");
        if (!Files.isDirectory(worlds)) {
            return records;
        }
        final Set<Path> seen = new HashSet<>();
        // worlds/<mod>/<dimension>/<world>
        try (Stream<Path> folders = Files.walk(worlds, 3)) {
            folders.filter(folder -> worlds.relativize(folder).getNameCount() == 3 && Files.isDirectory(folder)).forEach(folder -> {
                for (final String type : TYPES) {
                    final Path claims = folder.resolve("ClaimData").resolve(type);
                    if (!Files.isDirectory(claims)) {
                        continue;
                    }
                    try (Stream<Path> files = Files.list(claims)) {
                        files.filter(Files::isRegularFile).forEach(file -> {
                            seen.add(file);
                            final Record record = this.record(file);
                            if (record != null && !loaded(record.world) && exists(record.world) && filter.test(record)) {
                                records.add(record);
                            }
                        });
                    } catch (final IOException e) {
                        this.logger.warn("Couldn't list GriefDefender claims in " + claims, e);
                    }
                }
            });
        } catch (final IOException e) {
            this.logger.warn("Couldn't list GriefDefender's worlds in " + worlds, e);
        }
        // Forget the files that are gone
        this.cache.keySet().retainAll(seen);
        this.unreadable.retainAll(seen);
        return records;
    }

    @Nullable
    private Record record(final Path file) {
        final long modified;
        try {
            modified = Files.getLastModifiedTime(file).toMillis();
        } catch (final IOException e) {
            return null;
        }
        final Cached cached = this.cache.get(file);
        if (cached != null && cached.modified == modified) {
            return cached.record;
        }
        Record record = null;
        try {
            record = parse(file);
            this.unreadable.remove(file);
        } catch (final IOException | RuntimeException e) {
            if (this.unreadable.add(file)) {
                this.logger.warn("Couldn't read the GriefDefender claim file " + file + ": " + e.getMessage());
            }
        }
        this.cache.put(file, new Cached(modified, record));
        return record;
    }

    @Nullable
    private static Record parse(final Path file) throws IOException {
        final ConfigurationNode root = HoconConfigurationLoader.builder().setPath(file).build().load().getNode("GriefDefender");
        if (root.isVirtual()) {
            return null;
        }
        final String type = root.getNode("claim-type").getString("").toLowerCase(Locale.ROOT);
        if (!"admin".equals(type) && !"basic".equals(type) && !"town".equals(type)) {
            return null;
        }
        final UUID id = uuid(file.getFileName().toString());
        final UUID owner = uuid(root.getNode("owner-uuid").getString(""));
        final UUID world = uuid(root.getNode("world-uuid").getString(""));
        final int[] lesser = corner(root.getNode("lesser-boundary-corner").getString(""));
        final int[] greater = corner(root.getNode("greater-boundary-corner").getString(""));
        if (id == null || world == null || lesser == null || greater == null) {
            return null;
        }
        final ConfigurationNode economy = root.getNode("economyData");
        final double owed = Math.max(0, economy.getNode("tax-balance").getDouble(0));
        final boolean forSale = economy.getNode("for-sale").getBoolean(false);
        return new Record(id, owner, world, name(root.getNode("claim-name").getString("")), type, lesser, greater,
            root.getNode("cuboid").getBoolean(false), !root.getNode("claim-spawn").getString("").isEmpty(), owed,
            owed > 0 ? economy.getNode("tax-past-due-date").getString("") : "", forSale, forSale ? economy.getNode("sale-price").getDouble(0) : 0);
    }

    /**
     * The claim's name without its colour codes ({@code &} or {@code §}), as GriefDefender shows names in plain text.
     */
    private static String name(final String name) {
        return name.replaceAll("(?i)[&§][0-9a-fk-or]", "").trim();
    }

    @Nullable
    private static UUID uuid(final String text) {
        try {
            return UUID.fromString(text.trim());
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * A corner as GriefDefender writes it, {@code "x;y;z"}.
     */
    @Nullable
    private static int[] corner(final String text) {
        final String[] parts = text.split(";");
        if (parts.length != 3) {
            return null;
        }
        try {
            return new int[] {Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()), Integer.parseInt(parts[2].trim())};
        } catch (final NumberFormatException e) {
            return null;
        }
    }

    private static boolean loaded(final UUID world) {
        return Sponge.getServer().getWorld(world).isPresent();
    }

    private static boolean exists(final UUID world) {
        return Sponge.getServer().getWorldProperties(world).isPresent();
    }

    static Optional<WorldProperties> properties(final Record record) {
        return Sponge.getServer().getWorldProperties(record.world);
    }

    /**
     * GriefDefender's config folder, where its claim files are.
     */
    private static Path directory() {
        return Sponge.getPluginManager().getPlugin("griefdefender")
            .map(plugin -> Sponge.getConfigManager().getPluginConfig(plugin).getDirectory())
            .orElseGet(() -> Sponge.getGame().getGameDirectory().resolve("config").resolve("griefdefender"));
    }
}
