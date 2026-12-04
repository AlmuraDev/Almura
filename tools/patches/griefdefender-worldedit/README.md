# GriefDefender ↔ WorldEdit 7.4 patch

GriefDefender `3.1.10-DEV-mc26.3` (NeoForge) calls `NeoForgeAdapter.adaptPlayer(ServerPlayer)` and
`NeoForgeAdapter.adapt(ServerLevel)`, which WorldEdit 7.4.x removed. Every player logout then throws
`NoSuchMethodError` from `GDWorldEditProvider.revertVisuals` and crashes the server, and at server stop the
same error aborts the stop before the worlds are saved.

`PatchWorldEdit.java` rewrites the inner `griefdefender-neoforge.jarinjar` to use
`NeoForgeAdapter.get().fromNativePlayer(...)` / `fromNativeWorld(...)` and WorldEdit's `Player` interface.

Re-run it only when the GriefDefender jar is replaced with a build that still has the old calls (the script
exits with "Nothing to patch" on a jar that doesn't need it). Run with the server stopped, from Git Bash:

```sh
L=/c/NeoSpongeSrv/libraries/org/ow2/asm
J=/c/NeoSpongeSrv/mods/griefdefender-neoforge-3.1.10-DEV-mc26.3.jar
java -cp "$(cygpath -w $L/asm/9.11/asm-9.11.jar);$(cygpath -w $L/asm-commons/9.11/asm-commons-9.11.jar)" \
  PatchWorldEdit.java "$(cygpath -w $J)" griefdefender-patched.jar
```

Then back up the original into `C:\NeoSpongeSrv\Old` and copy `griefdefender-patched.jar` over it.
