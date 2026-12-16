# 3.5 EconomyLite balances to 4.0

`MigrateEconomy.java` copies every balance from 3.5's EconomyLite database (`config\economylite\data.mv.db`, H2 1.4) into 4.0's
(the same file name, H2 2): player accounts and virtual accounts, which include Almura's bank accounts (`almura_bank_*`).

The server must be stopped (the database is locked while it runs; the program stops with "in use" if it isn't).

```powershell
$Java = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.4.101-hotspot\bin\java.exe'
# Trial: 4.0's database is copied into the folder and changed there
& $Java MigrateEconomy.java --source C:\NeoSpongeSrv\Migration --server C:\NeoSpongeSrv --out <trial folder>
# Real run: 4.0's database is first copied into <backup>\economy-<time>\
& $Java MigrateEconomy.java --source C:\NeoSpongeSrv\Migration --server C:\NeoSpongeSrv --backup <backup folder>
```

`--source` is a 3.5 server folder (`config\economylite\data.mv.db`, `currencies.conf` and, for names, `usercache.json`). It is only
read. The report is printed and written as `economy-report.txt`.

## Why not just copy 3.5's data.mv.db over

EconomyLite 3 moves an H2 1.4 `data.mv.db` to H2 2 by itself on start (H2 2 refuses the file, error 90048; it scripts it out with H2
1.4.196, keeps the old file as `data.mv.db.h2-1.4.bak` and checks the counts and totals). Copying 3.5's file in would:

- stop EconomyLite on start, as the server already has a `data.mv.db.h2-1.4.bak` from its first move (it refuses when one exists);
- drop 4.0's own accounts (players who only played 4.0, the virtual accounts behind 4.0's bank accounts);
- give no offline-mode copies, so on an `online-mode=false` server every player would start at 0.

## What it does

- Currencies match by id (`economylite:` and the singular name, from both `currencies.conf`); `--currency old=new` maps others.
  Unmapped ones are reported and left out.
- Each 3.5 account's balance is set in 4.0 (`--existing keep` keeps 4.0's where it differs); every changed balance is listed. 4.0's
  accounts that 3.5 doesn't have are left as they are.
- With offline-mode copies (auto when 4.0 has `online-mode=false`) each player's balance is also written under their offline-mode
  UUID. A 3.5 account that already had that offline UUID (3.5 ran online-mode, so it was never the wallet) gets the copy instead.
  Accounts with no known name are listed when they hold money; the empty ones are mostly worlds and claims.
- `--drop <uuid>[,<uuid>]` leaves player accounts out and removes them (and their offline-mode UUIDs) from 4.0; the report lists
  the balances removed. The real run drops `7955a8f0-d7b0-4492-a138-7bc9e36f925b` (an unnamed 3.5 account).
- Re-runnable: a second run finds every balance already the same.
