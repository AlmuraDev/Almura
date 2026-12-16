/*
 * Moves Almura 3.5's titles (title, title_select and title_select_history in 3.5's Almura H2 1.4 database) into the 4.0 server's
 * Almura database (H2 2, the same tables).
 *
 * Run with Java 21 or later as a single-file program; see README.md next to this file.
 *
 *   java MigrateTitles.java --source <3.5 server> --server <4.0 server> --backup <folder>
 *   java MigrateTitles.java --source <3.5 server> --server <4.0 server> --out <folder>      (trial: only writes in <folder>)
 *
 * Re-runnable: titles are matched by id, selections by player and history entries by all their fields, so a second run changes nothing.
 */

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
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class MigrateTitles {

    private static final String USAGE = String.join("\n",
        "Usage: java MigrateTitles.java --source <3.5 server> --server <4.0 server> (--backup <folder> | --out <folder>) [options]",
        "  --source <dir>        3.5's server folder (config\\almura\\h2.mv.db in it); only read",
        "  --server <dir>        4.0's server folder (config\\almura\\server.toml and its database)",
        "  --backup <dir>        real run: 4.0's Almura database is copied into <dir>\\titles-<time>\\ before it is changed",
        "  --out <dir>           trial run: 4.0's Almura database is copied into <dir> and changed there; the server is not touched",
        "  --title-id <old>=<new>  3.5 title id to the 4.0 id (repeatable; default: lower case with only a-z, 0-9 and _ kept)",
        "  --existing <replace|keep>  a 4.0 player's selected title that differs from 3.5's: replace it (default) or keep it",
        "  --skip-title <id>[,<id>]  3.5 titles left out, with their selections and history (repeatable)",
        "  --brackets <yes|no>   wrap 3.5's titles in 4.0's grey brackets, as 4.0's own titles are (default yes)",
        "  --drop <uuid>[,<uuid>]  players left out (their selections also removed from 4.0, with their offline-mode UUIDs)",
        "  --names <file>        usercache.json or usernamecache.json with players' names (repeatable; tried first)",
        "  --offline-copies <auto|yes|no>  also select each player's title under their offline-mode UUID (auto: when 4.0's online-mode=false)",
        "  --h2-legacy <jar>     H2 1.4 jar (default: found in the server's plugin folders or the Gradle cache)",
        "  --h2 <jar>            H2 2 jar (default: the same, 2.3.232 preferred)");

    private static final Pattern ID = Pattern.compile("[a-z0-9_]+");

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
            : Path.of(args.get("backup")).toAbsolutePath().normalize().resolve("titles-" + stamp);
        final String existing = args.get("existing", "replace");
        if (!existing.equals("replace") && !existing.equals("keep")) {
            throw new IllegalArgumentException("--existing is replace or keep");
        }
        Files.createDirectories(outDir);
        final Report report = new Report();
        report.line("Title migration, " + (trial ? "TRIAL into " + outDir : "REAL run on " + server + ", backup in " + outDir));
        report.line("3.5 source: " + source);

        final Path legacyDb = source.resolve("config/almura/h2.mv.db");
        if (!Files.isRegularFile(legacyDb)) {
            throw new IOException("No 3.5 Almura database at " + legacyDb);
        }
        final Map<String, String> config = toml(server.resolve("config/almura/server.toml"));
        if (!config.getOrDefault("dialect", "H2").equalsIgnoreCase("H2")) {
            throw new IOException("4.0's Almura database is " + config.get("dialect") + "; this migration only writes H2");
        }
        final Path targetFile = Path.of(server.resolve(config.getOrDefault("path", "./config/almura/database/almura")).normalize() + ".mv.db");
        if (!Files.isRegularFile(targetFile)) {
            throw new IOException("No 4.0 Almura database at " + targetFile + ": start the 4.0 server once so Almura makes it");
        }
        final String user = config.getOrDefault("username", "sa");
        final String password = config.getOrDefault("password", "");

        final Map<String, String> idMap = new HashMap<>();
        for (final String entry : args.all("title-id")) {
            final int eq = entry.indexOf('=');
            if (eq <= 0) {
                throw new IllegalArgumentException("--title-id takes <old>=<new>: " + entry);
            }
            idMap.put(entry.substring(0, eq), entry.substring(eq + 1).trim());
        }
        final boolean offline = Common.offlineCopies(args.get("offline-copies", "auto"), server, report);
        final Map<UUID, String> names = Common.loadNames(args.all("names"), source, server, report);
        final Set<UUID> drop = new TreeSet<>();
        for (final String list : args.all("drop")) {
            for (final String id : list.split(",")) {
                if (!id.isBlank()) {
                    drop.add(UUID.fromString(id.trim()));
                }
            }
        }
        for (final UUID id : List.copyOf(drop)) {
            final UUID off = offlineOf(id, names);
            if (off != null) {
                drop.add(off);
            }
        }
        if (!drop.isEmpty()) {
            report.line("Players dropped (--drop): " + drop);
        }
        final Path legacyJar = Common.findH2(args.get("h2-legacy", null), server, true);
        final Path currentJar = Common.findH2(args.get("h2", null), server, false);
        report.line("H2 1.4: " + legacyJar);
        report.line("H2 2:   " + currentJar);
        report.line("4.0 database: " + targetFile);

        // ---- Read 3.5
        final Path work = outDir.resolve("work");
        Files.createDirectories(work);
        Files.copy(legacyDb, work.resolve("almura35.mv.db"), StandardCopyOption.REPLACE_EXISTING);
        final List<Title> titles = new ArrayList<>();
        final List<Selection> selections = new ArrayList<>();
        final List<Selection> history = new ArrayList<>();
        final Map<String, String> renamed = new TreeMap<>();
        final Set<String> skip = new TreeSet<>();
        for (final String list : args.all("skip-title")) {
            for (final String id : list.split(",")) {
                if (!id.isBlank()) {
                    skip.add(id.trim());
                }
            }
        }
        final boolean brackets = !args.get("brackets", "yes").equals("no");
        try (Connection legacy = openEither(Common.driver(legacyJar), work.resolve("almura35"), user, password)) {
            try (Statement s = legacy.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM " + Common.findTable(legacy, "title") + " ORDER BY \"rec_no\"")) {
                while (rs.next()) {
                    final String oldId = rs.getString("id");
                    final String id = mapId(oldId, idMap);
                    if (!id.equals(oldId)) {
                        renamed.put(oldId, id);
                    }
                    if (skip.contains(id) || skip.contains(oldId)) {
                        report.line("Title left out (--skip-title): " + oldId);
                        continue;
                    }
                    titles.add(new Title(id, rs.getTimestamp("created"), Common.uuid(rs.getBytes("creator")), rs.getString("permission"),
                        brackets ? bracket(rs.getString("content")) : rs.getString("content"), rs.getBoolean("is_hidden")));
                }
            }
            try (Statement s = legacy.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM " + Common.findTable(legacy, "title_select") + " ORDER BY \"rec_no\"")) {
                while (rs.next()) {
                    final String title = mapId(rs.getString("title"), idMap);
                    if (skip.contains(title) || skip.contains(rs.getString("title"))) {
                        report.line("Selection left out (its title is skipped): " + Common.uuid(rs.getBytes("holder")) + " " + title);
                        continue;
                    }
                    selections.add(new Selection(Common.uuid(rs.getBytes("holder")), rs.getTimestamp("created"), title));
                }
            }
            try (Statement s = legacy.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM " + Common.findTable(legacy, "title_select_history") + " ORDER BY \"rec_no\"")) {
                while (rs.next()) {
                    final String old = mapId(rs.getString("old_title"), idMap);
                    if (skip.contains(old) || skip.contains(rs.getString("old_title"))) {
                        continue;
                    }
                    history.add(new Selection(Common.uuid(rs.getBytes("holder")), rs.getTimestamp("created"), old));
                }
            }
        }

        // ---- Target
        final Path target;
        if (trial) {
            target = outDir.resolve(targetFile.getFileName().toString());
            Files.copy(targetFile, target, StandardCopyOption.REPLACE_EXISTING);
        } else {
            target = targetFile;
            Files.copy(targetFile, outDir.resolve(targetFile.getFileName().toString()), StandardCopyOption.COPY_ATTRIBUTES);
            report.line("Backed up " + targetFile + " to " + outDir);
        }
        final String targetName = target.getFileName().toString();

        // Selections to write: 3.5's, and each player's offline-mode copy, which wins over a 3.5 selection that already had the
        // offline UUID (3.5 ran online-mode, so that one was never the player's)
        final Map<UUID, Selection> direct = new LinkedHashMap<>();
        final Map<UUID, Selection> copies = new LinkedHashMap<>();
        final Set<UUID> noName = new TreeSet<>();
        final List<String> droppedLines = new ArrayList<>();
        for (final Selection s : selections) {
            if (drop.contains(s.holder)) {
                droppedLines.add("  3.5 selection of " + s.holder + " (" + s.title + ") left out");
                continue;
            }
            direct.put(s.holder, s);
            if (offline) {
                final UUID off = offlineOf(s.holder, names);
                if (off != null) {
                    copies.put(off, s);
                } else if (s.holder.version() == 4 && !names.containsKey(s.holder)) {
                    noName.add(s.holder);
                }
            }
        }
        final Map<UUID, Selection> planned = new LinkedHashMap<>();
        final List<String> overridden = new ArrayList<>();
        direct.forEach((holder, s) -> {
            if (copies.containsKey(holder)) {
                overridden.add("  " + holder + ": " + s.title + " in 3.5 under this offline UUID; it gets " + copies.get(holder).title
                    + " from " + copies.get(holder).holder + " instead");
            } else {
                planned.put(holder, s);
            }
        });
        planned.putAll(copies);

        int titlesInserted = 0, titlesUpdated = 0, titlesSame = 0;
        int selInserted = 0, selReplaced = 0, selSame = 0, selKept = 0, selOffline = 0, selMissing = 0;
        int histInserted = 0, histSame = 0;
        final List<String> titleLines = new ArrayList<>();
        final List<String> selectionLines = new ArrayList<>();
        final List<String> before40 = new ArrayList<>();
        final List<String> selections40 = new ArrayList<>();
        final Map<String, String> titles40 = new TreeMap<>();
        try (Connection db = Common.open(Common.driver(currentJar), target.resolveSibling(targetName.substring(0, targetName.length() - 6)), user, password)) {
            db.setAutoCommit(false);
            try {
                try (Statement s = db.createStatement()) {
                    s.execute("create table if not exists title (id varchar(255) primary key, created timestamp default current_timestamp not null, "
                        + "creator uuid not null, permission varchar(255) not null, content varchar(255) not null, is_hidden boolean default false not null)");
                    s.execute("create table if not exists title_select (holder uuid primary key, created timestamp default current_timestamp not null, "
                        + "title varchar(255) not null references title (id) on update cascade on delete cascade)");
                    s.execute("create table if not exists title_select_history (rec_no int generated by default as identity primary key, "
                        + "created timestamp default current_timestamp not null, holder uuid not null, old_title varchar(255) not null)");
                }
                // What 4.0 has before this run
                try (Statement s = db.createStatement(); ResultSet rs = s.executeQuery("select id, permission, content, is_hidden from title order by id")) {
                    while (rs.next()) {
                        before40.add("  " + rs.getString(1) + ": " + rs.getString(2) + " \"" + plain(rs.getString(3)) + "\"" + (rs.getBoolean(4) ? " (hidden)" : ""));
                    }
                }
                try (Statement s = db.createStatement(); ResultSet rs = s.executeQuery("select holder, title from title_select order by holder")) {
                    while (rs.next()) {
                        selections40.add("  " + label(rs.getObject(1, UUID.class), names) + ": " + rs.getString(2));
                    }
                }

                // Titles: 3.5's wins for the same id
                for (final Title t : titles) {
                    Title now = null;
                    try (PreparedStatement ps = db.prepareStatement("select created, creator, permission, content, is_hidden from title where id = ?")) {
                        ps.setString(1, t.id);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                now = new Title(t.id, rs.getTimestamp(1), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4), rs.getBoolean(5));
                            }
                        }
                    }
                    if (now == null) {
                        try (PreparedStatement ps = db.prepareStatement("insert into title (id, created, creator, permission, content, is_hidden) values (?, ?, ?, ?, ?, ?)")) {
                            ps.setString(1, t.id);
                            ps.setTimestamp(2, t.created);
                            ps.setObject(3, t.creator);
                            ps.setString(4, t.permission);
                            ps.setString(5, t.content);
                            ps.setBoolean(6, t.hidden);
                            ps.executeUpdate();
                        }
                        titlesInserted++;
                        titleLines.add("  " + t.id + ": added, " + t.permission + " \"" + plain(t.content) + "\"");
                    } else if (now.equals(t)) {
                        titlesSame++;
                    } else {
                        try (PreparedStatement ps = db.prepareStatement("update title set created = ?, creator = ?, permission = ?, content = ?, is_hidden = ? where id = ?")) {
                            ps.setTimestamp(1, t.created);
                            ps.setObject(2, t.creator);
                            ps.setString(3, t.permission);
                            ps.setString(4, t.content);
                            ps.setBoolean(5, t.hidden);
                            ps.setString(6, t.id);
                            ps.executeUpdate();
                        }
                        titlesUpdated++;
                        titleLines.add("  " + t.id + ": 3.5's replaces 4.0's, " + now.permission + " \"" + plain(now.content) + "\" -> " + t.permission
                            + " \"" + plain(t.content) + "\"" + (now.hidden != t.hidden ? ", hidden " + now.hidden + " -> " + t.hidden : ""));
                    }
                }
                try (Statement s = db.createStatement(); ResultSet rs = s.executeQuery("select id, permission from title order by id")) {
                    while (rs.next()) {
                        titles40.put(rs.getString(1), rs.getString(2));
                    }
                }

                // The dropped players' selections out of 4.0
                for (final UUID id : drop) {
                    try (PreparedStatement ps = db.prepareStatement("delete from title_select where holder = ?")) {
                        ps.setObject(1, id);
                        if (ps.executeUpdate() > 0) {
                            droppedLines.add("  " + id + ": selection removed from 4.0");
                        }
                    }
                }

                // Selections
                for (final Map.Entry<UUID, Selection> e : planned.entrySet()) {
                    final UUID holder = e.getKey();
                    final Selection s = e.getValue();
                    if (!titles40.containsKey(s.title)) {
                        selMissing++;
                        selectionLines.add("  " + label(holder, names) + ": " + s.title + " is not a 4.0 title, left out");
                        continue;
                    }
                    String now = null;
                    try (PreparedStatement ps = db.prepareStatement("select title from title_select where holder = ?")) {
                        ps.setObject(1, holder);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                now = rs.getString(1);
                            }
                        }
                    }
                    if (now == null) {
                        try (PreparedStatement ps = db.prepareStatement("insert into title_select (holder, created, title) values (?, ?, ?)")) {
                            ps.setObject(1, holder);
                            ps.setTimestamp(2, s.created);
                            ps.setString(3, s.title);
                            ps.executeUpdate();
                        }
                        selInserted++;
                    } else if (now.equals(s.title)) {
                        selSame++;
                    } else if (existing.equals("keep")) {
                        selKept++;
                        selectionLines.add("  " + label(holder, names) + ": kept 4.0's " + now + " (3.5: " + s.title + ")");
                    } else {
                        try (PreparedStatement ps = db.prepareStatement("update title_select set title = ?, created = ? where holder = ?")) {
                            ps.setString(1, s.title);
                            ps.setTimestamp(2, s.created);
                            ps.setObject(3, holder);
                            ps.executeUpdate();
                        }
                        selReplaced++;
                        selectionLines.add("  " + label(holder, names) + ": " + now + " -> " + s.title);
                    }
                    if (!holder.equals(s.holder)) {
                        selOffline++;
                    }
                }

                // History, under the 3.5 UUIDs
                for (final Selection h : history) {
                    if (drop.contains(h.holder)) {
                        continue;
                    }
                    try (PreparedStatement ps = db.prepareStatement("select count(*) from title_select_history where holder = ? and created = ? and old_title = ?")) {
                        ps.setObject(1, h.holder);
                        ps.setTimestamp(2, h.created);
                        ps.setString(3, h.title);
                        try (ResultSet rs = ps.executeQuery()) {
                            rs.next();
                            if (rs.getInt(1) > 0) {
                                histSame++;
                                continue;
                            }
                        }
                    }
                    try (PreparedStatement ps = db.prepareStatement("insert into title_select_history (created, holder, old_title) values (?, ?, ?)")) {
                        ps.setTimestamp(1, h.created);
                        ps.setObject(2, h.holder);
                        ps.setString(3, h.title);
                        ps.executeUpdate();
                    }
                    histInserted++;
                }
                db.commit();
            } catch (final Exception e) {
                db.rollback();
                throw e;
            }
        }

        report.line("");
        report.line("4.0 titles before this run: " + before40.size());
        before40.forEach(report::line);
        report.line("4.0 selections before this run: " + selections40.size());
        selections40.forEach(report::line);
        report.line("");
        report.line("3.5: " + titles.size() + " titles, " + selections.size() + " selections, " + history.size() + " history entries");
        if (!renamed.isEmpty()) {
            report.line("3.5 ids that are not 4.0 ids (a-z, 0-9, _), renamed: " + renamed);
        }
        report.line("Titles: " + titlesInserted + " inserted, " + titlesUpdated + " replaced by 3.5's, " + titlesSame + " already the same");
        titleLines.forEach(report::line);
        final Map<String, List<String>> byPermission = new TreeMap<>();
        titles40.forEach((id, permission) -> byPermission.computeIfAbsent(permission, k -> new ArrayList<>()).add(id));
        byPermission.values().removeIf(ids -> ids.size() < 2);
        if (!byPermission.isEmpty()) {
            report.line("Titles that share a permission (a player with it may pick any of them): " + byPermission);
        }
        report.line("Selections: " + selInserted + " inserted, " + selReplaced + " replaced, " + selSame + " already the same"
            + (selKept > 0 ? ", " + selKept + " kept (--existing keep)" : "") + (selMissing > 0 ? ", " + selMissing + " left out" : "")
            + (offline ? "; " + selOffline + " of them offline-mode copies" : ""));
        selectionLines.forEach(report::line);
        if (offline && !noName.isEmpty()) {
            report.line("Players without a known name (no offline-mode copy): " + noName);
        }
        if (!overridden.isEmpty()) {
            report.line("3.5 selections under an offline UUID, replaced by the offline-mode copy of the player's real one:");
            overridden.forEach(report::line);
        }
        report.line("History: " + histInserted + " inserted, " + histSame + " already there (under the 3.5 UUIDs)");
        if (!drop.isEmpty()) {
            report.line("Dropped players: " + (droppedLines.isEmpty() ? "no titles" : ""));
            droppedLines.forEach(report::line);
        }
        Common.deleteTree(work);
        report.write(outDir.resolve("titles-report.txt"));
        System.out.println("Report: " + outDir.resolve("titles-report.txt"));
    }

    private record Title(String id, Timestamp created, UUID creator, String permission, String content, boolean hidden) {
        @Override
        public boolean equals(final Object o) {
            return o instanceof Title t && this.id.equals(t.id) && Objects.equals(this.created, t.created) && Objects.equals(this.creator, t.creator)
                && Objects.equals(this.permission, t.permission) && Objects.equals(this.content, t.content) && this.hidden == t.hidden;
        }

        @Override
        public int hashCode() {
            return this.id.hashCode();
        }
    }

    private record Selection(UUID holder, Timestamp created, String title) {
    }

    /** A 3.5 title id as a 4.0 id: --title-id, else lower case with only a-z, 0-9 and _ kept ("lost soul" is "lostsoul"). */
    private static String mapId(final String id, final Map<String, String> idMap) {
        final String mapped = idMap.get(id);
        if (mapped != null) {
            return mapped;
        }
        final String lower = id.toLowerCase(Locale.ROOT);
        return ID.matcher(lower).matches() ? lower : lower.replaceAll("[^a-z0-9_]", "");
    }

    /** 4.0's title look: grey brackets around the title, then white text after it. */
    private static String bracket(final String content) {
        if (content == null || content.isEmpty() || content.startsWith("§7[")) {
            return content;
        }
        return "§7[" + content + "§7]§f";
    }

    /** Content without color codes, for the report. */
    private static String plain(final String content) {
        return content == null ? "" : content.replaceAll("\u00a7.", "");
    }

    private static UUID offlineOf(final UUID id, final Map<UUID, String> names) {
        final String name = names.get(id);
        return name == null || id.version() != 4 ? null : Common.offlineUuid(name);
    }

    private static String label(final UUID id, final Map<UUID, String> names) {
        String name = names.get(id);
        if (name == null && id.version() == 3) {
            name = names.entrySet().stream().filter(e -> e.getKey().version() == 4 && Common.offlineUuid(e.getValue()).equals(id))
                .map(Map.Entry::getValue).findFirst().orElse(null);
        }
        return id + (name == null ? "" : " " + name + (id.version() == 3 ? " (offline)" : ""));
    }

    /** 3.5's Almura database was made with either no user or sa. */
    private static Connection openEither(final Driver driver, final Path base, final String user, final String password) throws SQLException {
        try {
            return Common.open(driver, base, "", "");
        } catch (final SQLException e) {
            if (e.getErrorCode() != 28000) {
                throw e;
            }
            return Common.open(driver, base, user, password);
        }
    }

    /** key = value lines of a TOML file (sections ignored). */
    private static Map<String, String> toml(final Path file) throws IOException {
        final Map<String, String> values = new HashMap<>();
        if (!Files.isRegularFile(file)) {
            return values;
        }
        final Pattern line = Pattern.compile("^\\s*([A-Za-z0-9_-]+)\\s*=\\s*\"?([^\"]*?)\"?\\s*$");
        for (final String raw : Files.readAllLines(file)) {
            final Matcher m = line.matcher(raw);
            if (m.matches()) {
                values.put(m.group(1).toLowerCase(Locale.ROOT), m.group(2));
            }
        }
        return values;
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
