<#
.SYNOPSIS
    Rebuilds the 4.0 test world from 3.5: a fresh copy of the base world, then 3.5's worlds, players, stores and exchanges,
    CustomNPCs and the server settings that go with them.

.DESCRIPTION
    Each run starts again from the saved base world, so re-runs give the same result. Steps run in the order of $Steps below;
    a new mod's conversion is a new entry there (and its jar in $ConvertMods). Progress shows as a bar, refreshed every 15 seconds.

    First time only (makes the base world):
      1. .\convert-all.ps1 -PrepareBaseline   (makes an empty Dakara world folder and sets level-name=Dakara)
      2. Start the server once so it generates the world, then stop it.
      3. .\convert-all.ps1 -SaveBaseline      (saves that world, and the clean stores/exchanges database, as the base)

    Every run after that:
      .\convert-all.ps1                       (all steps)
      .\convert-all.ps1 -Only Orilla,Players  (some steps; names as in $Steps)

    The server must be stopped. Reports and replaced files go to <server>\almura-convert-backups\<time>\, the script's logs to
    <server>\almura-convert-logs\<time>\.
#>
param(
    [switch]$PrepareBaseline,
    [switch]$SaveBaseline,
    [string[]]$Only,
    # Don't ask before replacing the target world
    [switch]$Yes
)

$ErrorActionPreference = 'Stop'

# ---- Settings

$Server = 'C:\NeoSpongeSrv'
# 3.5's server world folder (its main world; its other worlds are folders in it), beside a copy of 3.5's config. Only read.
$Legacy = 'C:\NeoSpongeSrv\Migration\Dakara'
# The 4.0 world rebuilt by each run (server.properties' level-name), and where its clean base is kept
$WorldName = 'Dakara'
$Baseline = Join-Path $Server 'almura-convert-baseline'
$Java = 'C:\Program Files\Eclipse Adoptium\jdk-25.0.4.101-hotspot'
$Repo = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
# The stores and exchanges database before any 3.5 data: the base for -SaveBaseline when the base has none yet
# Regions converted at once (about 2 GB of memory each)
$ConvertThreads = 8
$CleanDatabase = Join-Path $Server 'almura-convert-backups\20261122-192842\markets\almura.mv.db'

# Mods whose blocks, items and entities are converted: their jars are copied from <server>\mods into runs\convert-mods each run,
# by the start of their file names. Add a mod here when its conversion is added.
$ConvertMods = @('balm', 'buildcraft', 'carpentersblocks', 'cfm', 'cookingforblockheads', 'farmingforblockheads', 'ironbackpacks',
    'ironchest', 'malisisdoors', 'mocreatures', 'sgcraft', 'techreborn', 'customnpcs', 'energyconverters')

# The steps, in order. Kind: world (a 3.5 world's regions; World = its folder, or the main world's name; Props = more converter
# options for it), gradle (other converter options), task (a function below).
$Steps = @(
    @{ Name = 'Mods';       Kind = 'task';   Task = 'Sync-ConvertMods' }
    @{ Name = 'Reset';      Kind = 'task';   Task = 'Reset-World' }
    # Every 3.5 world with terrain, as its 4.0 world (LegacyWorldConversionTest.worldKey); IC2's machines and cables as Tech Reborn's
    @{ Name = 'Dakara';      Kind = 'world';  World = 'Dakara';      Props = @{ ic2Machines = 'true' } }
    @{ Name = 'Nether';      Kind = 'world';  World = 'DIM-1';       Props = @{ ic2Machines = 'true' } }
    @{ Name = 'WyvernLair';  Kind = 'world';  World = 'DIM-17';      Props = @{ ic2Machines = 'true' } }
    @{ Name = 'Orilla';      Kind = 'world';  World = 'Orilla';      Props = @{ ic2Machines = 'true' } }
    @{ Name = 'Asgard';      Kind = 'world';  World = 'Asgard';      Props = @{ ic2Machines = 'true' } }
    @{ Name = 'Atlantis';    Kind = 'world';  World = 'Atlantis';    Props = @{ ic2Machines = 'true' } }
    @{ Name = 'Cemaria';     Kind = 'world';  World = 'Cemaria';     Props = @{ ic2Machines = 'true' } }
    @{ Name = 'Faerun';      Kind = 'world';  World = 'Faerun';      Props = @{ ic2Machines = 'true' } }
    @{ Name = 'ForestRiver'; Kind = 'world';  World = 'ForestRiver'; Props = @{ ic2Machines = 'true' } }
    @{ Name = 'Keystone';    Kind = 'world';  World = 'Keystone';    Props = @{ ic2Machines = 'true' } }
    @{ Name = 'Tollana';     Kind = 'world';  World = 'Tollana';     Props = @{ ic2Machines = 'true' } }
    @{ Name = 'Zeal';        Kind = 'world';  World = 'Zeal';        Props = @{ ic2Machines = 'true' } }
    @{ Name = 'Players';    Kind = 'gradle'; Props = @{ players = 'true'; offlineCopies = 'true' } }
    @{ Name = 'Markets';    Kind = 'gradle'; Props = @{ markets = 'true' } }
    @{ Name = 'CustomNPCs'; Kind = 'task';   Task = 'Invoke-CustomNpcs' }
    @{ Name = 'SGCraft';    Kind = 'task';   Task = 'Set-SgcraftConfig' }
    @{ Name = 'UserCache';  Kind = 'task';   Task = 'Merge-UserCache' }
    @{ Name = 'LevelName';  Kind = 'task';   Task = 'Set-LevelName' }
    @{ Name = 'Claims';     Kind = 'task';   Task = 'Invoke-Claims' }
    @{ Name = 'Warps';      Kind = 'task';   Task = 'Invoke-Warps' }
    @{ Name = 'Autoload';   Kind = 'task';   Task = 'Set-Autoload' }
)

# ---- Paths made from the settings

$Target = Join-Path $Server $WorldName
$Stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$LogDir = Join-Path $Server "almura-convert-logs\$Stamp"
$ProgressFile = Join-Path $env:TEMP 'almura-convert-progress.txt'
$Utf8 = New-Object System.Text.UTF8Encoding($false)

function Write-Step([string]$text) {
    Write-Host ''
    Write-Host "== $text" -ForegroundColor Cyan
}

function Assert-ServerStopped {
    $running = Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe'" |
        Where-Object { $_.CommandLine -match [regex]::Escape($Server) }
    if ($running) {
        throw "The server in $Server is running (process $($running.ProcessId -join ', ')); stop it first."
    }
}

function Set-ServerProperty([string]$key, [string]$value) {
    $file = Join-Path $Server 'server.properties'
    $lines = [System.IO.File]::ReadAllLines($file)
    $found = $false
    for ($i = 0; $i -lt $lines.Length; $i++) {
        if ($lines[$i] -match "^$([regex]::Escape($key))=") {
            $lines[$i] = "$key=$value"
            $found = $true
        }
    }
    if (-not $found) { $lines += "$key=$value" }
    [System.IO.File]::WriteAllLines($file, $lines, $Utf8)
}

# Runs the converter (./gradlew convertWorld) with the given -Palmura.convert.* options, its progress as a bar every 15 seconds
function Invoke-Converter([string]$label, [hashtable]$props, [int]$stepIndex, [int]$stepCount) {
    Remove-Item $ProgressFile -ErrorAction SilentlyContinue
    $options = [ordered]@{ from = $Legacy; to = $Target; progress = $ProgressFile; threads = $ConvertThreads }
    foreach ($key in $props.Keys) { $options[$key] = $props[$key] }
    $arguments = @('convertWorld', '--console=plain')
    foreach ($key in $options.Keys) {
        $arg = "-Palmura.convert.$key=$($options[$key])"
        if ($arg -match '\s') { $arg = '"' + $arg + '"' }
        $arguments += $arg
    }
    $log = Join-Path $LogDir "$label.log"
    $env:JAVA_HOME = $Java
    $env:JAVA_TOOL_OPTIONS = "-Djdk.net.unixdomain.tmpdir=$Repo\.gradle\udstmp"
    $process = Start-Process -FilePath (Join-Path $Repo 'gradlew.bat') -ArgumentList $arguments -WorkingDirectory $Repo `
        -RedirectStandardOutput $log -RedirectStandardError "$log.err" -NoNewWindow -PassThru
    $null = $process.Handle
    $started = Get-Date
    while (-not $process.WaitForExit(15000)) {
        Show-Progress $label $started $stepIndex $stepCount
    }
    Show-Progress $label $started $stepIndex $stepCount
    $process.WaitForExit()
    if ($process.ExitCode -ne 0) {
        Get-Content $log -Tail 30 | Write-Host
        throw "$label failed (exit $($process.ExitCode)); see $log"
    }
    Get-Content $log | Where-Object { $_ -match '^(World|Regions|Players|Markets|Report and|Spawn made)' } | Write-Host
}

function Show-Progress([string]$label, [datetime]$started, [int]$stepIndex, [int]$stepCount) {
    $elapsed = (Get-Date) - $started
    $status = "running for $([int]$elapsed.TotalMinutes) min"
    $percent = 0
    if (Test-Path $ProgressFile) {
        $parts = (Get-Content $ProgressFile -TotalCount 1) -split "`t"
        if ($parts.Length -ge 3 -and [int]$parts[2] -gt 0) {
            $done = [int]$parts[1]
            $total = [int]$parts[2]
            $percent = [int](100 * $done / $total)
            $status = "$($parts[0]): $done of $total regions"
            if ($done -gt 0) {
                $left = [timespan]::FromSeconds($elapsed.TotalSeconds / $done * ($total - $done))
                $status += ", about $([int]$left.TotalMinutes) min left"
            }
        }
    }
    Write-Progress -Id 1 -ParentId 0 -Activity $label -Status $status -PercentComplete $percent
}

# ---- Tasks

function Sync-ConvertMods {
    $into = Join-Path $Repo 'runs\convert-mods'
    New-Item -ItemType Directory -Force $into | Out-Null
    foreach ($mod in $ConvertMods) {
        $jar = Get-ChildItem (Join-Path $Server 'mods') -Filter "$mod-*.jar" -File | Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if (-not $jar) {
            Write-Host "  $mod`: not in the server's mods, left as it is" -ForegroundColor Yellow
            continue
        }
        Get-ChildItem $into -Filter "$mod-*.jar" -File | Where-Object { $_.Name -ne $jar.Name } | Remove-Item
        Copy-Item $jar.FullName $into -Force
        Write-Host "  $($jar.Name)"
    }
}

function Reset-World {
    $baseWorld = Join-Path $Baseline $WorldName
    if (-not (Test-Path (Join-Path $baseWorld 'level.dat'))) {
        throw "No base world at $baseWorld; make it first (-PrepareBaseline, start and stop the server, -SaveBaseline)."
    }
    if (Test-Path $Target) {
        if (-not $Yes) {
            $answer = Read-Host "Replace $Target with a fresh copy of the base world? (y/n)"
            if ($answer -ne 'y') { throw 'Stopped: the world was not replaced.' }
        }
        Remove-Item -Recurse -Force $Target
    }
    Copy-Item -Recurse $baseWorld $Target
    $database = Join-Path $Server 'config\almura\database'
    New-Item -ItemType Directory -Force $database | Out-Null
    Copy-Item (Join-Path $Baseline 'almura.mv.db') (Join-Path $database 'almura.mv.db') -Force
    Remove-Item (Join-Path $database 'almura.trace.db') -ErrorAction SilentlyContinue
    Write-Host "  $Target and the stores and exchanges database are the base's again"
}

# 3.5's config copy, beside $Legacy
$LegacyRoot = Split-Path $Legacy -Parent

# GriefDefender's claims and player data (griefdefender\migrate.py)
function Invoke-Claims {
    $backup = Join-Path $Server "almura-convert-backups\$Stamp\griefdefender"
    & python -I (Join-Path $PSScriptRoot 'griefdefender\migrate.py') --legacy (Join-Path $LegacyRoot 'config\griefdefender') `
        --legacy-worlds $Legacy --server $Server --backup $backup 2>&1 | Tee-Object -FilePath (Join-Path $LogDir 'Claims.log')
    if ($LASTEXITCODE -ne 0) { throw "Claims failed (exit $LASTEXITCODE)" }
}

# Nucleus's warps and first-join spawn (nucleus\warps.py)
function Invoke-Warps {
    $backup = Join-Path $Server "almura-convert-backups\$Stamp\nucleus"
    & python -I (Join-Path $PSScriptRoot 'nucleus\warps.py') --legacy $Legacy --legacy-nucleus (Join-Path $LegacyRoot 'nucleus') `
        --server $Server --backup $backup 2>&1 | Tee-Object -FilePath (Join-Path $LogDir 'Warps.log')
    if ($LASTEXITCODE -ne 0) { throw "Warps failed (exit $LASTEXITCODE)" }
}

function Invoke-CustomNpcs {
    $script = Join-Path $PSScriptRoot 'customnpcs\migrate.py'
    if (-not (Test-Path $script)) {
        Write-Host "  Skipped: $script isn't there yet" -ForegroundColor Yellow
        return
    }
    $backup = Join-Path $Server "almura-convert-backups\$Stamp\customnpcs"
    New-Item -ItemType Directory -Force $backup | Out-Null
    & python -I $script --legacy $Legacy --world $Target --backup $backup --worlds ($NpcWorlds -join ',') --progress $ProgressFile 2>&1 |
        Tee-Object -FilePath (Join-Path $LogDir 'CustomNPCs.log')
    if ($LASTEXITCODE -ne 0) { throw "CustomNPCs failed (exit $LASTEXITCODE)" }
}

# SGCraft's addresses for 3.5's worlds: 3.5's gates stand a chunk apart, so their worlds' address cells are one chunk. SGCraft records a
# world's layout the first time the world loads, so this has to be set before the base world is made (see -PrepareBaseline)
$SgcraftOneChunkWorlds = @('minecraft:overworld', 'minecraft:the_nether', 'mocreatures:wyvernlairworld', 'almura:faerun',
    'terraincontrol:orilla', 'terraincontrol:asgard', 'terraincontrol:atlantis', 'terraincontrol:cemaria', 'terraincontrol:forestriver',
    'terraincontrol:keystone', 'terraincontrol:tollana', 'terraincontrol:zeal')
# 3.5 worlds whose CustomNPCs NPCs and waypoints are taken (customnpcs\migrate.py WORLD_DIRS)
$NpcWorlds = @('Dakara', 'DIM-1', 'DIM-17', 'Orilla', 'Asgard', 'Atlantis', 'Cemaria', 'Faerun', 'ForestRiver', 'Keystone', 'Tollana', 'Zeal')
function Set-SgcraftConfig {
    $file = Join-Path $Server 'config\sgcraft-server.json'
    $config = [pscustomobject]@{}
    if (Test-Path $file) { $config = Get-Content $file -Raw | ConvertFrom-Json }
    if (-not $config.addresses) { $config | Add-Member -NotePropertyName addresses -NotePropertyValue ([pscustomobject]@{}) -Force }
    if (-not $config.addresses.worlds) { $config.addresses | Add-Member -NotePropertyName worlds -NotePropertyValue ([pscustomobject]@{}) -Force }
    foreach ($world in $SgcraftOneChunkWorlds) {
        $config.addresses.worlds | Add-Member -NotePropertyName $world -NotePropertyValue ([pscustomobject]@{ cell_chunks = 1 }) -Force
    }
    [System.IO.File]::WriteAllText($file, ($config | ConvertTo-Json -Depth 20), $Utf8)
    Write-Host "  $file`: cell_chunks = 1 for $($SgcraftOneChunkWorlds -join ', ')"
}

# 3.5's player names into 4.0's usercache.json, so exchange sellers and the like show by name; 4.0's own entries are kept, last
function Merge-UserCache {
    $file = Join-Path $Server 'usercache.json'
    $legacyFile = Join-Path (Split-Path $Legacy -Parent) 'usercache.json'
    # Windows PowerShell hands a JSON array on as one item: enumerate it
    $current = @()
    if (Test-Path $file) { $current = @(Get-Content $file -Raw | ConvertFrom-Json | ForEach-Object { $_ }) }
    $old = @(Get-Content $legacyFile -Raw | ConvertFrom-Json | ForEach-Object { $_ })
    $known = @{}
    foreach ($entry in $current) { $known[$entry.uuid] = $true; $known[$entry.name.ToLowerInvariant()] = $true }
    $expires = (Get-Date).AddDays(30).ToString('yyyy-MM-dd HH:mm:ss ') + (Get-Date).ToString('zzz').Replace(':', '')
    $added = @()
    foreach ($entry in $old) {
        if ($entry.name -like '`[*' -or $known.ContainsKey($entry.uuid) -or $known.ContainsKey($entry.name.ToLowerInvariant())) { continue }
        $known[$entry.uuid] = $true
        $known[$entry.name.ToLowerInvariant()] = $true
        $added += [pscustomobject][ordered]@{ uuid = $entry.uuid; name = $entry.name; expiresOn = $expires }
    }
    $merged = @($added) + @($current)
    [System.IO.File]::WriteAllText($file, (ConvertTo-Json -InputObject $merged -Compress -Depth 5), $Utf8)
    Write-Host "  $($added.Count) 3.5 names added, $($current.Count) kept"
    Merge-UsernameCache $merged
}

# The same names into NeoForge's usernamecache.json, which never expires: GriefDefender names claim owners from LuckPerms or
# this file, and shows the UUID of an owner who isn't in either (one who hasn't joined 4.0 yet). Its own entries are kept.
function Merge-UsernameCache($entries) {
    $file = Join-Path $Server 'usernamecache.json'
    $names = [ordered]@{}
    if (Test-Path $file) {
        $existing = Get-Content $file -Raw | ConvertFrom-Json
        if ($existing) { foreach ($p in $existing.PSObject.Properties) { $names[$p.Name] = $p.Value } }
    }
    $added = 0
    foreach ($entry in $entries) {
        if ($entry.name -like '`[*' -or $names.Contains($entry.uuid)) { continue }
        $names[$entry.uuid] = $entry.name
        $added++
    }
    [System.IO.File]::WriteAllText($file, (ConvertTo-Json -InputObject $names -Depth 5), $Utf8)
    Write-Host "  usernamecache.json: $added names added, $($names.Count) in all"
}

# 3.5's worlds that must load while the base world is made, so SGCraft records their symbol and address layout (Sponge's
# load-on-startup is turned on for that one start, then back off)
$BaselineWorlds = @('terraincontrol\asgard', 'terraincontrol\orilla', 'terraincontrol\atlantis', 'terraincontrol\cemaria',
    'terraincontrol\forestriver', 'terraincontrol\keystone', 'terraincontrol\tollana', 'terraincontrol\zeal', 'minecraft\the_nether',
    'mocreatures\wyvernlairworld', 'almura\faerun')
# Worlds that load when the server starts after a migration, as on 3.5 (the rest load from World Control)
$AutoloadWorlds = @('terraincontrol\orilla', 'terraincontrol\asgard')
function Set-Autoload {
    foreach ($world in $BaselineWorlds) { Set-LoadOnStartup $world ($AutoloadWorlds -contains $world) }
}
function Set-LoadOnStartup([string]$world, [bool]$load) {
    $file = Join-Path $Server "config\sponge\worlds\$world.conf"
    if (-not (Test-Path $file)) { Write-Host "  $file isn't there" -ForegroundColor Yellow; return }
    $text = [System.IO.File]::ReadAllText($file)
    # Sponge leaves the setting out while it is the default (true): turning it off adds it under world { }
    if ($text -match 'load-on-startup=(true|false)') {
        $text = $text -replace 'load-on-startup=(true|false)', "load-on-startup=$($load.ToString().ToLowerInvariant())"
    } elseif (-not $load) {
        $text = $text.TrimEnd() + "`nworld {`n    load-on-startup=false`n}`n"
    }
    [System.IO.File]::WriteAllText($file, $text, $Utf8)
    Write-Host "  $world`: load-on-startup=$($load.ToString().ToLowerInvariant())"
}

function Set-LevelName {
    Set-ServerProperty 'level-name' $WorldName
    Write-Host "  server.properties: level-name=$WorldName"
}

# ---- Base world

if ($PrepareBaseline) {
    Assert-ServerStopped
    if (Test-Path $Target) { throw "$Target already exists; move it away first, so the server makes a fresh world there." }
    New-Item -ItemType Directory -Force $Target | Out-Null
    # The TerrainControl worlds' datapack and the mods' per-world settings from the current world
    $properties = Get-Content (Join-Path $Server 'server.properties')
    $current = ($properties | Where-Object { $_ -match '^level-name=' }) -replace '^level-name=', ''
    $source = Join-Path $Server $current
    # The level being remade has nothing to copy: the saved base world's
    if (-not (Test-Path (Join-Path $source 'datapacks'))) { $source = Join-Path $Baseline $WorldName }
    foreach ($folder in @('datapacks', 'serverconfig')) {
        if (Test-Path (Join-Path $source $folder)) { Copy-Item -Recurse (Join-Path $source $folder) $Target }
    }
    # Almura's own worlds (3.5's Faerun)
    $packs = Join-Path $Target 'datapacks'
    New-Item -ItemType Directory -Force $packs | Out-Null
    Copy-Item -Recurse -Force (Join-Path $PSScriptRoot 'datapack\almura-worlds') $packs
    Set-ServerProperty 'level-name' $WorldName
    # SGCraft's address layouts and symbols are recorded as the worlds first load: set them up for that start
    Set-SgcraftConfig
    foreach ($world in $BaselineWorlds) { Set-LoadOnStartup $world $true }
    Write-Host "Made $Target with $current's datapacks and serverconfig; level-name=$WorldName (was $current)."
    Write-Host 'Now start the server once so it generates the world, stop it, then run: .\convert-all.ps1 -SaveBaseline'
    return
}

if ($SaveBaseline) {
    Assert-ServerStopped
    if (-not (Test-Path (Join-Path $Target 'level.dat'))) { throw "$Target has no level.dat; start and stop the server once first." }
    if (Test-Path (Join-Path $Baseline $WorldName)) {
        if (-not $Yes) {
            $answer = Read-Host "Replace the saved base world in $Baseline? (y/n)"
            if ($answer -ne 'y') { return }
        }
        Remove-Item -Recurse -Force (Join-Path $Baseline $WorldName)
    }
    New-Item -ItemType Directory -Force $Baseline | Out-Null
    Copy-Item -Recurse $Target (Join-Path $Baseline $WorldName)
    if (-not (Test-Path (Join-Path $Baseline 'almura.mv.db'))) {
        Copy-Item $CleanDatabase (Join-Path $Baseline 'almura.mv.db')
    }
    foreach ($world in $BaselineWorlds) { Set-LoadOnStartup $world $false }
    Write-Host "Saved $Target as the base world in $Baseline."
    return
}

# ---- Run

Assert-ServerStopped
New-Item -ItemType Directory -Force $LogDir | Out-Null
$todo = @($Steps | Where-Object { -not $Only -or $Only -contains $_.Name })
if ($Only) {
    $unknown = @($Only | Where-Object { $name = $_; -not ($Steps | Where-Object { $_.Name -eq $name }) })
    if ($unknown) { throw "Unknown steps: $($unknown -join ', '). Steps: $(($Steps | ForEach-Object { $_.Name }) -join ', ')" }
}
$runStarted = Get-Date
for ($i = 0; $i -lt $todo.Count; $i++) {
    $step = $todo[$i]
    Write-Progress -Id 0 -Activity '3.5 to 4.0 migration' -Status "Step $($i + 1) of $($todo.Count): $($step.Name)" -PercentComplete ([int](100 * $i / $todo.Count))
    Write-Step "$($step.Name) ($($i + 1)/$($todo.Count))"
    $stepStarted = Get-Date
    switch ($step.Kind) {
        'world'  {
            $props = @{ world = $step.World }
            if ($step.Props) { foreach ($key in $step.Props.Keys) { $props[$key] = $step.Props[$key] } }
            Invoke-Converter $step.Name $props $i $todo.Count
        }
        'gradle' { Invoke-Converter $step.Name $step.Props $i $todo.Count }
        'task'   { & $step.Task }
    }
    Write-Progress -Id 1 -ParentId 0 -Activity $step.Name -Completed
    Write-Host ("  done in {0:N1} min" -f ((Get-Date) - $stepStarted).TotalMinutes)
}
Write-Progress -Id 0 -Activity '3.5 to 4.0 migration' -Completed
Write-Host ''
Write-Host ("Finished in {0:N1} min. Logs: $LogDir" -f ((Get-Date) - $runStarted).TotalMinutes) -ForegroundColor Green
