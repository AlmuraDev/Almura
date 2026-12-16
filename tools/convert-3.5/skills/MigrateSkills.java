/*
 * Moves Almura 3.5's Skills experience (Skills for SpongeAPI 7, an H2 1.4 database) into the 4.0 server's Skills database (H2 2).
 *
 * Run with Java 21 or later as a single-file program; see README.md next to this file.
 *
 *   java MigrateSkills.java --source <3.5 server> --server <4.0 server> --backup <folder>
 *   java MigrateSkills.java --source <3.5 server> --server <4.0 server> --out <folder>      (trial: only writes in <folder>)
 *
 * Re-runnable: rows are written by (container, holder, skill), so a second run gives the same database.
 */

import java.io.DataInputStream;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

public final class MigrateSkills {

    private static final String USAGE = String.join("\n",
        "Usage: java MigrateSkills.java --source <3.5 server> --server <4.0 server> (--backup <folder> | --out <folder>) [options]",
        "  --source <dir>        3.5's server folder (config\\skills\\h2.mv.db and the world folder in it); only read",
        "  --server <dir>        4.0's server folder (config\\skills\\skills.conf, its database and skills)",
        "  --backup <dir>        real run: 4.0's database is copied into <dir>\\skills-<time>\\ before it is changed",
        "  --out <dir>           trial run: 4.0's database is copied into <dir> and changed there; the server is not touched",
        "  --world <name>        3.5's main world folder in --source (default: level-name in its server.properties, else Dakara)",
        "  --map <world>=<key>   3.5 world folder to 4.0 world key, or 'skip' (repeatable; added to the defaults)",
        "  --other-worlds <key>  where every other 3.5 world goes (default minecraft:overworld; 'skip' leaves them out)",
        "  --drop <uuid>[,<uuid>]  players left out, and removed from 4.0's database with their offline-mode UUIDs (repeatable)",
        "  --keep-unread         keep 4.0 rows of worlds that use another world's skills (default: remove them, they are never read)",
        "  --names <file>        usercache.json or usernamecache.json with players' names (repeatable; tried first)",
        "  --offline-copies <auto|yes|no>  also write each player under their offline-mode UUID (auto: when 4.0's online-mode=false)",
        "  --existing <replace|keep>  a 4.0 row for the same container, player and skill: replace it (default) or keep it",
        "  --h2-legacy <jar>     H2 1.4 jar (default: found in the server's plugin folders or the Gradle cache)",
        "  --h2 <jar>            H2 2 jar (default: the same, 2.3.232 preferred)");

    // The level formula both versions use (3.5's skills:rs-normal); levels are only reported for it
    private static final String RS_FORMULA = "1/8L(L-1)+75((2^((L-1)/7)-1)/(1-2^(-(1/7))))";

    public static void main(final String[] argv) throws Exception {
        final Args args = new Args(argv);
        if (args.has("help") || !args.has("source") || !args.has("server") || args.has("backup") == args.has("out")) {
            System.out.println(USAGE);
            System.exit(args.has("help") ? 0 : 2);
        }
        final Path source = Path.of(args.get("source")).toAbsolutePath().normalize();
        final Path server = Path.of(args.get("server")).toAbsolutePath().normalize();
        final boolean trial = args.has("out");
        final String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        final Path outDir = trial ? Path.of(args.get("out")).toAbsolutePath().normalize()
            : Path.of(args.get("backup")).toAbsolutePath().normalize().resolve("skills-" + stamp);
        final String existing = args.get("existing", "replace");
        if (!existing.equals("replace") && !existing.equals("keep")) {
            throw new IllegalArgumentException("--existing is replace or keep");
        }
        Files.createDirectories(outDir);
        final Report report = new Report();
        report.line("Skills migration, " + (trial ? "TRIAL into " + outDir : "REAL run on " + server + ", backup in " + outDir));
        report.line("3.5 source: " + source);

        // ---- 3.5
        final Path legacyDb = source.resolve("config/skills/h2.mv.db");
        if (!Files.isRegularFile(legacyDb)) {
            throw new IOException("No 3.5 Skills database at " + legacyDb);
        }
        final String worldName = args.get("world", Common.levelName(source, "Dakara"));
        final Path legacyWorld = source.resolve(worldName);
        final Map<UUID, String> worldFolders = legacyWorlds(legacyWorld);
        report.line("3.5 worlds read from " + legacyWorld + ": " + worldFolders.size());

        // ---- 4.0
        final Path skillsConf = server.resolve("config/skills/skills.conf");
        final String skillsConfText = Files.isRegularFile(skillsConf) ? Files.readString(skillsConf) : "";
        final Path targetBase = databaseBase(server, skillsConfText);
        final Path targetFile = Path.of(targetBase + ".mv.db");
        final Map<String, String> shares = containerShares(skillsConfText);
        final Map<String, SkillDef> skills40 = skills40(server.resolve("config/skills/skills"));
        report.line("4.0 database: " + targetFile + (Files.isRegularFile(targetFile) ? "" : " (not there yet, made new)"));
        report.line("4.0 skills: " + String.join(", ", skills40.keySet()));

        final Map<String, String> worldMap = new LinkedHashMap<>();
        worldMap.put(worldName.toLowerCase(Locale.ROOT), "minecraft:overworld");
        worldMap.put("dim-1", "minecraft:the_nether");
        worldMap.put("dim1", "minecraft:the_end");
        for (final String entry : args.all("map")) {
            final int eq = entry.indexOf('=');
            if (eq <= 0) {
                throw new IllegalArgumentException("--map takes <world>=<key>: " + entry);
            }
            worldMap.put(entry.substring(0, eq).trim().toLowerCase(Locale.ROOT), entry.substring(eq + 1).trim());
        }
        // Every other 3.5 world (and containers whose world is gone) used Dakara's skills
        final String otherWorlds = args.get("other-worlds", "minecraft:overworld");
        final java.util.Set<UUID> drop = new java.util.TreeSet<>();
        for (final String list : args.all("drop")) {
            for (final String id : list.split(",")) {
                if (!id.isBlank()) {
                    drop.add(UUID.fromString(id.trim()));
                }
            }
        }
        final boolean keepUnread = args.has("keep-unread");
        report.line("Other 3.5 worlds go to: " + otherWorlds + "; 4.0 container-share: " + shares.size() + " worlds");
        if (!drop.isEmpty()) {
            report.line("Players dropped (--drop): " + drop);
        }

        final boolean offline = Common.offlineCopies(args.get("offline-copies", "auto"), server, report);
        final Map<UUID, String> names = Common.loadNames(args.all("names"), source, server, report);

        final Path legacyJar = Common.findH2(args.get("h2-legacy", null), server, true);
        final Path currentJar = Common.findH2(args.get("h2", null), server, false);
        report.line("H2 1.4: " + legacyJar);
        report.line("H2 2:   " + currentJar);

        // ---- Read 3.5
        final Path work = outDir.resolve("work");
        Files.createDirectories(work);
        final Path legacyCopy = work.resolve("skills35.mv.db");
        Files.copy(legacyDb, legacyCopy, StandardCopyOption.REPLACE_EXISTING);
        final List<Row> rows = new ArrayList<>();
        try (Connection legacy = Common.open(Common.driver(legacyJar), work.resolve("skills35"), "", "")) {
            final String table = Common.findTable(legacy, "skills_experience");
            try (Statement statement = legacy.createStatement(); ResultSet rs = statement.executeQuery("SELECT * FROM " + table)) {
                while (rs.next()) {
                    rows.add(new Row(Common.uuid(rs.getBytes("container")), Common.uuid(rs.getBytes("holder")), rs.getString("skill"),
                        rs.getBigDecimal("experience").doubleValue(), rs.getTimestamp("created"), rs.getTimestamp("modified")));
                }
            }
        }
        Files.deleteIfExists(legacyCopy);

        // ---- Target
        final Path target;
        if (trial) {
            target = outDir.resolve(targetFile.getFileName().toString());
            if (Files.isRegularFile(targetFile)) {
                Files.copy(targetFile, target, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.deleteIfExists(target);
            }
        } else {
            target = targetFile;
            if (Files.isRegularFile(targetFile)) {
                Files.copy(targetFile, outDir.resolve(targetFile.getFileName().toString()), StandardCopyOption.COPY_ATTRIBUTES);
                report.line("Backed up " + targetFile + " to " + outDir);
            }
        }
        final String targetName = target.getFileName().toString();
        final Path targetDbBase = target.resolveSibling(targetName.substring(0, targetName.length() - ".mv.db".length()));

        // ---- Plan
        final Map<String, int[]> unmappedContainers = new TreeMap<>();
        final Map<String, Double> unmappedContainerXp = new TreeMap<>();
        final Map<String, int[]> unmappedSkills = new TreeMap<>();
        final Map<String, int[]> fromWorld = new TreeMap<>();
        final java.util.Set<UUID> noName = new java.util.TreeSet<>();
        final java.util.Set<UUID> ambiguous = new java.util.HashSet<>();
        final List<String> merged = new ArrayList<>();
        final List<String> overridden = new ArrayList<>();
        int zero = 0, dropped = 0;

        // What each (container, player, skill) gets. A main-world (Dakara) row wins over another world's row for the same player and
        // skill, which is then dropped; between other worlds the higher experience wins; a row only another world had is migrated as
        // the target's value.
        final Map<List<Object>, Planned> direct = new LinkedHashMap<>();
        for (final Row row : rows) {
            if (drop.contains(row.holder)) {
                dropped++;
                continue;
            }
            final String folder = worldFolders.getOrDefault(row.container, "?" + row.container);
            final boolean main = folder.equalsIgnoreCase(worldName);
            String container = worldMap.getOrDefault(folder.toLowerCase(Locale.ROOT), otherWorlds);
            final String label = folder.startsWith("?") ? "unknown world " + row.container : folder;
            if (container.equals("skip")) {
                unmappedContainers.computeIfAbsent(label, k -> new int[1])[0]++;
                unmappedContainerXp.merge(label, row.experience, Double::sum);
                continue;
            }
            container = resolveShare(shares, container);
            final SkillDef skill = skills40.isEmpty() ? new SkillDef(row.skill, 0, null) : skills40.get(row.skill);
            if (skill == null) {
                unmappedSkills.computeIfAbsent(row.skill, k -> new int[1])[0]++;
                continue;
            }
            if (row.experience <= 0) {
                zero++;
                continue;
            }
            fromWorld.computeIfAbsent(label + " -> " + container, k -> new int[1])[0]++;
            final List<Object> key = List.of(container, row.holder, skill.key);
            final Planned now = new Planned(row, label, main);
            final Planned before = direct.get(key);
            if (before == null) {
                direct.put(key, now);
                continue;
            }
            final Planned winner = before.main != now.main ? (before.main ? before : now)
                : (now.row.experience > before.row.experience ? now : before);
            final Planned loser = winner == before ? now : before;
            direct.put(key, winner);
            merged.add("  " + row.holder + " " + skill.key + ": " + loser.world + " " + fmt(loser.row.experience) + " dropped, "
                + winner.world + " " + fmt(winner.row.experience) + " kept in " + container
                + (winner.main != loser.main ? " (" + worldName + " wins)" : " (higher wins)"));
        }
        for (final Map.Entry<List<Object>, Planned> e : direct.entrySet()) {
            if (!e.getValue().main) {
                merged.add("  " + e.getKey().get(1) + " " + e.getKey().get(2) + ": " + e.getValue().world + " " + fmt(e.getValue().row.experience)
                    + " migrated as the " + e.getKey().get(0) + " value (" + worldName + " had none)");
            }
        }

        // Offline-mode copies of the winners; a copy wins over a 3.5 row that already had the offline UUID (3.5 ran online-mode, so
        // that one was never the player's). Offline UUIDs two 3.5 players would share (a name cached for two UUIDs) are left out.
        final Map<List<Object>, Planned> copies = new LinkedHashMap<>();
        if (offline) {
            final Map<UUID, UUID> seen = new HashMap<>();
            for (final Planned p : direct.values()) {
                final String name = names.get(p.row.holder);
                if (name != null && p.row.holder.version() == 4) {
                    final UUID before = seen.putIfAbsent(Common.offlineUuid(name), p.row.holder);
                    if (before != null && !before.equals(p.row.holder)) {
                        ambiguous.add(Common.offlineUuid(name));
                    }
                }
            }
            for (final Map.Entry<List<Object>, Planned> e : direct.entrySet()) {
                final UUID holder = e.getValue().row.holder;
                final String name = names.get(holder);
                if (name == null) {
                    noName.add(holder);
                } else if (holder.version() == 4 && !ambiguous.contains(Common.offlineUuid(name))) {
                    copies.put(List.of(e.getKey().get(0), Common.offlineUuid(name), e.getKey().get(2)), e.getValue());
                }
            }
        }
        final List<Map.Entry<List<Object>, Planned>> planned = new ArrayList<>();
        for (final Map.Entry<List<Object>, Planned> e : direct.entrySet()) {
            final Planned copy = copies.get(e.getKey());
            if (copy != null) {
                overridden.add("  " + e.getKey() + ": " + fmt(e.getValue().row.experience) + " in 3.5 under this offline UUID; it gets "
                    + fmt(copy.row.experience) + " from " + copy.row.holder + " instead");
                continue;
            }
            planned.add(e);
        }
        planned.addAll(copies.entrySet());

        // Holders whose 4.0 rows go: the dropped players and their offline UUIDs
        final java.util.Set<UUID> dropHolders = new java.util.TreeSet<>(drop);
        for (final UUID id : drop) {
            if (names.containsKey(id) && id.version() == 4) {
                dropHolders.add(Common.offlineUuid(names.get(id)));
            }
        }

        // ---- Write
        int written = 0, offlineWritten = 0, inserted = 0, replaced = 0, unchanged = 0, kept = 0;
        final List<String> replacedLines = new ArrayList<>();
        final List<String> removedLines = new ArrayList<>();
        final List<String> unreadLines = new ArrayList<>();
        try (Connection db = Common.open(Common.driver(currentJar), targetDbBase, "", "")) {
            db.setAutoCommit(false);
            try (Statement statement = db.createStatement()) {
                statement.execute("CREATE TABLE IF NOT EXISTS SKILLS_EXPERIENCE ("
                    + "CONTAINER VARCHAR(200) NOT NULL, HOLDER UUID NOT NULL, SKILL VARCHAR(200) NOT NULL, "
                    + "EXPERIENCE DOUBLE PRECISION DEFAULT 0 NOT NULL, CREATED TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL, "
                    + "MODIFIED TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL, PRIMARY KEY (CONTAINER, HOLDER, SKILL))");
            }
            try (PreparedStatement select = db.prepareStatement(
                    "SELECT EXPERIENCE FROM SKILLS_EXPERIENCE WHERE CONTAINER = ? AND HOLDER = ? AND SKILL = ?");
                 PreparedStatement update = db.prepareStatement(
                    "UPDATE SKILLS_EXPERIENCE SET EXPERIENCE = ?, MODIFIED = ? WHERE CONTAINER = ? AND HOLDER = ? AND SKILL = ?");
                 PreparedStatement insert = db.prepareStatement(
                    "INSERT INTO SKILLS_EXPERIENCE (CONTAINER, HOLDER, SKILL, EXPERIENCE, CREATED, MODIFIED) VALUES (?, ?, ?, ?, ?, ?)");
                 PreparedStatement delete = db.prepareStatement(
                    "DELETE FROM SKILLS_EXPERIENCE WHERE CONTAINER = ? AND HOLDER = ? AND SKILL = ?")) {
                // 4.0 rows Skills never reads (their world uses another's skills), and the dropped players' rows
                final List<Object[]> existingRows = new ArrayList<>();
                try (Statement statement = db.createStatement();
                     ResultSet rs = statement.executeQuery("SELECT CONTAINER, HOLDER, SKILL, EXPERIENCE FROM SKILLS_EXPERIENCE ORDER BY CONTAINER, HOLDER, SKILL")) {
                    while (rs.next()) {
                        existingRows.add(new Object[] {rs.getString(1), rs.getObject(2, UUID.class), rs.getString(3), rs.getDouble(4)});
                    }
                }
                for (final Object[] r : existingRows) {
                    final String container = (String) r[0];
                    final UUID holder = (UUID) r[1];
                    final boolean droppedHolder = dropHolders.contains(holder);
                    final boolean unread = shares.containsKey(container);
                    if (!droppedHolder && !unread) {
                        continue;
                    }
                    final String line = "  " + container + " " + holder + " " + r[2] + " " + fmt((Double) r[3])
                        + (droppedHolder ? " (dropped player)" : " (" + container + " uses " + resolveShare(shares, container) + "'s skills)");
                    if (droppedHolder || !keepUnread) {
                        delete.setString(1, container);
                        delete.setObject(2, holder);
                        delete.setString(3, (String) r[2]);
                        delete.executeUpdate();
                        removedLines.add(line);
                    } else {
                        unreadLines.add(line);
                    }
                }

                for (final Map.Entry<List<Object>, Planned> e : planned) {
                    final String container = (String) e.getKey().get(0);
                    final UUID holder = (UUID) e.getKey().get(1);
                    final String skillKey = (String) e.getKey().get(2);
                    final Row row = e.getValue().row;
                    select.setString(1, container);
                    select.setObject(2, holder);
                    select.setString(3, skillKey);
                    Double before = null;
                    try (ResultSet rs = select.executeQuery()) {
                        if (rs.next()) {
                            before = rs.getDouble(1);
                        }
                    }
                    if (before == null) {
                        insert.setString(1, container);
                        insert.setObject(2, holder);
                        insert.setString(3, skillKey);
                        insert.setDouble(4, row.experience);
                        insert.setTimestamp(5, row.created);
                        insert.setTimestamp(6, row.modified);
                        insert.executeUpdate();
                        inserted++;
                    } else if (before == row.experience) {
                        unchanged++;
                    } else if (existing.equals("keep")) {
                        kept++;
                    } else {
                        update.setDouble(1, row.experience);
                        update.setTimestamp(2, row.modified);
                        update.setString(3, container);
                        update.setObject(4, holder);
                        update.setString(5, skillKey);
                        update.executeUpdate();
                        replaced++;
                        replacedLines.add("  " + container + " " + holder + (holder.equals(row.holder) ? "" : " (offline copy of " + row.holder + ")")
                            + " " + skillKey + ": " + fmt(before) + " -> " + fmt(row.experience));
                    }
                    if (holder.equals(row.holder)) {
                        written++;
                    } else {
                        offlineWritten++;
                    }
                }
                db.commit();
            } catch (final Exception e) {
                db.rollback();
                throw e;
            }
        }

        // ---- Report
        final Map<String, Double> xpBySkill = new TreeMap<>();
        final Map<String, Integer> rowsBySkill = new TreeMap<>();
        final Map<String, Integer> cappedBySkill = new TreeMap<>();
        final Map<String, Integer> maxLegacyLevel = new TreeMap<>();
        final java.util.Set<UUID> players = new java.util.HashSet<>();
        for (final Map.Entry<List<Object>, Planned> e : direct.entrySet()) {
            final String skillKey = (String) e.getKey().get(2);
            final double xp = e.getValue().row.experience;
            players.add(e.getValue().row.holder);
            xpBySkill.merge(skillKey, xp, Double::sum);
            rowsBySkill.merge(skillKey, 1, Integer::sum);
            final SkillDef def = skills40.get(skillKey);
            if (def != null && RS_FORMULA.equals(def.formula) && def.maxLevel > 0) {
                final int level = rsLevel(xp, 120);
                maxLegacyLevel.merge(skillKey, level, Math::max);
                if (level > def.maxLevel) {
                    cappedBySkill.merge(skillKey, 1, Integer::sum);
                }
            }
        }
        report.line("");
        report.line("3.5 rows read: " + rows.size() + " (" + rows.stream().map(r -> r.holder).distinct().count() + " players)");
        report.line("Migrated: " + players.size() + " players, " + written + " rows under their 3.5 UUIDs"
            + (offline ? ", " + offlineWritten + " offline-mode copies (" + copies.keySet().stream().map(k -> k.get(1)).distinct().count() + " players)" : ""));
        report.line("Rows: " + inserted + " inserted, " + replaced + " replaced, " + unchanged + " already the same"
            + (kept > 0 ? ", " + kept + " kept (4.0's value differs, --existing keep)" : ""));
        report.line("Left out: " + zero + " rows with 0 experience" + (dropped > 0 ? ", " + dropped + " rows of dropped players" : ""));
        report.line("3.5 rows by world (rows with experience):");
        fromWorld.forEach((k, v) -> report.line("  " + k + ": " + v[0]));
        report.line("");
        report.line("Experience by skill (after merging, without the offline copies):");
        for (final Map.Entry<String, Double> e : xpBySkill.entrySet()) {
            final SkillDef def = skills40.get(e.getKey());
            report.line("  " + e.getKey() + ": " + rowsBySkill.get(e.getKey()) + " rows, total " + fmt(e.getValue())
                + (maxLegacyLevel.containsKey(e.getKey()) ? ", highest 3.5 level " + maxLegacyLevel.get(e.getKey()) : "")
                + (cappedBySkill.containsKey(e.getKey()) ? ", " + cappedBySkill.get(e.getKey()) + " above 4.0's max level "
                + (def == null ? "?" : def.maxLevel) + " (experience kept, shown at the max)" : ""));
        }
        report.line("");
        report.line("Rows of other 3.5 worlds (dropped or merged): " + (merged.isEmpty() ? "none" : ""));
        merged.forEach(report::line);
        report.line("Left-out 3.5 worlds (--map ...=skip or --other-worlds skip): " + (unmappedContainers.isEmpty() ? "none" : ""));
        for (final Map.Entry<String, int[]> e : unmappedContainers.entrySet()) {
            report.line("  " + e.getKey() + ": " + e.getValue()[0] + " rows, " + fmt(unmappedContainerXp.get(e.getKey())) + " experience");
        }
        report.line("Unmapped 3.5 skills (no 4.0 skill of that key, left out): " + (unmappedSkills.isEmpty() ? "none" : ""));
        for (final Map.Entry<String, int[]> e : unmappedSkills.entrySet()) {
            report.line("  " + e.getKey() + ": " + e.getValue()[0] + " rows");
        }
        final List<String> notIn35 = new ArrayList<>();
        for (final String key : skills40.keySet()) {
            if (rows.stream().noneMatch(r -> r.skill.equals(key))) {
                notIn35.add(key);
            }
        }
        report.line("4.0 skills with no 3.5 data: " + (notIn35.isEmpty() ? "none" : String.join(", ", notIn35)));
        if (offline) {
            report.line("Players without a known name (no offline-mode copy): " + noName.size());
            noName.forEach(id -> report.line("  " + id));
            if (!ambiguous.isEmpty()) {
                report.line("Offline UUIDs two 3.5 players would share (left out): " + ambiguous);
            }
        }
        if (!overridden.isEmpty()) {
            report.line("3.5 rows under an offline UUID, replaced by the offline-mode copy of the player's real row:");
            overridden.forEach(report::line);
        }
        report.line("4.0 rows removed (dropped players, and worlds that use another world's skills): " + (removedLines.isEmpty() ? "none" : ""));
        removedLines.forEach(report::line);
        if (!unreadLines.isEmpty()) {
            report.line("4.0 rows Skills no longer reads, kept (--keep-unread):");
            unreadLines.forEach(report::line);
        }
        if (!replacedLines.isEmpty()) {
            report.line("4.0 rows replaced (old -> new experience):");
            replacedLines.forEach(report::line);
        }
        Common.deleteTree(work);
        report.write(outDir.resolve("skills-report.txt"));
        System.out.println("Report: " + outDir.resolve("skills-report.txt"));
    }

    private record Planned(Row row, String world, boolean main) {
    }

    /** The world whose skills a world uses, following container-share. */
    private static String resolveShare(final Map<String, String> shares, final String container) {
        String current = container;
        for (int i = 0; i < 16 && shares.containsKey(current); i++) {
            current = shares.get(current);
        }
        return current;
    }

    // ---- Skills specifics

    private static int rsLevel(final double xp, final int max) {
        for (int level = max; level > 0; level--) {
            final double need = level * (level - 1) / 8.0 + 75 * ((Math.pow(2, (level - 1) / 7.0) - 1) / (1 - Math.pow(2, -(1 / 7.0))));
            if (xp >= need) {
                return level;
            }
        }
        return 0;
    }

    private static String fmt(final double value) {
        return new java.math.BigDecimal(value).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    /** 4.0's database file, without .mv.db, from skills.conf's database.file (relative to the server folder). */
    private static Path databaseBase(final Path server, final String conf) {
        final Matcher m = Pattern.compile("(?m)^\\s*file\\s*=\\s*\"([^\"]+)\"").matcher(conf);
        final String file = m.find() ? m.group(1) : "./config/skills/skills-h2";
        return server.resolve(file).normalize();
    }

    /** container-share { "a" = "b" } from skills.conf. */
    private static Map<String, String> containerShares(final String conf) {
        final Map<String, String> shares = new HashMap<>();
        final Matcher block = Pattern.compile("container-share\\s*\\{([^}]*)\\}").matcher(conf);
        if (block.find()) {
            final Matcher entry = Pattern.compile("\"([^\"]+)\"\\s*[=:]\\s*\"([^\"]+)\"").matcher(block.group(1));
            while (entry.find()) {
                shares.put(entry.group(1), entry.group(2));
            }
        }
        return shares;
    }

    private record SkillDef(String key, int maxLevel, String formula) {
    }

    /** 4.0's skills: one file per skill, its key skills:<file name>. */
    private static Map<String, SkillDef> skills40(final Path folder) throws IOException {
        final Map<String, SkillDef> skills = new TreeMap<>();
        if (!Files.isDirectory(folder)) {
            return skills;
        }
        try (Stream<Path> files = Files.list(folder)) {
            for (final Path file : files.filter(f -> f.toString().endsWith(".conf")).toList()) {
                final String text = Files.readString(file);
                final String id = file.getFileName().toString().replaceAll("\\.conf$", "");
                final Matcher max = Pattern.compile("(?m)^max-level\\s*[=:]\\s*(\\d+)").matcher(text);
                final Matcher formula = Pattern.compile("(?m)^level-formula\\s*[=:]\\s*\"([^\"]+)\"").matcher(text);
                skills.put("skills:" + id, new SkillDef("skills:" + id, max.find() ? Integer.parseInt(max.group(1)) : 99,
                    formula.find() ? formula.group(1) : null));
            }
        }
        return skills;
    }

    /** 3.5's worlds by the UUID Sponge gave them (level_sponge.dat): the main world and the world folders in it. */
    private static Map<UUID, String> legacyWorlds(final Path main) throws IOException {
        final Map<UUID, String> worlds = new HashMap<>();
        if (!Files.isDirectory(main)) {
            return worlds;
        }
        final List<Path> folders = new ArrayList<>();
        folders.add(main);
        try (Stream<Path> list = Files.list(main)) {
            list.filter(Files::isDirectory).forEach(folders::add);
        }
        for (final Path folder : folders) {
            final Path file = folder.resolve("level_sponge.dat");
            if (Files.isRegularFile(file)) {
                final UUID id = Nbt.spongeWorldUuid(file);
                if (id != null) {
                    worlds.put(id, folder.getFileName().toString());
                }
            }
        }
        return worlds;
    }

    private record Row(UUID container, UUID holder, String skill, double experience, Timestamp created, Timestamp modified) {
    }

    /** Just enough NBT to read SpongeData's UUIDMost and UUIDLeast from level_sponge.dat. */
    private static final class Nbt {
        static UUID spongeWorldUuid(final Path file) throws IOException {
            try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(new GZIPInputStream(Files.newInputStream(file))))) {
                final Map<String, Object> root = readNamed(in);
                final Object data = root.get("SpongeData");
                if (data instanceof Map<?, ?> sponge && sponge.get("UUIDMost") instanceof Long most && sponge.get("UUIDLeast") instanceof Long least) {
                    return new UUID(most, least);
                }
                return null;
            }
        }

        @SuppressWarnings("unchecked")
        private static Map<String, Object> readNamed(final DataInputStream in) throws IOException {
            final int type = in.readByte();
            in.readUTF();
            return (Map<String, Object>) read(in, type);
        }

        private static Object read(final DataInputStream in, final int type) throws IOException {
            switch (type) {
                case 1: return in.readByte();
                case 2: return in.readShort();
                case 3: return in.readInt();
                case 4: return in.readLong();
                case 5: return in.readFloat();
                case 6: return in.readDouble();
                case 7: { in.skipNBytes(in.readInt()); return null; }
                case 8: return in.readUTF();
                case 9: {
                    final int element = in.readByte();
                    final int count = in.readInt();
                    final List<Object> list = new ArrayList<>();
                    for (int i = 0; i < count; i++) {
                        list.add(read(in, element));
                    }
                    return list;
                }
                case 10: {
                    final Map<String, Object> map = new HashMap<>();
                    while (true) {
                        final int child = in.readByte();
                        if (child == 0) {
                            return map;
                        }
                        final String name = in.readUTF();
                        map.put(name, read(in, child));
                    }
                }
                case 11: { in.skipNBytes(4L * in.readInt()); return null; }
                case 12: { in.skipNBytes(8L * in.readInt()); return null; }
                default: throw new IOException("Unknown NBT tag " + type);
            }
        }
    }

    // ---- Shared by the 3.5 migrations (skills, economy, bank, titles; each file stands alone)

    static final class Args {
        // Options without a value
        private static final java.util.Set<String> FLAGS = java.util.Set.of("help", "keep-unread");

        private final Map<String, List<String>> values = new HashMap<>();

        Args(final String[] argv) {
            for (int i = 0; i < argv.length; i++) {
                if (!argv[i].startsWith("--")) {
                    throw new IllegalArgumentException("Unexpected argument: " + argv[i]);
                }
                final String key = argv[i].substring(2);
                final String value = FLAGS.contains(key) ? "" : (i + 1 < argv.length ? argv[++i] : "");
                this.values.computeIfAbsent(key, k -> new ArrayList<>()).add(value);
            }
        }

        boolean has(final String key) {
            return this.values.containsKey(key);
        }

        String get(final String key) {
            return this.get(key, null);
        }

        String get(final String key, final String fallback) {
            final List<String> list = this.values.get(key);
            return list == null || list.isEmpty() ? fallback : list.get(list.size() - 1);
        }

        List<String> all(final String key) {
            return this.values.getOrDefault(key, List.of());
        }
    }

    static final class Report {
        private final StringBuilder text = new StringBuilder();

        void line(final String line) {
            System.out.println(line);
            this.text.append(line).append(System.lineSeparator());
        }

        void write(final Path file) throws IOException {
            Files.writeString(file, this.text.toString());
        }
    }

    static final class Common {
        private static final Pattern VERSION = Pattern.compile("h2-(\\d+)\\.(\\d+)\\.(\\d+)\\.jar");

        static String levelName(final Path server, final String fallback) throws IOException {
            final Path file = server.resolve("server.properties");
            if (Files.isRegularFile(file)) {
                for (final String line : Files.readAllLines(file, StandardCharsets.ISO_8859_1)) {
                    if (line.startsWith("level-name=")) {
                        return line.substring("level-name=".length()).trim();
                    }
                }
            }
            return fallback;
        }

        static boolean offlineCopies(final String mode, final Path server, final Report report) throws IOException {
            if (mode.equals("yes") || mode.equals("no")) {
                report.line("Offline-mode copies: " + mode + " (--offline-copies)");
                return mode.equals("yes");
            }
            final Path file = server.resolve("server.properties");
            boolean online = true;
            if (Files.isRegularFile(file)) {
                for (final String line : Files.readAllLines(file, StandardCharsets.ISO_8859_1)) {
                    if (line.trim().equals("online-mode=false")) {
                        online = false;
                    }
                }
            }
            report.line("Offline-mode copies: " + (online ? "no" : "yes") + " (4.0's server.properties has online-mode=" + online + ")");
            return !online;
        }

        static UUID offlineUuid(final String name) {
            return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
        }

        /** Players' names by UUID: the given files, then 3.5's and 4.0's usercache.json and usernamecache.json. First name wins. */
        static Map<UUID, String> loadNames(final List<String> given, final Path source, final Path server, final Report report)
            throws IOException {
            final List<Path> files = new ArrayList<>();
            given.forEach(f -> files.add(Path.of(f)));
            files.add(source.resolve("usercache.json"));
            files.add(source.resolve("usernamecache.json"));
            files.add(server.resolve("usercache.json"));
            files.add(server.resolve("usernamecache.json"));
            final Map<UUID, String> names = new HashMap<>();
            final Pattern object = Pattern.compile("\\{[^{}]*\\}");
            final Pattern nameField = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]*)\"");
            final Pattern uuidField = Pattern.compile("\"uuid\"\\s*:\\s*\"([0-9a-fA-F-]{36})\"");
            final Pattern pair = Pattern.compile("\"([0-9a-fA-F-]{36})\"\\s*:\\s*\"([^\"]*)\"");
            for (final Path file : files) {
                if (!Files.isRegularFile(file)) {
                    continue;
                }
                final String text = Files.readString(file).trim();
                int added = 0;
                if (text.startsWith("[")) {
                    final Matcher m = object.matcher(text);
                    while (m.find()) {
                        final Matcher n = nameField.matcher(m.group());
                        final Matcher u = uuidField.matcher(m.group());
                        if (n.find() && u.find() && !n.group(1).startsWith("[") && names.putIfAbsent(UUID.fromString(u.group(1)), n.group(1)) == null) {
                            added++;
                        }
                    }
                } else {
                    final Matcher m = pair.matcher(text);
                    while (m.find()) {
                        if (!m.group(2).startsWith("[") && names.putIfAbsent(UUID.fromString(m.group(1)), m.group(2)) == null) {
                            added++;
                        }
                    }
                }
                report.line("Names: " + added + " new from " + file);
            }
            return names;
        }

        /** An H2 jar of the wanted major version: the one given, else from the server's plugin folders or the Gradle cache. */
        static Path findH2(final String given, final Path server, final boolean legacy) throws IOException {
            if (given != null) {
                return Path.of(given);
            }
            final List<Path> candidates = new ArrayList<>();
            for (final Path dir : List.of(server.resolve("config/economylite/lib"), server.resolve("config/skills/libs"))) {
                if (Files.isDirectory(dir)) {
                    try (Stream<Path> list = Files.list(dir)) {
                        list.forEach(candidates::add);
                    }
                }
            }
            final Path gradle = Path.of(System.getProperty("user.home"), ".gradle/caches/modules-2/files-2.1/com.h2database/h2");
            if (Files.isDirectory(gradle)) {
                try (Stream<Path> walk = Files.walk(gradle, 3)) {
                    walk.forEach(candidates::add);
                }
            }
            final String preferred = legacy ? "h2-1.4.196.jar" : "h2-2.3.232.jar";
            Path best = null;
            long bestVersion = -1;
            for (final Path path : candidates) {
                final Matcher m = VERSION.matcher(path.getFileName().toString());
                if (!m.matches()) {
                    continue;
                }
                final int major = Integer.parseInt(m.group(1));
                final int minor = Integer.parseInt(m.group(2));
                if (legacy ? !(major == 1 && minor == 4) : major != 2) {
                    continue;
                }
                long version = major * 1_000_000_000L + minor * 1_000_000L + Integer.parseInt(m.group(3));
                if (path.getFileName().toString().equals(preferred)) {
                    version = Long.MAX_VALUE;
                }
                if (version > bestVersion) {
                    best = path;
                    bestVersion = version;
                }
            }
            if (best == null) {
                throw new IOException("No H2 " + (legacy ? "1.4" : "2") + " jar found; pass --" + (legacy ? "h2-legacy" : "h2") + " <jar>");
            }
            return best;
        }

        static Driver driver(final Path jar) throws Exception {
            final URLClassLoader loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
            return (Driver) Class.forName("org.h2.Driver", true, loader).getDeclaredConstructor().newInstance();
        }

        /** Opens an H2 file database (base = the file without .mv.db), never compacting it. Fails if a server has it open. */
        static Connection open(final Driver driver, final Path base, final String user, final String password) throws SQLException {
            final Properties info = new Properties();
            info.setProperty("user", user);
            info.setProperty("password", password);
            final String url = "jdbc:h2:file:" + base.toAbsolutePath().toString().replace('\\', '/') + ";MAX_COMPACT_TIME=0";
            try {
                final Connection connection = driver.connect(url, info);
                if (connection == null) {
                    throw new SQLException("The H2 driver refused " + url);
                }
                return connection;
            } catch (final SQLException e) {
                if (e.getErrorCode() == 90020) {
                    throw new SQLException(base + ".mv.db is in use: stop the server first.", e);
                }
                throw e;
            }
        }

        /** The quoted schema.table of a table, by its name in any case, in any schema. */
        static String findTable(final Connection connection, final String name) throws SQLException {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT TABLE_SCHEMA, TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE LOWER(TABLE_NAME) = ? AND TABLE_SCHEMA <> 'INFORMATION_SCHEMA'")) {
                ps.setString(1, name.toLowerCase(Locale.ROOT));
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new SQLException("No table " + name + " in the database");
                    }
                    return "\"" + rs.getString(1) + "\".\"" + rs.getString(2) + "\"";
                }
            }
        }

        static UUID uuid(final byte[] bytes) {
            if (bytes == null || bytes.length != 16) {
                throw new IllegalArgumentException("Not a 16 byte UUID");
            }
            final java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(bytes);
            return new UUID(buffer.getLong(), buffer.getLong());
        }

        static void deleteTree(final Path dir) throws IOException {
            if (!Files.exists(dir)) {
                return;
            }
            try (Stream<Path> walk = Files.walk(dir)) {
                for (final Path path : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }
}
