# 3.5 → 4.0 migration

`convert-all.ps1` rebuilds the 4.0 test world from 3.5 in one go, starting each time from a saved, freshly generated base world, so
re-runs give the same result. A progress bar shows the current step and, while a world converts, its regions and the time left
(refreshed every 15 seconds).

The server (`C:\NeoSpongeSrv`) must be stopped. 3.5's server (`C:\spongesrv`) is only read.

## First time: the base world

```powershell
.\convert-all.ps1 -PrepareBaseline
```

This makes an empty `C:\NeoSpongeSrv\Dakara` with the current world's datapacks (the TerrainControl worlds) and sets
`level-name=Dakara`. Start the server once so it generates the world, stop it, then:

```powershell
.\convert-all.ps1 -SaveBaseline
```

The base is kept in `C:\NeoSpongeSrv\almura-convert-baseline` with a clean stores and exchanges database.

## Every run

```powershell
.\convert-all.ps1
.\convert-all.ps1 -Only Orilla,Players
.\convert-all.ps1 -Yes
```

`-Only` runs some steps by name; `-Yes` doesn't ask before replacing the world. The steps, in order:

| Step | What it does |
| --- | --- |
| Mods | Copies the converted mods' jars from the server's `mods` into `runs\convert-mods` |
| Reset | Replaces `C:\NeoSpongeSrv\Dakara` and the stores and exchanges database with the base's |
| Dakara | 3.5's main world into 4.0's overworld; the spawn becomes 3.5's |
| Orilla, Asgard | 3.5's worlds into their TerrainControl dimensions |
| Players | 3.5's players (with offline-mode copies); those in a converted world stay where they were |
| Markets | 3.5's stores and exchanges |
| CustomNPCs | Orilla's and Asgard's NPCs and waypoints, and 3.5's CustomNPCs data (`customnpcs\migrate.py`) |
| SGCraft | SGCraft's address cells for Orilla |
| UserCache | 3.5's player names into `usercache.json` and NeoForge's `usernamecache.json` (GriefDefender's claim owner names) |
| LevelName | `level-name=Dakara` |

Each world's regions convert on 8 threads at once, about 2 GB of memory each (`$ConvertThreads` in `convert-all.ps1`).

Reports and the 4.0 files each step replaced go to `C:\NeoSpongeSrv\almura-convert-backups\<time>\`; the script's logs to
`C:\NeoSpongeSrv\almura-convert-logs\<time>\`.

## What is converted

Vanilla, Almura's content, MrCrayfish's Furniture, Cooking and Farming for Blockheads, Iron Backpacks, Iron Chests, BuildCraft, SGCraft,
Carpenter's Blocks, MalisisDoors, Mo' Creatures' animals and monsters, IC2's ores, storage blocks, rubber trees and common items (as Tech
Reborn's, and in Orilla its machines and cables), Energy Converters, Almura's wash plant, CustomNPCs, players, stores and exchanges. The converter is `src\test\java\com\almuradev\almura\legacy\`; each mod has its own
class there.

## Adding a mod

1. Write its conversion class in `src\test\java\com\almuradev\almura\legacy\` and hook it into `LegacyWorldConverter`.
2. Add the start of its jar's name to `$ConvertMods` in `convert-all.ps1`.
3. If it needs a step of its own (data outside the regions), add it to `$Steps`.
