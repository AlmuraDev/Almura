# 3.5 titles to 4.0

`MigrateTitles.java` copies 3.5's titles (`title`, `title_select`, `title_select_history` in 3.5's Almura database,
`config\almura\h2.mv.db`, H2 1.4) into the same tables of 4.0's Almura database (`server.toml`'s path, H2 2).

The server must be stopped. Run it after `convert-all.ps1`: its Reset step puts back the base Almura database (run this again after
any Reset).

```powershell
$Java = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.4.101-hotspot\bin\java.exe'
# Trial: 4.0's Almura database is copied into the folder and changed there
& $Java MigrateTitles.java --source C:\NeoSpongeSrv\Migration --server C:\NeoSpongeSrv --out <trial folder>
# Real run: 4.0's Almura database is first copied into <backup>\titles-<time>\
& $Java MigrateTitles.java --source C:\NeoSpongeSrv\Migration --server C:\NeoSpongeSrv --backup <backup folder>
```

The report (printed, and `titles-report.txt`) starts with what 4.0 had before the run.

## What it does

- Titles match by id; for the same id 3.5's title wins (permission, content, creator, date, hidden). 4.0's other titles stay.
  3.5 ids that aren't 4.0 ids (only a-z, 0-9 and _) are made into one: lower case with the rest taken out (`lost soul` is
  `lostsoul`); `--title-id <old>=<new>` picks another. Titles that share a permission are listed.
- Selections (`title_select`, one per player): a 4.0 player who picked another title gets 3.5's (`--existing keep` keeps 4.0's).
  With offline-mode copies (auto when 4.0 has `online-mode=false`) each player's offline-mode UUID gets the same selection; it wins
  over a 3.5 selection that already had that offline UUID.
- History (`title_select_history`) is added under the 3.5 UUIDs, unless the same entry (player, time, title) is there.
- `--drop <uuid>[,<uuid>]` leaves players out and removes their 4.0 selections (and their offline-mode UUIDs').
- Re-runnable: a second run finds everything already the same.

## Title look and left-out titles

- `--brackets yes` (default) wraps each 3.5 title in 4.0's grey brackets (`§7[` ... `§7]§f`), the way 4.0's own titles look. Titles already in brackets are left as they are.
- `--skip-title dev,destroyer` leaves those 3.5 titles out, together with players' selections and history entries of them. Almura's run uses this: both duplicated other titles' permissions.
