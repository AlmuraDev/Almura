# 3.5 Skills to 4.0

`MigrateSkills.java` copies every player's experience from 3.5's Skills database (`config\skills\h2.mv.db`, H2 1.4) into 4.0's
(`config\skills\skills-h2.mv.db`, H2 2, the file named in `skills.conf`). Levels come from experience, so levels move with it.

The server must be stopped (the database is locked while it runs; the program stops with "in use" if it isn't).

```powershell
$Java = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.4.101-hotspot\bin\java.exe'
# Trial: 4.0's database is copied into the folder and changed there
& $Java MigrateSkills.java --source C:\NeoSpongeSrv\Migration --server C:\NeoSpongeSrv --out <trial folder>
# Real run: 4.0's database is first copied into <backup>\skills-<time>\
& $Java MigrateSkills.java --source C:\NeoSpongeSrv\Migration --server C:\NeoSpongeSrv --backup <backup folder>
```

`--source` is a 3.5 server folder: `config\skills\h2.mv.db`, the main world folder (`Dakara`, or `--world`) and, for names,
`usercache.json`. It is only read (the database is copied before it is opened). The report is printed and written as
`skills-report.txt` next to the copied database.

## What it does

- 3.5 kept experience per world UUID ("container"); each world's UUID comes from its `level_sponge.dat`. The main world goes to
  `minecraft:overworld`, `DIM-1`/`DIM1` to the Nether/End, and every other 3.5 world (and containers of worlds that are gone) to
  `--other-worlds` (default `minecraft:overworld`: every Almura world uses Dakara's skills). `--map <folder>=<key>` sends one
  elsewhere (`skip` leaves it out). 4.0's `container-share` is then applied, so nothing lands in a world that uses another's skills.
- Rows landing on the same player and skill: Dakara's wins and the other world's row is dropped; between other worlds the higher
  experience wins; a row only another world had is migrated as the overworld value. Every dropped or merged row is listed.
- 4.0 rows of worlds that use another world's skills (`container-share`) are never read by Skills: they are removed and listed
  (`--keep-unread` keeps them and only lists them).
- `--drop <uuid>[,<uuid>]` leaves players out and removes their 4.0 rows (and those of their offline-mode UUIDs).
- Skills match by key (`skills:mining` and so on, the file names in 4.0's `config\skills\skills`). Unknown ones are reported.
- Rows with 0 experience are left out (no row is the same as 0).
- When 4.0 runs `online-mode=false` (`--offline-copies auto`), each player is also written under their offline-mode UUID, from their
  name in `--names`, the source's or the server's `usercache.json`/`usernamecache.json`. The 3.5 UUID rows stay too.
- A 4.0 row for the same world, player and skill is replaced (`--existing keep` keeps 4.0's); every replaced value is listed.
- Re-runnable: a second run finds every row already the same.

3.5's max level was 120, 4.0's is 99 with the same formula: experience above level 99 is kept and shows as 99.
