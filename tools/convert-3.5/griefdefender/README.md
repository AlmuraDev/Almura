# GriefDefender: 3.5 claims and player data into 4.0

`migrate.py` carries 3.5's GriefDefender 3.0 claims and player data over to 4.0's GriefDefender 3.2. Both use the same hocon
files, so each claim file is copied as it is, with three changes:

- `world-uuid` becomes the 4.0 world's UUID from 4.0's `world_uuid.conf`. A 4.0 world that file doesn't list yet gets the 3.5
  world's UUID, written to `world_uuid.conf`. Otherwise GriefDefender would make up a random one.
- Y bounds: blocks keep their 1.12 Y, so bounds stay the same, with these exceptions. 2D claims span the 4.0 world's full
  height. A 3D claim that reached 1.12's bedrock (Y 0-4) or its ceiling (255) is extended to the 4.0 world's floor or ceiling:
  overworld and Faerun -64..319, TerrainControl worlds 0..1023. The nether, the end and the Wyvern Lair have the same height as
  in 1.12. A subdivision never reaches past its parent.
- It goes into the 4.0 world's folder (`worlds\<namespace>\<world>\ClaimData\`), under the same path below `ClaimData` it had
  in 3.5.

The script finds a claim's 3.5 world from the `world-uuid` inside the file, never from its folder name. It reads 3.5's world
UUIDs from each world's `level_sponge.dat`. The world table (`WORLD_KEYS`) is the same as the world converter's.
Atlantis/Cemaria/Keystone -Nether and -End have no 4.0 world, so any claims there are skipped and reported.
`GlobalPlayerData` files are copied as they are. Player data files that exist only in 4.0 (players who joined 4.0) are kept.

```powershell
python -I migrate.py --legacy C:\NeoSpongeSrv\Migration\config\griefdefender --legacy-worlds C:\NeoSpongeSrv\Migration\Dakara `
                     --server C:\NeoSpongeSrv --backup C:\NeoSpongeSrv\almura-convert-backups\griefdefender
```

`--out <folder>` writes the result to `<folder>\config\griefdefender` and only reads the server. `--dry-run` only prints the
report. Without either option, the server must be stopped.

The script can be run again and gives the same result. On each run it:

- backs up the claim folders, `world_uuid.conf` and `GlobalPlayerData` into a new `<backup>\<time>\` folder;
- deletes the claims of every 4.0 world that receives 3.5's, keeping wilderness files;
- writes 3.5's claims again.

The report printed is also saved as `report.txt` in that backup folder. It lists:

- claims per world and type;
- 4.0-only claims that were removed;
- widened Y bounds;
- owners, each with the offline-mode UUID their name gets;
- skipped files and notes.

Not migrated: claim flags, options and group trust. GriefDefender 3 keeps those in LuckPerms, not in these files.
