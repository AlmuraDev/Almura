/*
 * Moves Almura 3.5's EconomyLite balances (EconomyLite 2.x for SpongeAPI 7, an H2 1.4 database) into the 4.0 server's EconomyLite
 * database (EconomyLite 3 for SpongeAPI 21, H2 2): every player account and every virtual account, which includes Almura's bank
 * accounts (almura_bank_*).
 *
 * Run with Java 21 or later as a single-file program; see README.md next to this file.
 *
 *   java MigrateEconomy.java --source <3.5 server> --server <4.0 server> --backup <folder>
 *   java MigrateEconomy.java --source <3.5 server> --server <4.0 server> --out <folder>      (trial: only writes in <folder>)
 *
 * Re-runnable: balances are set by (account, currency), so a second run gives the same database.
 */

import java.io.IOException;
import java.math.BigDecimal;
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
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class MigrateEconomy {

    private static final String USAGE = String.join("\n",
        "Usage: java MigrateEconomy.java --source <3.5 server> --server <4.0 server> (--backup <folder> | --out <folder>) [options]",
        "  --source <dir>        3.5's server folder (config\\economylite\\data.mv.db and currencies.conf in it); only read",
        "  --server <dir>        4.0's server folder (config\\economylite\\data.mv.db, H2 2, and currencies.conf)",
        "  --backup <dir>        real run: 4.0's database is copied into <dir>\\economy-<time>\\ before it is changed",
        "  --out <dir>           trial run: 4.0's database is copied into <dir> and changed there; the server is not touched",
        "  --currency <old>=<new>  3.5 currency id to 4.0 currency id (repeatable; default: same id when 4.0 has it)",
        "  --names <file>        usercache.json or usernamecache.json with players' names (repeatable; tried first)",
        "  --offline-copies <auto|yes|no>  also write each player under their offline-mode UUID (auto: when 4.0's online-mode=false)",
        "  --existing <replace|keep>  a 4.0 balance for the same account and currency: replace it (default) or keep it",
        "  --drop <uuid>[,<uuid>]  player accounts left out, and removed from 4.0 with their offline-mode UUIDs (repeatable)",
        "  --h2-legacy <jar>     H2 1.4 jar (default: found in the server's plugin folders or the Gradle cache)",
        "  --h2 <jar>            H2 2 jar (default: the same, 2.3.232 preferred)");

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
            : Path.of(args.get("backup")).toAbsolutePath().normalize().resolve("economy-" + stamp);
        final String existing = args.get("existing", "replace");
        if (!existing.equals("replace") && !existing.equals("keep")) {
            throw new IllegalArgumentException("--existing is replace or keep");
        }
        Files.createDirectories(outDir);
        final Report report = new Report();
        report.line("EconomyLite migration, " + (trial ? "TRIAL into " + outDir : "REAL run on " + server + ", backup in " + outDir));
        report.line("3.5 source: " + source);

        final Path legacyDb = source.resolve("config/economylite/data.mv.db");
        if (!Files.isRegularFile(legacyDb)) {
            throw new IOException("No 3.5 EconomyLite database at " + legacyDb);
        }
        final Path targetFile = server.resolve("config/economylite/data.mv.db");
        if (!Files.isRegularFile(targetFile)) {
            throw new IOException("No 4.0 EconomyLite database at " + targetFile + ": start the 4.0 server once with EconomyLite so it makes it");
        }

        // ---- Currencies
        final Map<String, String> legacyCurrencies = currencies(source.resolve("config/economylite/currencies.conf"));
        final Map<String, String> currentCurrencies = currencies(server.resolve("config/economylite/currencies.conf"));
        report.line("3.5 currencies: " + legacyCurrencies);
        report.line("4.0 currencies: " + currentCurrencies);
        final Map<String, String> currencyMap = new HashMap<>();
        for (final String id : legacyCurrencies.keySet()) {
            if (currentCurrencies.containsKey(id)) {
                currencyMap.put(id, id);
            }
        }
        for (final String entry : args.all("currency")) {
            final int eq = entry.indexOf('=');
            if (eq <= 0) {
                throw new IllegalArgumentException("--currency takes <old>=<new>: " + entry);
            }
            currencyMap.put(entry.substring(0, eq).trim(), entry.substring(eq + 1).trim());
        }

        final boolean offline = Common.offlineCopies(args.get("offline-copies", "auto"), server, report);
        final Map<UUID, String> names = Common.loadNames(args.all("names"), source, server, report);
        // Accounts to leave out, and to remove from 4.0 (with their offline-mode UUIDs)
        final Set<String> drop = new java.util.TreeSet<>();
        for (final String list : args.all("drop")) {
            for (final String id : list.split(",")) {
                if (!id.isBlank()) {
                    drop.add(UUID.fromString(id.trim()).toString());
                }
            }
        }
        final Set<String> dropAccounts = new java.util.TreeSet<>(drop);
        for (final String id : drop) {
            final String name = names.get(UUID.fromString(id));
            if (name != null && UUID.fromString(id).version() == 4) {
                dropAccounts.add(Common.offlineUuid(name).toString());
            }
        }
        if (!drop.isEmpty()) {
            report.line("Accounts dropped (--drop): " + dropAccounts);
        }
        final Path legacyJar = Common.findH2(args.get("h2-legacy", null), server, true);
        final Path currentJar = Common.findH2(args.get("h2", null), server, false);
        report.line("H2 1.4: " + legacyJar);
        report.line("H2 2:   " + currentJar);

        // ---- Read 3.5
        final Path work = outDir.resolve("work");
        Files.createDirectories(work);
        Files.copy(legacyDb, work.resolve("economy35.mv.db"), StandardCopyOption.REPLACE_EXISTING);
        final List<Balance> players = new ArrayList<>();
        final List<Balance> virtuals = new ArrayList<>();
        try (Connection legacy = Common.open(Common.driver(legacyJar), work.resolve("economy35"), "", "")) {
            read(legacy, Common.findTable(legacy, "economyliteplayers"), "uuid", players);
            read(legacy, Common.findTable(legacy, "economylitevirts"), "id", virtuals);
        }

        // ---- Target
        final Path target;
        if (trial) {
            target = outDir.resolve("data.mv.db");
            Files.copy(targetFile, target, StandardCopyOption.REPLACE_EXISTING);
        } else {
            target = targetFile;
            Files.copy(targetFile, outDir.resolve("data.mv.db"), StandardCopyOption.COPY_ATTRIBUTES);
            report.line("Backed up " + targetFile + " to " + outDir);
        }

        // Offline UUIDs two 3.5 players would share (a name cached for two UUIDs): left out
        final Set<UUID> ambiguous = new HashSet<>();
        final Map<UUID, UUID> offlineOf = new HashMap<>();
        if (offline) {
            final Map<UUID, UUID> seen = new HashMap<>();
            for (final Balance b : players) {
                final UUID id = parseUuid(b.account);
                final String name = id == null ? null : names.get(id);
                if (name == null || id.version() != 4) {
                    continue;
                }
                final UUID off = Common.offlineUuid(name);
                final UUID before = seen.putIfAbsent(off, id);
                if (before != null && !before.equals(id)) {
                    ambiguous.add(off);
                }
                offlineOf.put(id, off);
            }
            offlineOf.values().removeAll(ambiguous);
        }

        final Counts playerCounts = new Counts();
        final Counts offlineCounts = new Counts();
        final Counts virtualCounts = new Counts();
        final Map<String, int[]> unmapped = new TreeMap<>();
        final Map<String, BigDecimal> unmappedTotal = new TreeMap<>();
        final Set<String> noName = new java.util.TreeSet<>();
        final Map<String, BigDecimal> playerTotal = new TreeMap<>();
        final Map<String, BigDecimal> virtualTotal = new TreeMap<>();
        final Map<String, BigDecimal> bankTotal = new TreeMap<>();
        final List<String> changes = new ArrayList<>();
        final List<String> overridden = new ArrayList<>();
        final int[] noNameZero = {0};
        final List<String> droppedLines = new ArrayList<>();
        int bankAccounts = 0;
        long untouchedPlayers;
        BigDecimal untouchedTotal;
        final String targetName = target.getFileName().toString();
        try (Connection db = Common.open(Common.driver(currentJar), target.resolveSibling(targetName.substring(0, targetName.length() - 6)), "", "")) {
            db.setAutoCommit(false);
            try {
                try (Statement statement = db.createStatement()) {
                    statement.execute("CREATE TABLE IF NOT EXISTS economyliteplayers(uuid VARCHAR(36), balance DECIMAL(11,2), currency VARCHAR(1024))");
                    statement.execute("CREATE TABLE IF NOT EXISTS economylitevirts(id VARCHAR(1024), balance DECIMAL(11,2), currency VARCHAR(1024))");
                }
                final Writer playerWriter = new Writer(db, "economyliteplayers", "uuid", existing.equals("keep"));
                final Writer virtualWriter = new Writer(db, "economylitevirts", "id", existing.equals("keep"));
                final Set<String> migratedPlayers = new HashSet<>();
                // The dropped accounts out of 4.0
                try (PreparedStatement select = db.prepareStatement("SELECT uuid, balance, currency FROM economyliteplayers WHERE LOWER(uuid) = ?");
                     PreparedStatement delete = db.prepareStatement("DELETE FROM economyliteplayers WHERE LOWER(uuid) = ?")) {
                    for (final String id : dropAccounts) {
                        select.setString(1, id);
                        try (ResultSet rs = select.executeQuery()) {
                            while (rs.next()) {
                                droppedLines.add("  " + rs.getString(1) + " " + rs.getString(3) + " " + rs.getBigDecimal(2) + " (removed from 4.0)");
                            }
                        }
                        delete.setString(1, id);
                        delete.executeUpdate();
                    }
                }
                // What each account gets, worked out first: an offline-mode copy of a player's 3.5 account wins over a 3.5 account
                // that already had the offline UUID (3.5 ran online-mode, so that one was never the player's wallet)
                final Map<List<String>, Balance> direct = new LinkedHashMap<>();
                final Map<List<String>, Balance> copies = new LinkedHashMap<>();
                for (final Balance b : players) {
                    if (dropAccounts.contains(b.account.toLowerCase(Locale.ROOT))) {
                        droppedLines.add("  " + b.account + " " + b.currency + " " + b.balance + " (3.5, left out)");
                        continue;
                    }
                    final String currency = currencyMap.get(b.currency);
                    if (currency == null) {
                        unmapped.computeIfAbsent(b.currency, k -> new int[1])[0]++;
                        unmappedTotal.merge(b.currency, b.balance, BigDecimal::add);
                        continue;
                    }
                    final String account = b.account.toLowerCase(Locale.ROOT);
                    playerTotal.merge(currency, b.balance, BigDecimal::add);
                    direct.put(List.of(account, currency), b);
                    if (offline) {
                        final UUID id = parseUuid(account);
                        final UUID off = id == null ? null : offlineOf.get(id);
                        if (off != null) {
                            copies.put(List.of(off.toString(), currency), b);
                        } else if (id != null && id.version() == 4 && !names.containsKey(id)) {
                            if (b.balance.signum() != 0) {
                                noName.add(account + " (" + b.balance + ")");
                            } else {
                                noNameZero[0]++;
                            }
                        }
                    }
                }
                for (final Map.Entry<List<String>, Balance> e : direct.entrySet()) {
                    final Balance copy = copies.get(e.getKey());
                    if (copy != null) {
                        if (e.getValue().balance.signum() != 0) {
                            overridden.add("  " + e.getKey().get(0) + " had " + e.getValue().balance + " in 3.5 under this offline UUID; it gets "
                                + copy.balance + " from " + copy.account + " instead");
                        }
                        continue;
                    }
                    playerWriter.write(e.getKey().get(0), e.getKey().get(1), e.getValue().balance, playerCounts, changes, "");
                    migratedPlayers.add(e.getKey().get(0));
                }
                for (final Map.Entry<List<String>, Balance> e : copies.entrySet()) {
                    playerWriter.write(e.getKey().get(0), e.getKey().get(1), e.getValue().balance, offlineCounts, changes,
                        " (offline copy of " + e.getValue().account + ")");
                    migratedPlayers.add(e.getKey().get(0));
                }
                for (final Balance b : virtuals) {
                    final String currency = currencyMap.get(b.currency);
                    if (currency == null) {
                        unmapped.computeIfAbsent(b.currency, k -> new int[1])[0]++;
                        unmappedTotal.merge(b.currency, b.balance, BigDecimal::add);
                        continue;
                    }
                    virtualTotal.merge(currency, b.balance, BigDecimal::add);
                    if (b.account.startsWith("almura_bank_")) {
                        bankAccounts++;
                        bankTotal.merge(currency, b.balance, BigDecimal::add);
                    }
                    virtualWriter.write(b.account, currency, b.balance, virtualCounts, changes, "");
                }
                // 4.0's own player accounts the migration did not touch
                long count = 0;
                BigDecimal total = BigDecimal.ZERO;
                try (Statement statement = db.createStatement(); ResultSet rs = statement.executeQuery("SELECT uuid, balance FROM economyliteplayers")) {
                    while (rs.next()) {
                        if (!migratedPlayers.contains(rs.getString(1).toLowerCase(Locale.ROOT))) {
                            count++;
                            total = total.add(rs.getBigDecimal(2));
                        }
                    }
                }
                untouchedPlayers = count;
                untouchedTotal = total;
                db.commit();
            } catch (final Exception e) {
                db.rollback();
                throw e;
            }
        }

        report.line("");
        report.line("3.5 player accounts: " + players.size() + ", virtual accounts: " + virtuals.size() + " (" + bankAccounts + " Almura bank accounts)");
        report.line("Player totals (3.5, migrated): " + playerTotal);
        report.line("Virtual totals (3.5, migrated): " + virtualTotal + ", of which Almura bank accounts: " + bankTotal);
        report.line("Player accounts under their 3.5 UUIDs: " + playerCounts);
        if (offline) {
            report.line("Offline-mode copies: " + offlineCounts);
            report.line("Accounts without a known player name (no offline-mode copy): " + (noName.size() + noNameZero[0]) + ", "
                + noNameZero[0] + " of them empty (also worlds, claims and other non-players); those with money:");
            noName.forEach(id -> report.line("  " + id));
            if (!overridden.isEmpty()) {
                report.line("3.5 accounts under an offline UUID, replaced by the offline-mode copy of the player's real account:");
                overridden.forEach(report::line);
            }
            if (!ambiguous.isEmpty()) {
                report.line("Offline UUIDs two 3.5 players would share (left out): " + ambiguous);
            }
        }
        report.line("Virtual accounts: " + virtualCounts);
        if (!drop.isEmpty()) {
            report.line("Dropped accounts: " + (droppedLines.isEmpty() ? "none found" : ""));
            droppedLines.forEach(report::line);
        }
        report.line("4.0 player accounts not in 3.5 (left as they are): " + untouchedPlayers + ", total " + untouchedTotal);
        report.line("Unmapped currencies (left out): " + (unmapped.isEmpty() ? "none" : ""));
        for (final Map.Entry<String, int[]> e : unmapped.entrySet()) {
            report.line("  " + e.getKey() + ": " + e.getValue()[0] + " accounts, total " + unmappedTotal.get(e.getKey()));
        }
        if (!changes.isEmpty()) {
            report.line("4.0 balances changed (old -> new):");
            changes.forEach(report::line);
        }
        Common.deleteTree(work);
        report.write(outDir.resolve("economy-report.txt"));
        System.out.println("Report: " + outDir.resolve("economy-report.txt"));
    }

    private record Balance(String account, BigDecimal balance, String currency) {
    }

    private static void read(final Connection connection, final String table, final String idColumn, final List<Balance> into) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet rs = statement.executeQuery("SELECT * FROM " + table)) {
            while (rs.next()) {
                final BigDecimal balance = rs.getBigDecimal("balance");
                into.add(new Balance(rs.getString(idColumn), balance == null ? BigDecimal.ZERO : balance, rs.getString("currency")));
            }
        }
    }

    private static UUID parseUuid(final String raw) {
        try {
            return UUID.fromString(raw);
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }

    /** Currency ids as EconomyLite makes them: economylite: and the lower case singular name, spaces as underscores. */
    private static Map<String, String> currencies(final Path file) throws IOException {
        final Map<String, String> ids = new LinkedHashMap<>();
        if (!Files.isRegularFile(file)) {
            return ids;
        }
        final Matcher m = Pattern.compile("(?m)^\\s*singular\\s*[=:]\\s*\"?([^\"\\r\\n]+?)\"?\\s*$").matcher(Files.readString(file));
        while (m.find()) {
            final String singular = m.group(1).trim();
            ids.put("economylite:" + singular.toLowerCase(Locale.ROOT).replace(" ", "_"), singular);
        }
        return ids;
    }

    static final class Counts {
        int inserted, replaced, same, kept;

        @Override
        public String toString() {
            return this.inserted + " inserted, " + this.replaced + " replaced, " + this.same + " already the same"
                + (this.kept > 0 ? ", " + this.kept + " kept (4.0's balance differs, --existing keep)" : "");
        }
    }

    /** Sets an account's balance in one currency: updates the rows there are, else inserts one. */
    static final class Writer {
        private final PreparedStatement select, update, insert, delete;
        private final String table;
        private final boolean keep;

        Writer(final Connection db, final String table, final String idColumn, final boolean keep) throws SQLException {
            this.table = table;
            this.keep = keep;
            this.select = db.prepareStatement("SELECT balance FROM " + table + " WHERE " + idColumn + " = ? AND currency = ?");
            this.update = db.prepareStatement("UPDATE " + table + " SET balance = ? WHERE " + idColumn + " = ? AND currency = ?");
            this.insert = db.prepareStatement("INSERT INTO " + table + " (" + idColumn + ", balance, currency) VALUES (?, ?, ?)");
            this.delete = db.prepareStatement("DELETE FROM " + table + " WHERE " + idColumn + " = ? AND currency = ?");
        }

        void write(final String id, final String currency, final BigDecimal balance, final Counts counts, final List<String> changes,
            final String note) throws SQLException {
            final List<BigDecimal> before = new ArrayList<>();
            this.select.setString(1, id);
            this.select.setString(2, currency);
            try (ResultSet rs = this.select.executeQuery()) {
                while (rs.next()) {
                    before.add(rs.getBigDecimal(1));
                }
            }
            if (before.isEmpty()) {
                this.insert.setString(1, id);
                this.insert.setBigDecimal(2, balance);
                this.insert.setString(3, currency);
                this.insert.executeUpdate();
                counts.inserted++;
                return;
            }
            if (before.size() == 1 && before.get(0).compareTo(balance) == 0) {
                counts.same++;
                return;
            }
            if (this.keep) {
                counts.kept++;
                return;
            }
            if (before.size() == 1) {
                this.update.setBigDecimal(1, balance);
                this.update.setString(2, id);
                this.update.setString(3, currency);
                this.update.executeUpdate();
            } else {
                // More than one row for the account: leave exactly one
                this.delete.setString(1, id);
                this.delete.setString(2, currency);
                this.delete.executeUpdate();
                this.insert.setString(1, id);
                this.insert.setBigDecimal(2, balance);
                this.insert.setString(3, currency);
                this.insert.executeUpdate();
            }
            counts.replaced++;
            changes.add("  " + this.table + " " + id + note + " " + currency + ": " + before + " -> " + balance);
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
