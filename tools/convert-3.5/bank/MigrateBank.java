/*
 * Moves Almura 3.5's bank accounts (their owners, names, members and history, in 3.5's Almura H2 1.4 database) into the 4.0 server's
 * Almura database (H2 2). The money itself is in the economy's virtual accounts (almura_bank_*), which the economy migration moves.
 *
 * Run with Java 21 or later as a single-file program; see README.md next to this file.
 *
 *   java MigrateBank.java --source <3.5 server> --server <4.0 server> --backup <folder>
 *   java MigrateBank.java --source <3.5 server> --server <4.0 server> --out <folder>      (trial: only writes in <folder>)
 *
 * Re-runnable: accounts are matched by their economy account id, members by (account, member) and history entries by all their
 * fields, so a second run adds nothing.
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
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class MigrateBank {

    private static final String USAGE = String.join("\n",
        "Usage: java MigrateBank.java --source <3.5 server> --server <4.0 server> (--backup <folder> | --out <folder>) [options]",
        "  --source <dir>        3.5's server folder (config\\almura\\h2.mv.db and config\\economylite\\data.mv.db in it); only read",
        "  --server <dir>        4.0's server folder (config\\almura\\server.toml and its database)",
        "  --backup <dir>        real run: 4.0's Almura database is copied into <dir>\\bank-<time>\\ before it is changed",
        "  --out <dir>           trial run: 4.0's Almura database is copied into <dir> and changed there; the server is not touched",
        "  --economy-db <file>   4.0 EconomyLite database to check the accounts' balances in (default: the server's; read only)",
        "  --owner <original|offline>  who owns an account: the 3.5 UUID (default; the offline-mode UUID becomes a member who may",
        "                        withdraw) or the offline-mode UUID (the 3.5 UUID becomes that member)",
        "  --drop <uuid>[,<uuid>]  players left out: their accounts and memberships (also removed from 4.0, with their offline UUIDs)",
        "  --names <file>        usercache.json or usernamecache.json with players' names (repeatable; tried first)",
        "  --offline-copies <auto|yes|no>  add players' offline-mode UUIDs (auto: when 4.0's online-mode=false)",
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
            : Path.of(args.get("backup")).toAbsolutePath().normalize().resolve("bank-" + stamp);
        final String ownerMode = args.get("owner", "original");
        if (!ownerMode.equals("original") && !ownerMode.equals("offline")) {
            throw new IllegalArgumentException("--owner is original or offline");
        }
        Files.createDirectories(outDir);
        final Report report = new Report();
        report.line("Bank migration, " + (trial ? "TRIAL into " + outDir : "REAL run on " + server + ", backup in " + outDir));
        report.line("3.5 source: " + source);

        final Path legacyDb = source.resolve("config/almura/h2.mv.db");
        if (!Files.isRegularFile(legacyDb)) {
            throw new IOException("No 3.5 Almura database at " + legacyDb);
        }
        final Map<String, String> config = toml(server.resolve("config/almura/server.toml"));
        if (!config.getOrDefault("dialect", "H2").equalsIgnoreCase("H2")) {
            throw new IOException("4.0's Almura database is " + config.get("dialect") + "; this migration only writes H2");
        }
        final Path targetBase = server.resolve(config.getOrDefault("path", "./config/almura/database/almura")).normalize();
        final Path targetFile = Path.of(targetBase + ".mv.db");
        if (!Files.isRegularFile(targetFile)) {
            throw new IOException("No 4.0 Almura database at " + targetFile + ": start the 4.0 server once so Almura makes it");
        }
        final String user = config.getOrDefault("username", "sa");
        final String password = config.getOrDefault("password", "");
        final Path economyDb = Path.of(args.get("economy-db", server.resolve("config/economylite/data.mv.db").toString()));

        final boolean offline = Common.offlineCopies(args.get("offline-copies", "auto"), server, report);
        final Map<UUID, String> names = Common.loadNames(args.all("names"), source, server, report);
        final java.util.Set<UUID> drop = new java.util.TreeSet<>();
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
        report.line("4.0 database: " + targetFile + (ownerMode.equals("offline") ? " (owners: offline-mode UUIDs)" : ""));

        // ---- Read 3.5
        final Path work = outDir.resolve("work");
        Files.createDirectories(work);
        Files.copy(legacyDb, work.resolve("almura35.mv.db"), StandardCopyOption.REPLACE_EXISTING);
        final List<Account> accounts = new ArrayList<>();
        final Map<Integer, List<Member>> members = new HashMap<>();
        final List<Transaction> history = new ArrayList<>();
        final Driver legacyDriver = Common.driver(legacyJar);
        try (Connection legacy = openEither(legacyDriver, work.resolve("almura35"), user, password)) {
            try (Statement s = legacy.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM " + Common.findTable(legacy, "bank_account") + " ORDER BY \"rec_no\"")) {
                while (rs.next()) {
                    accounts.add(new Account(rs.getInt("rec_no"), rs.getTimestamp("created"), Common.uuid(rs.getBytes("owner")), rs.getString("name"),
                        rs.getString("economy_id")));
                }
            }
            try (Statement s = legacy.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM " + Common.findTable(legacy, "bank_account_member") + " ORDER BY \"rec_no\"")) {
                while (rs.next()) {
                    members.computeIfAbsent(rs.getInt("account"), k -> new ArrayList<>())
                        .add(new Member(Common.uuid(rs.getBytes("member")), rs.getBoolean("can_withdraw")));
                }
            }
            try (Statement s = legacy.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM " + Common.findTable(legacy, "bank_transaction") + " ORDER BY \"rec_no\"")) {
                while (rs.next()) {
                    history.add(new Transaction(rs.getTimestamp("created"), rs.getInt("account"), rs.getString("account_name"),
                        Common.uuid(rs.getBytes("owner")), Common.uuid(rs.getBytes("actor")), rs.getString("type"),
                        rs.getBigDecimal("amount").setScale(2, java.math.RoundingMode.HALF_UP)));
                }
            }
        }

        // 3.5's balances of the accounts, for the report
        final Map<String, BigDecimal> legacyBalances = new HashMap<>();
        final Path legacyEconomy = source.resolve("config/economylite/data.mv.db");
        if (Files.isRegularFile(legacyEconomy)) {
            Files.copy(legacyEconomy, work.resolve("economy35.mv.db"), StandardCopyOption.REPLACE_EXISTING);
            try (Connection legacy = Common.open(legacyDriver, work.resolve("economy35"), "", "")) {
                readBalances(legacy, Common.findTable(legacy, "economylitevirts"), legacyBalances);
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
        final Driver currentDriver = Common.driver(currentJar);

        int accountsInserted = 0, accountsUpdated = 0, accountsSame = 0, membersInserted = 0, membersUpdated = 0, membersSame = 0;
        int historyInserted = 0, historySame = 0, historyOrphans = 0;
        final Map<Integer, Integer> recNos = new HashMap<>();
        final List<String> lines = new ArrayList<>();
        final List<String> droppedLines = new ArrayList<>();
        try (Connection db = Common.open(currentDriver, target.resolveSibling(targetName.substring(0, targetName.length() - 6)), user, password)) {
            db.setAutoCommit(false);
            try {
                try (Statement s = db.createStatement()) {
                    s.execute("create table if not exists bank_account (rec_no int generated by default as identity primary key, "
                        + "created timestamp default current_timestamp not null, owner uuid not null, name varchar(64) not null, economy_id varchar(64) not null)");
                    s.execute("create table if not exists bank_account_member (rec_no int generated by default as identity primary key, "
                        + "account int not null references bank_account (rec_no) on update cascade on delete cascade, member uuid not null, "
                        + "can_withdraw boolean default false not null)");
                    s.execute("create table if not exists bank_transaction (rec_no int generated by default as identity primary key, "
                        + "created timestamp default current_timestamp not null, account int not null, account_name varchar(64) not null, "
                        + "owner uuid not null, actor uuid not null, type varchar(32) not null, amount numeric(13, 2) default 0 not null)");
                }
                // The dropped players' memberships out of 4.0; accounts they own are only reported (their money would be lost)
                for (final UUID id : drop) {
                    try (PreparedStatement ps = db.prepareStatement("delete from bank_account_member where member = ?")) {
                        ps.setObject(1, id);
                        final int removed = ps.executeUpdate();
                        if (removed > 0) {
                            droppedLines.add("  " + id + ": " + removed + " membership(s) removed from 4.0");
                        }
                    }
                    try (PreparedStatement ps = db.prepareStatement("select rec_no, name, economy_id from bank_account where owner = ?")) {
                        ps.setObject(1, id);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                droppedLines.add("  " + id + " owns 4.0 account #" + rs.getInt(1) + " \"" + rs.getString(2) + "\" " + rs.getString(3)
                                    + " (left as it is)");
                            }
                        }
                    }
                }
                for (final Account account : accounts) {
                    if (drop.contains(account.owner)) {
                        droppedLines.add("  3.5 account #" + account.recNo + " \"" + account.name + "\" of " + account.owner + " left out");
                        continue;
                    }
                    final UUID offlineOwner = offline ? offlineOf(account.owner, names) : null;
                    final UUID owner = ownerMode.equals("offline") && offlineOwner != null ? offlineOwner : account.owner;

                    // The account, by its economy id
                    Integer recNo = null;
                    boolean same = false;
                    try (PreparedStatement ps = db.prepareStatement("select rec_no, owner, name, created from bank_account where economy_id = ? order by rec_no")) {
                        ps.setString(1, account.economyId);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                recNo = rs.getInt(1);
                                same = owner.equals(rs.getObject(2, UUID.class)) && account.name.equals(rs.getString(3))
                                    && account.created.equals(rs.getTimestamp(4));
                            }
                        }
                    }
                    if (recNo == null) {
                        try (PreparedStatement ps = db.prepareStatement("insert into bank_account (created, owner, name, economy_id) values (?, ?, ?, ?)",
                                Statement.RETURN_GENERATED_KEYS)) {
                            ps.setTimestamp(1, account.created);
                            ps.setObject(2, owner);
                            ps.setString(3, account.name);
                            ps.setString(4, account.economyId);
                            ps.executeUpdate();
                            try (ResultSet keys = ps.getGeneratedKeys()) {
                                keys.next();
                                recNo = keys.getInt(1);
                            }
                        }
                        accountsInserted++;
                    } else if (!same) {
                        try (PreparedStatement ps = db.prepareStatement("update bank_account set created = ?, owner = ?, name = ? where rec_no = ?")) {
                            ps.setTimestamp(1, account.created);
                            ps.setObject(2, owner);
                            ps.setString(3, account.name);
                            ps.setInt(4, recNo);
                            ps.executeUpdate();
                        }
                        accountsUpdated++;
                    } else {
                        accountsSame++;
                    }
                    recNos.put(account.recNo, recNo);

                    // Members: 3.5's, and with offline copies each one's offline-mode UUID too, and the owner's other UUID (may withdraw)
                    final Map<UUID, Boolean> wanted = new LinkedHashMap<>();
                    for (final Member member : members.getOrDefault(account.recNo, List.of())) {
                        if (drop.contains(member.member)) {
                            droppedLines.add("  " + member.member + " left out of 3.5 account #" + account.recNo);
                            continue;
                        }
                        wanted.put(member.member, member.canWithdraw);
                        final UUID off = offline ? offlineOf(member.member, names) : null;
                        if (off != null) {
                            wanted.putIfAbsent(off, member.canWithdraw);
                        }
                    }
                    if (offlineOwner != null) {
                        wanted.put(owner.equals(offlineOwner) ? account.owner : offlineOwner, true);
                    }
                    wanted.remove(owner);
                    final List<String> memberNames = new ArrayList<>();
                    for (final Map.Entry<UUID, Boolean> member : wanted.entrySet()) {
                        Boolean before = null;
                        try (PreparedStatement ps = db.prepareStatement("select can_withdraw from bank_account_member where account = ? and member = ?")) {
                            ps.setInt(1, recNo);
                            ps.setObject(2, member.getKey());
                            try (ResultSet rs = ps.executeQuery()) {
                                if (rs.next()) {
                                    before = rs.getBoolean(1);
                                }
                            }
                        }
                        if (before == null) {
                            try (PreparedStatement ps = db.prepareStatement("insert into bank_account_member (account, member, can_withdraw) values (?, ?, ?)")) {
                                ps.setInt(1, recNo);
                                ps.setObject(2, member.getKey());
                                ps.setBoolean(3, member.getValue());
                                ps.executeUpdate();
                            }
                            membersInserted++;
                        } else if (before != member.getValue()) {
                            try (PreparedStatement ps = db.prepareStatement("update bank_account_member set can_withdraw = ? where account = ? and member = ?")) {
                                ps.setBoolean(1, member.getValue());
                                ps.setInt(2, recNo);
                                ps.setObject(3, member.getKey());
                                ps.executeUpdate();
                            }
                            membersUpdated++;
                        } else {
                            membersSame++;
                        }
                        memberNames.add(label(member.getKey(), names) + (member.getValue() ? " (withdraw)" : ""));
                    }
                    lines.add("  #" + account.recNo + " -> #" + recNo + " \"" + account.name + "\" " + account.economyId + ", owner " + label(owner, names)
                        + ", members " + (memberNames.isEmpty() ? "none" : String.join(", ", memberNames))
                        + ", 3.5 balance " + legacyBalances.getOrDefault(account.economyId, null));
                }

                // History; entries of accounts 3.5 had already deleted keep the negative of 3.5's number, so they never show as a 4.0 account's
                for (final Transaction t : history) {
                    final Integer mapped = recNos.get(t.account);
                    final int recNo = mapped != null ? mapped : -t.account;
                    if (mapped == null) {
                        historyOrphans++;
                    }
                    try (PreparedStatement ps = db.prepareStatement("select count(*) from bank_transaction where account = ? and created = ? and type = ? "
                            + "and actor = ? and amount = ? and account_name = ?")) {
                        ps.setInt(1, recNo);
                        ps.setTimestamp(2, t.created);
                        ps.setString(3, t.type);
                        ps.setObject(4, t.actor);
                        ps.setBigDecimal(5, t.amount);
                        ps.setString(6, t.accountName);
                        try (ResultSet rs = ps.executeQuery()) {
                            rs.next();
                            if (rs.getInt(1) > 0) {
                                historySame++;
                                continue;
                            }
                        }
                    }
                    try (PreparedStatement ps = db.prepareStatement("insert into bank_transaction (created, account, account_name, owner, actor, type, amount) "
                            + "values (?, ?, ?, ?, ?, ?, ?)")) {
                        ps.setTimestamp(1, t.created);
                        ps.setInt(2, recNo);
                        ps.setString(3, t.accountName);
                        ps.setObject(4, t.owner);
                        ps.setObject(5, t.actor);
                        ps.setString(6, t.type);
                        ps.setBigDecimal(7, t.amount);
                        ps.executeUpdate();
                    }
                    historyInserted++;
                }
                db.commit();
            } catch (final Exception e) {
                db.rollback();
                throw e;
            }
        }

        // The accounts' balances in the 4.0 economy (moved by the economy migration)
        final Map<String, BigDecimal> currentBalances = new HashMap<>();
        if (Files.isRegularFile(economyDb)) {
            Files.copy(economyDb, work.resolve("economy40.mv.db"), StandardCopyOption.REPLACE_EXISTING);
            try (Connection economy = Common.open(currentDriver, work.resolve("economy40"), "", "")) {
                readBalances(economy, Common.findTable(economy, "economylitevirts"), currentBalances);
            } catch (final SQLException e) {
                report.line("Could not read the 4.0 economy at " + economyDb + ": " + e.getMessage());
            }
        }

        report.line("");
        report.line("3.5 bank accounts: " + accounts.size() + ", members: " + members.values().stream().mapToInt(List::size).sum()
            + ", history entries: " + history.size());
        report.line("Accounts: " + accountsInserted + " inserted, " + accountsUpdated + " updated, " + accountsSame + " already the same");
        report.line("Members: " + membersInserted + " inserted, " + membersUpdated + " updated, " + membersSame + " already the same"
            + (offline ? " (with offline-mode UUIDs)" : ""));
        report.line("History: " + historyInserted + " inserted, " + historySame + " already there"
            + (historyOrphans > 0 ? ", " + historyOrphans + " of accounts 3.5 had deleted (kept under the negative 3.5 number)" : ""));
        BigDecimal legacyTotal = BigDecimal.ZERO;
        for (final Account account : accounts) {
            legacyTotal = legacyTotal.add(legacyBalances.getOrDefault(account.economyId, BigDecimal.ZERO));
        }
        report.line("Balance of the accounts in 3.5: " + legacyTotal);
        if (!drop.isEmpty()) {
            report.line("Dropped players: " + (droppedLines.isEmpty() ? "not in any bank account" : ""));
            droppedLines.forEach(report::line);
        }
        report.line("Accounts (3.5 number -> 4.0 number):");
        lines.forEach(report::line);
        report.line("Their balances in the 4.0 economy (" + economyDb + "):");
        boolean missing = false;
        for (final Account account : accounts) {
            final BigDecimal now = currentBalances.get(account.economyId);
            final BigDecimal then = legacyBalances.get(account.economyId);
            report.line("  " + account.economyId + ": " + (now == null ? "MISSING" : now) + (then != null && now != null && then.compareTo(now) != 0 ? " (3.5: " + then + ")" : ""));
            missing |= now == null;
        }
        if (missing) {
            report.line("Run the economy migration (economy\\MigrateEconomy.java) too: it moves the accounts' money.");
        }
        Common.deleteTree(work);
        report.write(outDir.resolve("bank-report.txt"));
        System.out.println("Report: " + outDir.resolve("bank-report.txt"));
    }

    private record Account(int recNo, Timestamp created, UUID owner, String name, String economyId) {
    }

    private record Member(UUID member, boolean canWithdraw) {
    }

    private record Transaction(Timestamp created, int account, String accountName, UUID owner, UUID actor, String type, BigDecimal amount) {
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

    private static void readBalances(final Connection connection, final String table, final Map<String, BigDecimal> into) throws SQLException {
        try (Statement s = connection.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM " + table)) {
            while (rs.next()) {
                into.merge(rs.getString("id"), rs.getBigDecimal("balance"), BigDecimal::add);
            }
        }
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
