# 3.5 bank accounts to 4.0

`MigrateBank.java` copies 3.5's bank accounts (`bank_account`, `bank_account_member`, `bank_transaction` in 3.5's Almura database,
`config\almura\h2.mv.db`, H2 1.4) into 4.0's Almura database (`server.toml`'s path, H2 2). An account's money is the economy's virtual
account named by its `economy_id`: run `economy\MigrateEconomy.java` too, before this, so the report can check the balances.

The server must be stopped. Run it after `convert-all.ps1`: its Reset step puts back the base Almura database, which drops the
migrated accounts (run this again after any Reset).

```powershell
$Java = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.4.101-hotspot\bin\java.exe'
# Trial (--economy-db: the economy trial's database, to check the balances)
& $Java MigrateBank.java --source C:\NeoSpongeSrv\Migration --server C:\NeoSpongeSrv --out <trial folder> --economy-db <economy trial>\data.mv.db
# Real run: 4.0's Almura database is first copied into <backup>\bank-<time>\
& $Java MigrateBank.java --source C:\NeoSpongeSrv\Migration --server C:\NeoSpongeSrv --backup <backup folder>
```

## What it does

- Accounts match by `economy_id`: a new one is added (4.0 gives it a new number), one already there gets 3.5's owner, name and date.
- Members are added (or their withdraw flag set); 4.0's other members stay.
- History entries are added unless the same entry (account, time, type, actor, amount, name) is there. Entries of accounts 3.5 had
  deleted keep the negative of 3.5's number, so they never show under a 4.0 account.
- Offline-mode (auto when 4.0 has `online-mode=false`): owners stay their 3.5 UUIDs and their offline-mode UUID becomes a member
  who may withdraw; each member's offline-mode UUID is added with the member's flag. `--owner offline` swaps it: the offline-mode
  UUID owns the account and the 3.5 UUID is the member. Only an owner may rename, delete or manage members.
- `--drop <uuid>[,<uuid>]` leaves players out: 3.5 accounts they own and their memberships; their 4.0 memberships are removed,
  4.0 accounts they own are only reported (removing them would lose the money).
- Re-runnable: a second run adds and changes nothing.
