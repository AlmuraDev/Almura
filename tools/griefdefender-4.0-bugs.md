# GriefDefender-Sponge-26.4-4.0.0-DEV: three bugs

Found on the Almura 26.4 test server: NeoForge 26.4.0.34-beta, SpongeNeo 26.4-26.4.0.34-beta-22.0.0-RC0,
WorldEdit for NeoForge 7.4.7-beta-01. GriefDefender loads and the server runs; all three bugs are in the 4.0 jar itself.

## 1. "Claim name save failed" at every start (ClassCastException String → UUID)

Logged on every server start, from `GriefDefenderPlugin.onServerAboutToStart` → `loadConfig` → `new ClaimNameConfig` → `save`:

```
[griefdefender/]: Claim name save failed
java.lang.ClassCastException: class java.lang.String cannot be cast to class java.util.UUID
	at java.util.UUID.compareTo(UUID.java:78)
	at java.util.concurrent.ConcurrentSkipListMap.cpr(ConcurrentSkipListMap.java:393)
	at java.util.concurrent.ConcurrentSkipListMap.get(ConcurrentSkipListMap.java:1314)
	at org.spongepowered.configurate.MapConfigValue.child(MapConfigValue.java:107)
	at org.spongepowered.configurate.AbstractConfigurationNode.node(AbstractConfigurationNode.java:448)
	at org.spongepowered.configurate.serialize.MapSerializer.serialize(MapSerializer.java:115)
	at org.spongepowered.configurate.objectmapping.ObjectMapperImpl.save(ObjectMapperImpl.java:144)
	at com.griefdefender.configuration.ClaimNameConfig.saveAsync(Unknown Source)
	at com.griefdefender.configuration.ClaimNameConfig.save(Unknown Source)
	at com.griefdefender.configuration.ClaimNameConfig.<init>(Unknown Source)
	at com.griefdefender.GriefDefenderPlugin.loadConfig(Unknown Source)
	at com.griefdefender.GriefDefenderPlugin.onServerAboutToStart(Unknown Source)
```

`config/griefdefender/claimnames.yml` has two owner UUIDs under `claim-names:`, each with an empty map.

The `claim-names` node's children are keyed by the `String`s read from the YAML, while the map being saved has
`UUID` keys. Configurate keeps the children in a `ConcurrentSkipListMap`, so looking up a `UUID` among `String` keys
throws in `UUID.compareTo`. Serializing the `UUID` keys as strings (or reading them back as `UUID`s) should fix it.

Effect: the save fails every start, so claim names may not persist.

## 2. WorldEdit integration only works with WorldEdit for Sponge

`GriefDefenderPlugin` creates `GDWorldEditProvider` when `Sponge.pluginManager().plugin("worldedit")` (or
`fastasyncworldedit`) is present. That provider, and `GDClaimSchematic$ClaimSchematicBuilder`, use
`com.sk89q.worldedit.sponge.SpongeAdapter` and `com.sk89q.worldedit.sponge.SpongePlayer`. Those classes exist only in
WorldEdit for Sponge.

On a NeoForge + SpongeNeo server, WorldEdit is the NeoForge mod (`worldedit-mod-7.4.7-beta-01.jar`, mod id
`worldedit`), which has no `com.sk89q.worldedit.sponge` package. If SpongeNeo reports that mod as the `worldedit`
plugin, the provider's methods throw `NoClassDefFoundError` when used: claim selection with the wand, claim
schematics, `/claimworldedit`, and the claim visuals that go through WorldEdit CUI.

The 26.3 NeoForge build (`griefdefender-neoforge-3.2.0-DEV-we746-...-mc26.3.jar`) used
`NeoForgeAdapter.get().fromNativePlayer` / `fromNativeWorld`, which work with the WorldEdit mod.

Fix: in the Sponge build, use the NeoForge adapter (or WorldEdit's platform-neutral API) when the loaded WorldEdit is
the NeoForge mod. At minimum, only create `GDWorldEditProvider` when `com.sk89q.worldedit.sponge.SpongeAdapter` exists.

## 3. One world's claims don't load at random starts ("Multiple FILE wilderness models")

At most starts one world fails to initialize, a different one each time (seen: `terraincontrol:yellowstone`,
`terraincontrol:lantea`, `terraincontrol:orilla`; one start had none). That world then has no claim data for the session.

```
[Server thread/ERROR] [griefdefender/]: GriefDefender world initialization failed
java.util.concurrent.CompletionException: java.lang.IllegalStateException: FILE world failed terraincontrol:orilla
	at com.griefdefender.storage.BaseStorage.lambda$onStorageOwner$1
	...
Caused by: java.lang.IllegalStateException: FILE world failed terraincontrol:orilla
	at com.griefdefender.GriefDefenderPlugin.lambda$onServerStarted$2
Caused by: java.io.IOException: Multiple FILE wilderness models
	at com.griefdefender.common.storage.FileStorageCore.loadRegisteredFileWorldDataCore
	at com.griefdefender.storage.FileStorage.lambda$continueFileWorldLoadAfterRegistration$1
	at com.griefdefender.storage.BaseStorage.lambda$submitStorageRead$1
	at java.util.concurrent.ThreadPoolExecutor.runWorker
```

On disk every world has exactly one wilderness file (`config/griefdefender/worlds/<namespace>/<world>/ClaimData/wilderness/<world uuid>`,
16 worlds checked), so the duplicate is made in memory. Since the failing world changes from start to start, it looks like
a race: the world's file data is loaded twice on the storage thread pool (for example once from world registration and
once from `continueFileWorldLoadAfterRegistration`), or the wilderness model is created before the file read finishes and
the file then adds a second one.

The failed world is then left without even a wilderness claim, and GriefDefender's listeners don't expect that: every
damage event in it throws (hundreds per minute in a world with mobs, including Mo' Creatures and firework damage), and a
player joining into it throws once:

```
[Server thread/ERROR] [sponge/]: Could not pass DamageEntityEvent_Pre_Impl to griefdefender   (also _Post_Impl)
java.lang.NullPointerException: Cannot invoke "com.griefdefender.claim.GDClaim.getUniqueId()" because "<local8>" is null
	at com.griefdefender.k.c.protectEntity
	at com.griefdefender.k.c.onEntityDamage

[Server thread/ERROR] [sponge/]: Could not pass ServerSideConnectionEvent_Join_Impl to griefdefender
java.lang.NullPointerException: Cannot invoke "com.griefdefender.claim.GDClaim.isInTown()" because "claim" is null
	at com.griefdefender.k.e.onPlayerJoin
```

On our logs the join error appears exactly at the starts where a world failed, and the damage errors only once that
world had players and mobs in it (Orilla, 563 in 7 minutes). Claim protection is off there until a restart.

Fix: load each world's file data once (guard per world), or treat a second wilderness with the same world UUID as the
same claim instead of failing the whole world.
