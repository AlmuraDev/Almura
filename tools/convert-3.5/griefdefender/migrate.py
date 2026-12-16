"""
Almura 3.5 -> 4.0 GriefDefender migration: claims and player data.

3.5 ran GriefDefender 3.0 (Sponge, MC 1.12.2, hocon storage); 4.0 runs GriefDefender 3.2 (NeoForge, MC 26.3, hocon storage).
Both read the same claim and player data files, so a claim file is carried over as it is, with only:
  - world-uuid set to the 4.0 world's UUID (from world_uuid.conf),
  - its Y bounds widened where the 4.0 world is taller (see WORLD_HEIGHTS),
and it goes into the 4.0 world's folder under the same path below ClaimData (basic\\subdivision\\<uuid> and so on).
Which 3.5 world a claim belongs to is read from its world-uuid, never from its folder name.

Re-running is safe and gives the same result: the claims of every 4.0 world that receives 3.5's are replaced each time
(wilderness files are kept), and each run backs up what it replaces into a new <backup>\\<time>\\ folder.

  python -I migrate.py --legacy <3.5 config\\griefdefender> --legacy-worlds <3.5 Dakara> --server <4.0 server root>
                       --backup <folder> [--out <trial folder>] [--dry-run]

  --legacy         3.5's config\\griefdefender (worlds\\..., GlobalPlayerData\\, claimgroups\\)
  --legacy-worlds  3.5's main world folder: level_sponge.dat for the main world, <World>\\level_sponge.dat for the others
  --server         4.0 server root (config\\griefdefender, usercache.json, server.properties)
  --backup         folder for copies of the 4.0 files that get replaced (a <time> folder is made in it per run)
  --out            write the result under <out>\\config\\griefdefender instead of into the server (the server is only read)
  --dry-run        report only, write nothing (not even backups)

The 4.0 server must be stopped unless --out or --dry-run is given. Exit code 0 on success, 1 on failure (2 for bad arguments).
"""
import argparse
import datetime
import gzip
import hashlib
import io
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import uuid

# ==== 3.5 worlds -> 4.0 worlds ======================================================================================
# 3.5 world folder (as in the 3.5 Dakara folder) -> 4.0 dimension key; None = no 4.0 world (claims there are skipped)
WORLD_KEYS = {
    'Dakara': 'minecraft:overworld',
    'DIM-1': 'minecraft:the_nether',
    'DIM1': 'minecraft:the_end',
    'DIM-17': 'mocreatures:wyvernlairworld',
    'Faerun': 'almura:faerun',
    'Asgard': 'terraincontrol:asgard',
    'Atlantis': 'terraincontrol:atlantis',
    'Cemaria': 'terraincontrol:cemaria',
    'ForestRiver': 'terraincontrol:forestriver',
    'Highgarden': 'terraincontrol:highgarden',
    'Keystone': 'terraincontrol:keystone',
    'Marion': 'terraincontrol:marion',
    'Orilla': 'terraincontrol:orilla',
    'Tollana': 'terraincontrol:tollana',
    'Zeal': 'terraincontrol:zeal',
    'Atlantis-Nether': None, 'Atlantis-End': None,
    'Cemaria-Nether': None, 'Cemaria-End': None,
    'Keystone-Nether': None, 'Keystone-End': None,
}

# 4.0 world heights, lowest and highest block: (min_y, min_y + height - 1) of the world's dimension type, as the 2D claims
# GriefDefender 3.2 makes in 4.0 have them (e.g. -64..319 in the overworld).
#   minecraft:overworld, almura:faerun (type minecraft:overworld): min_y -64, height 384
#   terraincontrol:* (type terraincontrol:tall, in the TerrainControl jar): min_y 0, height 1024
#   minecraft:the_nether, minecraft:the_end, mocreatures:wyvernlairworld: min_y 0, height 256 (as 1.12)
# The world converter keeps every block at its 1.12 Y, so a claim's Y bounds stay, except:
#   - a 2D claim (cuboid=false) is a whole column, so it spans the 4.0 world's full height;
#   - a 3D claim's lower bound in 1.12's bedrock layers (0-4) goes to the 4.0 world's floor, and an upper bound at 1.12's
#     ceiling (255 or above) to the 4.0 world's ceiling, when that is further out: a claim that reached bedrock or the sky in
#     1.12 still does (the 1.12 bedrock in the overworld is now ground, with new ground down to -64 below it);
#   - a subdivision never reaches past its parent.
# (GriefDefender 3.2 itself widens a 2D claim spanning exactly 0..255 when it loads one, to Level.getMaxY() - 1 at the top.)
LEGACY_FLOOR_Y, LEGACY_CEILING_Y = 4, 255
OVERWORLD_HEIGHT = (-64, 319)
TALL_HEIGHT = (0, 1023)
VANILLA_256_HEIGHT = (0, 255)


def world_height(key):
    if key in ('minecraft:overworld', 'almura:faerun'):
        return OVERWORLD_HEIGHT
    if key.startswith('terraincontrol:'):
        return TALL_HEIGHT
    return VANILLA_256_HEIGHT


def world_folder(key):
    """GriefDefender 3.2's folder for a world, below config\\griefdefender\\worlds: <namespace>\\<path, / and \\ as _>."""
    ns, path = key.split(':', 1)
    return os.path.join(ns.lower(), path.lower().replace('/', '_').replace('\\', '_'))


UUID_RE = re.compile(r'^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$')
ADMIN_UUID = '00000000-0000-0000-0000-000000000000'


# ==== NBT (level_sponge.dat) ========================================================================================
def _nbt_payload(f, t):
    if t == 1: return struct.unpack('>b', f.read(1))[0]
    if t == 2: return struct.unpack('>h', f.read(2))[0]
    if t == 3: return struct.unpack('>i', f.read(4))[0]
    if t == 4: return struct.unpack('>q', f.read(8))[0]
    if t == 5: return struct.unpack('>f', f.read(4))[0]
    if t == 6: return struct.unpack('>d', f.read(8))[0]
    if t == 7:
        n = struct.unpack('>i', f.read(4))[0]
        return f.read(n)
    if t == 8:
        n = struct.unpack('>H', f.read(2))[0]
        return f.read(n).decode('utf-8', 'replace')
    if t == 9:
        et = f.read(1)[0]
        n = struct.unpack('>i', f.read(4))[0]
        return [_nbt_payload(f, et) for _ in range(n)]
    if t == 10:
        d = {}
        while True:
            ct = f.read(1)[0]
            if ct == 0:
                return d
            n = struct.unpack('>H', f.read(2))[0]
            name = f.read(n).decode('utf-8', 'replace')
            d[name] = _nbt_payload(f, ct)
    if t == 11:
        n = struct.unpack('>i', f.read(4))[0]
        return list(struct.unpack('>%di' % n, f.read(4 * n)))
    if t == 12:
        n = struct.unpack('>i', f.read(4))[0]
        return list(struct.unpack('>%dq' % n, f.read(8 * n)))
    raise ValueError('bad NBT tag type %d' % t)


def read_nbt(path):
    with open(path, 'rb') as fh:
        raw = fh.read()
    try:
        raw = gzip.decompress(raw)
    except OSError:
        pass
    f = io.BytesIO(raw)
    t = f.read(1)[0]
    n = struct.unpack('>H', f.read(2))[0]
    f.read(n)
    return _nbt_payload(f, t)


def sponge_world_uuid(level_sponge):
    data = read_nbt(level_sponge).get('SpongeData', {})
    most, least = data.get('UUIDMost'), data.get('UUIDLeast')
    if most is None or least is None:
        return None
    return str(uuid.UUID(int=((most & (2 ** 64 - 1)) << 64) | (least & (2 ** 64 - 1))))


# ==== HOCON (as configurate writes it) ==============================================================================
class HoconError(Exception):
    pass


class Hocon:
    """
    A small reader for the HOCON configurate writes: objects, arrays, quoted and unquoted values, comments. Values become
    dicts, lists and strings. For the members of the object at depth 1 (inside the root's one object, e.g. GriefDefender
    { ... }) it also keeps where each value starts and ends in the text, so single values can be replaced in place.
    """

    def __init__(self, text):
        self.s = text
        self.i = 0
        self.spans = {}

    def error(self, msg):
        line = self.s.count('\n', 0, self.i) + 1
        raise HoconError('%s at line %d' % (msg, line))

    def ws(self, newlines=True):
        s = self.s
        while self.i < len(s):
            c = s[self.i]
            if c in ' \t\r' or (newlines and c == '\n') or c == '\ufeff':
                self.i += 1
            elif c == '#' or s.startswith('//', self.i):
                while self.i < len(s) and s[self.i] != '\n':
                    self.i += 1
            else:
                break

    def parse(self):
        self.ws()
        if self.i < len(self.s) and self.s[self.i] == '{':
            self.i += 1
            root = self.members('}', 0)
            self.i += 1
        else:
            root = self.members(None, 0)
        self.ws()
        if self.i != len(self.s):
            self.error('trailing text')
        return root

    def key(self):
        s = self.s
        if s[self.i] == '"':
            return self.quoted()
        start = self.i
        while self.i < len(s) and s[self.i] not in '=:{ \t\r\n[]},#':
            self.i += 1
        if self.i == start:
            self.error('expected a key')
        return s[start:self.i]

    def members(self, close, depth):
        out = {}
        s = self.s
        while True:
            self.ws()
            if self.i >= len(s):
                if close is None:
                    return out
                self.error('unclosed object')
            if s[self.i] == close:
                return out
            if s[self.i] == ',':
                self.i += 1
                continue
            k = self.key()
            self.ws(newlines=False)
            if self.i < len(s) and s[self.i] in '=:':
                self.i += 1
                self.ws(newlines=False)
            elif self.i >= len(s) or s[self.i] != '{':
                self.error('expected = or { after key %s' % k)
            start = self.i
            v = self.value(depth + 1)
            if depth == 1:
                self.spans[k] = (start, self.i)
            if k in out and isinstance(out[k], dict) and isinstance(v, dict):
                out[k].update(v)
            else:
                out[k] = v

    def value(self, depth):
        s = self.s
        c = s[self.i] if self.i < len(s) else ''
        if c == '{':
            self.i += 1
            v = self.members('}', depth)
            self.i += 1
            return v
        if c == '[':
            self.i += 1
            items = []
            while True:
                self.ws()
                if self.i >= len(s):
                    self.error('unclosed array')
                if s[self.i] == ']':
                    self.i += 1
                    return items
                if s[self.i] == ',':
                    self.i += 1
                    continue
                items.append(self.value(depth + 1))
        if s.startswith('"""', self.i):
            end = s.find('"""', self.i + 3)
            if end < 0:
                self.error('unclosed """ string')
            v = s[self.i + 3:end]
            self.i = end + 3
            return v
        if c == '"':
            return self.quoted()
        start = self.i
        while self.i < len(s) and s[self.i] not in '\n,}]#':
            if s.startswith('//', self.i):
                break
            self.i += 1
        v = s[start:self.i].rstrip(' \t\r')
        self.i = start + len(v)
        if not v:
            self.error('expected a value')
        return v

    def quoted(self):
        s = self.s
        j = self.i + 1
        while j < len(s):
            if s[j] == '\\':
                j += 2
                continue
            if s[j] == '"':
                break
            if s[j] == '\n':
                self.error('newline in a quoted string')
            j += 1
        else:
            self.error('unclosed string')
        raw = s[self.i:j + 1]
        self.i = j + 1
        try:
            return json.loads(raw)
        except ValueError:
            self.error('bad string %s' % raw[:40])


def parse_hocon(text):
    h = Hocon(text)
    return h.parse(), h.spans


def corner(value):
    """A 'x;y;z' corner as three ints, or None."""
    if not isinstance(value, str):
        return None
    parts = value.split(';')
    if len(parts) != 3:
        return None
    try:
        return [int(p) for p in parts]
    except ValueError:
        return None


# ==== world_uuid.conf ===============================================================================================
def read_world_uuids(path):
    if not os.path.isfile(path):
        return {}
    with open(path, encoding='utf-8') as fh:
        data, _ = parse_hocon(fh.read())
    root = data.get('GriefDefender', {})
    uuids = root.get('uuids', {}) if isinstance(root, dict) else {}
    return {k: str(uuid.UUID(v)) for k, v in uuids.items()}


def write_world_uuids(path, uuids):
    lines = ['GriefDefender {', '    # A list of worlds mapped to their respective UUID.', '    uuids {']
    for k in sorted(uuids):
        lines.append('        %s=%s' % (json.dumps(k), uuids[k]))
    lines += ['    }', '}', '']
    write_text(path, '\n'.join(lines))


# ==== files =========================================================================================================
def read_text(path):
    with open(path, encoding='utf-8', newline='') as fh:
        return fh.read()


def write_text(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    tmp = path + '.tmp'
    with open(tmp, 'w', encoding='utf-8', newline='') as fh:
        fh.write(text)
    os.replace(tmp, path)


def copy_tree_into(src, dst):
    """Copy a file or folder to dst (a folder is merged into dst)."""
    if os.path.isdir(src):
        for base, dirs, files in os.walk(src):
            rel = os.path.relpath(base, src)
            os.makedirs(os.path.join(dst, rel), exist_ok=True)
            for f in files:
                shutil.copy2(os.path.join(base, f), os.path.join(dst, rel, f))
    elif os.path.isfile(src):
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        shutil.copy2(src, dst)


def server_running(server):
    """True when a java process runs from the 4.0 server folder."""
    root = os.path.abspath(server).lower().rstrip('\\/')
    try:
        out = subprocess.run(['powershell', '-NoProfile', '-Command',
                              "Get-CimInstance Win32_Process -Filter \"Name='java.exe' or Name='javaw.exe'\" | "
                              "ForEach-Object { $_.CommandLine }"],
                             capture_output=True, text=True, timeout=60).stdout.lower()
    except Exception:
        return False
    return any(root in line and ('server.jar' in line or 'nogui' in line or 'neoforge' in line)
               for line in out.splitlines())


def offline_uuid(name):
    """The UUID an offline-mode server gives a player name (UUID v3 of 'OfflinePlayer:<name>')."""
    h = bytearray(hashlib.md5(('OfflinePlayer:' + name).encode('utf-8')).digest())
    h[6] = (h[6] & 0x0f) | 0x30
    h[8] = (h[8] & 0x3f) | 0x80
    return str(uuid.UUID(bytes=bytes(h)))


def player_names(server):
    """UUID -> name from the 4.0 server's usercache.json and usernamecache.json (read only)."""
    names = {}
    try:
        with open(os.path.join(server, 'usernamecache.json'), encoding='utf-8') as fh:
            for k, v in json.load(fh).items():
                names[k.lower()] = v
    except (OSError, ValueError):
        pass
    try:
        with open(os.path.join(server, 'usercache.json'), encoding='utf-8') as fh:
            for e in json.load(fh):
                names.setdefault(e.get('uuid', '').lower(), e.get('name'))
    except (OSError, ValueError):
        pass
    return names


def server_property(server, key):
    try:
        with open(os.path.join(server, 'server.properties'), encoding='utf-8') as fh:
            for line in fh:
                if line.startswith(key + '='):
                    return line.split('=', 1)[1].strip()
    except OSError:
        pass
    return None


# ==== the migration =================================================================================================
class Report:
    def __init__(self):
        self.lines = []

    def __call__(self, msg=''):
        self.lines.append(msg)
        print(msg, flush=True)


def legacy_worlds(folder):
    """3.5 world UUID -> world folder name, from level_sponge.dat of the main world and each world folder in it."""
    worlds = {}
    main = os.path.join(folder, 'level_sponge.dat')
    if os.path.isfile(main):
        worlds[sponge_world_uuid(main)] = os.path.basename(os.path.abspath(folder))
    for name in sorted(os.listdir(folder)):
        f = os.path.join(folder, name, 'level_sponge.dat')
        if os.path.isfile(f):
            u = sponge_world_uuid(f)
            if u:
                worlds[u] = name
    worlds.pop(None, None)
    return worlds


def scan_claims(legacy_gd):
    """Every claim file of 3.5 (not wilderness): (path, GD world folder, path below ClaimData)."""
    out = []
    root = os.path.join(legacy_gd, 'worlds')
    for base, dirs, files in os.walk(root):
        dirs.sort()
        parts = os.path.relpath(base, root).split(os.sep)
        if 'ClaimData' not in parts:
            continue
        ci = parts.index('ClaimData')
        below = parts[ci + 1:]
        if below[:1] == ['wilderness']:
            continue
        for f in sorted(files):
            out.append((os.path.join(base, f), '/'.join(parts[:ci]), os.path.join(*(below + [f]))))
    return out


def widen(lo, hi, height, cuboid):
    """Y bounds of a 1.12 claim in its 4.0 world (see the world heights at the top); never narrower than they were."""
    wmin, wmax = height
    if not cuboid:
        return min(lo, wmin), max(hi, wmax)
    nlo = wmin if lo <= LEGACY_FLOOR_Y and wmin < lo else lo
    nhi = wmax if hi >= LEGACY_CEILING_Y and wmax > hi else hi
    return nlo, nhi


def replace_spans(text, edits):
    """edits: list of ((start, end), new text); applied from the end so offsets stay valid."""
    for (start, end), new in sorted(edits, key=lambda e: e[0][0], reverse=True):
        text = text[:start] + new + text[end:]
    return text


def insert_member(text, line):
    """Add a member line before the last closing brace (the root object's)."""
    end = text.rstrip().rfind('}')
    nl = '\r\n' if '\r\n' in text else '\n'
    return text[:end] + '    ' + line + nl + text[end:]


def main():
    p = argparse.ArgumentParser(description='Almura 3.5 -> 4.0 GriefDefender migration')
    p.add_argument('--legacy', required=True, help="3.5's config\\griefdefender")
    p.add_argument('--legacy-worlds', required=True, help="3.5's main world folder (level_sponge.dat files)")
    p.add_argument('--server', required=True, help='4.0 server root')
    p.add_argument('--backup', required=True, help='folder for copies of the replaced 4.0 files')
    p.add_argument('--out', help='trial folder: write under <out>\\config\\griefdefender instead of into the server')
    p.add_argument('--dry-run', action='store_true', help='report only, write nothing')
    args = p.parse_args()
    legacy = os.path.abspath(args.legacy)
    server = os.path.abspath(args.server)
    server_gd = os.path.join(server, 'config', 'griefdefender')
    target_gd = os.path.join(os.path.abspath(args.out), 'config', 'griefdefender') if args.out else server_gd
    for folder in (legacy, args.legacy_worlds, server_gd):
        if not os.path.isdir(folder):
            p.error('missing folder: %s' % folder)
    if not os.path.isdir(os.path.join(legacy, 'worlds')):
        p.error('%s has no worlds folder: is it config\\griefdefender?' % legacy)
    if not args.out and not args.dry_run and server_running(server):
        raise SystemExit('the 4.0 server in %s is running: stop it first' % server)

    stamp = datetime.datetime.now().strftime('%Y-%m-%d_%H-%M-%S')
    backup = os.path.join(os.path.abspath(args.backup), stamp)
    rep = Report()
    rep('GriefDefender migration%s: %s -> %s' % (' (dry run)' if args.dry_run else '', legacy, target_gd))
    rep('4.0 server read from %s; online-mode=%s' % (server, server_property(server, 'online-mode')))

    # -- worlds --------------------------------------------------------------------------------------------------
    worlds = legacy_worlds(args.legacy_worlds)
    rep('\n3.5 worlds (level_sponge.dat):')
    for u, name in sorted(worlds.items(), key=lambda e: e[1].lower()):
        key = WORLD_KEYS.get(name, 'unmapped')
        rep('  %-16s %s -> %s' % (name, u, key if key else '(no 4.0 world)'))
    unknown = [n for n in worlds.values() if n not in WORLD_KEYS]
    if unknown:
        rep('  not in the world table (their claims are skipped): ' + ', '.join(unknown))

    world_uuid_conf = os.path.join(server_gd, 'world_uuid.conf')
    uuids = read_world_uuids(world_uuid_conf)
    added_uuids = {}
    taken = set(uuids.values())
    for u, name in worlds.items():
        key = WORLD_KEYS.get(name)
        if key and key not in uuids:
            # a world 4.0's GriefDefender has not seen yet: it gets the 3.5 world's UUID (it would make a random one)
            new = u if u not in taken else str(uuid.uuid5(uuid.NAMESPACE_URL, 'griefdefender:' + key))
            uuids[key] = new
            added_uuids[key] = new
            taken.add(new)

    # -- claims --------------------------------------------------------------------------------------------------
    claims = []      # dicts: src, rel, key, text, data
    skipped = []     # (what, reason)
    notes = []
    for path, gd_folder, rel in scan_claims(legacy):
        name = os.path.basename(path)
        show = os.path.relpath(path, legacy)
        if not UUID_RE.match(name):
            skipped.append((show, 'file name is not a claim UUID'))
            continue
        try:
            text = read_text(path)
            data, spans = parse_hocon(text)
        except (OSError, UnicodeDecodeError, HoconError) as e:
            skipped.append((show, 'unreadable: %s' % e))
            continue
        gd = data.get('GriefDefender')
        if not isinstance(gd, dict):
            skipped.append((show, 'no GriefDefender { } section'))
            continue
        wu = gd.get('world-uuid')
        try:
            wu = str(uuid.UUID(wu)) if isinstance(wu, str) else None
        except ValueError:
            wu = None
        if wu is None:
            skipped.append((show, 'no world-uuid'))
            continue
        world = worlds.get(wu)
        if world is None:
            skipped.append((show, 'world-uuid %s is no 3.5 world' % wu))
            continue
        key = WORLD_KEYS.get(world)
        if key is None:
            skipped.append((show, '3.5 world %s has no 4.0 world' % world))
            continue
        if gd_folder.split('/')[-1].lower() != world.lower():
            notes.append('%s: in folder %s but its world-uuid is %s\'s' % (show, gd_folder, world))
        lo, hi = corner(gd.get('lesser-boundary-corner')), corner(gd.get('greater-boundary-corner'))
        if lo is None or hi is None:
            skipped.append((show, 'bad or missing boundary corners'))
            continue
        claims.append({'src': show, 'rel': rel, 'key': key, 'world': world, 'text': text, 'spans': spans, 'gd': gd,
                       'id': name.lower(), 'lo': lo, 'hi': hi})

    # subdivisions whose parent is not carried over with them, and claim UUIDs found twice
    by_world_ids = {}
    for c in claims:
        by_world_ids.setdefault(c['key'], {}).setdefault(c['id'], []).append(c)
    for c in claims:
        parent = c['gd'].get('parent')
        if isinstance(parent, str) and parent.strip():
            if parent.lower() not in by_world_ids.get(c['key'], {}):
                notes.append('%s: parent %s is not among the claims migrated into %s' % (c['src'], parent, c['key']))
    for key, ids in by_world_ids.items():
        for cid, cs in ids.items():
            if len(cs) > 1:
                notes.append('claim %s is in %d files (%s), as it was in 3.5: all are kept where 3.5 had them' % (
                    cid, len(cs), ', '.join('%s (claim-type=%s)' % (x['rel'], x['gd'].get('claim-type')) for x in cs)))

    # -- the new claim files -------------------------------------------------------------------------------------
    # Y bounds: widened per world, then each subdivision kept inside its parent (parents first, however deep)
    for c in claims:
        c['ny'] = widen(c['lo'][1], c['hi'][1], world_height(c['key']), str(c['gd'].get('cuboid')).lower() == 'true')
    ids = {}
    for c in claims:
        ids.setdefault((c['key'], c['id']), c)
    for _ in range(8):
        changed = False
        for c in claims:
            parent = ids.get((c['key'], str(c['gd'].get('parent', '')).lower()))
            if parent is None or parent is c:
                continue
            plo, phi = parent['ny']
            lo, hi = c['ny']
            clamped = (max(lo, plo), min(hi, phi))
            if clamped[0] > clamped[1]:
                if not c.get('outside'):
                    notes.append('%s: Y %d..%d is outside its parent\'s %d..%d, left as it is' % (c['src'], lo, hi, plo, phi))
                    c['outside'] = True
                continue
            if clamped != (lo, hi):
                c['ny'] = clamped
                c['clamped'] = True
                changed = True
        if not changed:
            break

    widened = []
    for c in claims:
        gd, spans, text = c['gd'], c['spans'], c['text']
        edits = []
        new_uuid = uuids[c['key']]
        lo, hi = c['lo'], c['hi']
        nlo, nhi = c['ny']
        if (nlo, nhi) != (lo[1], hi[1]):
            widened.append('%s %s: Y %d..%d -> %d..%d%s%s' % (
                c['key'], c['rel'], lo[1], hi[1], nlo, nhi, '' if str(gd.get('cuboid')).lower() == 'true' else ' (2D)',
                ', kept inside its parent' if c.get('clamped') else ''))
            edits.append((spans['lesser-boundary-corner'], '"%d;%d;%d"' % (lo[0], nlo, lo[2])))
            edits.append((spans['greater-boundary-corner'], '"%d;%d;%d"' % (hi[0], nhi, hi[2])))
        if 'world-uuid' in spans:
            edits.append((spans['world-uuid'], new_uuid))
            text = replace_spans(text, edits)
        else:
            text = insert_member(replace_spans(text, edits), 'world-uuid=' + new_uuid)
        # what is written must read back the same apart from the edits
        check, _ = parse_hocon(text)
        cgd = check['GriefDefender']
        assert cgd.get('world-uuid') == new_uuid
        assert corner(cgd.get('lesser-boundary-corner')) == [lo[0], nlo, lo[2]]
        assert corner(cgd.get('greater-boundary-corner')) == [hi[0], nhi, hi[2]]
        assert {k: v for k, v in cgd.items() if k not in ('world-uuid', 'lesser-boundary-corner', 'greater-boundary-corner')} \
            == {k: v for k, v in gd.items() if k not in ('world-uuid', 'lesser-boundary-corner', 'greater-boundary-corner')}
        c['out'] = text

    # -- player data ---------------------------------------------------------------------------------------------
    legacy_pd = os.path.join(legacy, 'GlobalPlayerData')
    server_pd = os.path.join(server_gd, 'GlobalPlayerData')
    players = []     # player data files (UUID names) and GriefDefender's marker files (e.g. _lpmigrated), copied as they are
    markers = []
    for f in sorted(os.listdir(legacy_pd)) if os.path.isdir(legacy_pd) else []:
        src = os.path.join(legacy_pd, f)
        if not os.path.isfile(src):
            continue
        if f.startswith('_') and os.path.getsize(src) == 0:
            markers.append(f)
            continue
        if not UUID_RE.match(f):
            skipped.append(('GlobalPlayerData\\' + f, 'file name is not a player UUID'))
            continue
        try:
            parse_hocon(read_text(src))
        except (OSError, UnicodeDecodeError, HoconError) as e:
            skipped.append(('GlobalPlayerData\\' + f, 'unreadable: %s' % e))
            continue
        players.append(f)
    server_players = set(os.listdir(server_pd)) if os.path.isdir(server_pd) else set()
    only_40 = sorted(server_players - set(players) - set(markers))
    same = sum(1 for f in players if f in server_players and
               open(os.path.join(legacy_pd, f), 'rb').read() == open(os.path.join(server_pd, f), 'rb').read())

    # other 3.5 per-claim / per-player data
    extra = []
    for sub in ('claimgroups', 'snapshots'):
        d = os.path.join(legacy, sub)
        files = [os.path.join(b, f) for b, _, fs in os.walk(d) for f in fs] if os.path.isdir(d) else []
        extra.append('%s: %d file(s)%s' % (sub, len(files), ' (not migrated)' if files else ''))

    # -- the 4.0 worlds whose claims are replaced ----------------------------------------------------------------
    keys = sorted({c['key'] for c in claims} | {WORLD_KEYS[w] for w in worlds.values() if WORLD_KEYS.get(w)})
    replaced = []    # 4.0 claim files (not wilderness) that the run removes
    for key in keys:
        cd = os.path.join(server_gd, 'worlds', world_folder(key), 'ClaimData')
        for base, dirs, files in os.walk(cd):
            rel = os.path.relpath(base, cd).split(os.sep)
            if rel[:1] == ['wilderness']:
                continue
            replaced += [os.path.join(base, f) for f in files]
    other_claims = []
    worlds_dir = os.path.join(server_gd, 'worlds')
    if os.path.isdir(worlds_dir):
        for ns in sorted(os.listdir(worlds_dir)):
            for w in sorted(os.listdir(os.path.join(worlds_dir, ns))) if os.path.isdir(os.path.join(worlds_dir, ns)) else []:
                if '%s:%s' % (ns, w) in keys:
                    continue
                cd = os.path.join(worlds_dir, ns, w, 'ClaimData')
                n = sum(len(fs) for b, _, fs in os.walk(cd) if 'wilderness' not in os.path.relpath(b, cd).split(os.sep))
                if n:
                    other_claims.append('%s:%s (%d claim files, left alone)' % (ns, w, n))

    # the 4.0 claims that have no 3.5 claim of the same UUID in their world (4.0's own, e.g. test claims)
    removed_only_40 = []
    incoming = {(c['key'], c['id']) for c in claims}
    for f in replaced:
        rel = os.path.relpath(f, os.path.join(server_gd, 'worlds'))
        ns, w = rel.split(os.sep)[:2]
        if ('%s:%s' % (ns, w), os.path.basename(f).lower()) not in incoming:
            try:
                d, _ = parse_hocon(read_text(f))
                g = d.get('GriefDefender', {})
                what = 'claim-type=%s, owner %s, created %s' % (g.get('claim-type'), g.get('owner-uuid'), g.get('date-created'))
            except (OSError, UnicodeDecodeError, HoconError):
                what = 'unreadable'
            removed_only_40.append('worlds\\%s (%s)' % (rel, what))

    # -- write ---------------------------------------------------------------------------------------------------
    if not args.dry_run:
        # backups first: every replaced ClaimData folder, world_uuid.conf and GlobalPlayerData as they are now
        for key in keys:
            src = os.path.join(server_gd, 'worlds', world_folder(key), 'ClaimData')
            if os.path.isdir(src):
                copy_tree_into(src, os.path.join(backup, 'config', 'griefdefender', 'worlds', world_folder(key), 'ClaimData'))
        copy_tree_into(world_uuid_conf, os.path.join(backup, 'config', 'griefdefender', 'world_uuid.conf'))
        copy_tree_into(server_pd, os.path.join(backup, 'config', 'griefdefender', 'GlobalPlayerData'))

        # clear the claims (not wilderness) of every receiving world in the target, then write 3.5's
        for key in keys:
            cd = os.path.join(target_gd, 'worlds', world_folder(key), 'ClaimData')
            for base, dirs, files in os.walk(cd):
                if os.path.relpath(base, cd).split(os.sep)[:1] == ['wilderness']:
                    continue
                for f in files:
                    os.remove(os.path.join(base, f))
        for c in claims:
            write_text(os.path.join(target_gd, 'worlds', world_folder(c['key']), 'ClaimData', c['rel']), c['out'])
        if added_uuids or target_gd != server_gd:
            write_world_uuids(os.path.join(target_gd, 'world_uuid.conf'), uuids)
        for f in players + markers:
            dst = os.path.join(target_gd, 'GlobalPlayerData', f)
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            shutil.copyfile(os.path.join(legacy_pd, f), dst)

    # -- report --------------------------------------------------------------------------------------------------
    rep('\nworld_uuid.conf: %d worlds%s' % (len(uuids), '' if added_uuids else ', nothing to add'))
    for k, v in sorted(added_uuids.items()):
        rep('  added %s=%s (the 3.5 world\'s UUID)' % (k, v))

    rep('\nClaims per 4.0 world (by claim-type):')
    total = 0
    for key in keys:
        cs = [c for c in claims if c['key'] == key]
        types = {}
        for c in cs:
            t = str(c['gd'].get('claim-type', '?')).lower()
            types[t] = types.get(t, 0) + 1
        total += len(cs)
        rep('  %-30s %-32s %3d  %s' % (key, 'worlds\\' + world_folder(key), len(cs),
                                       ', '.join('%s %d' % kv for kv in sorted(types.items())) or '-'))
    rep('  total %d claim files from 3.5; %d 4.0 claim files replaced' % (total, len(replaced)))
    for line in removed_only_40:
        rep('  4.0-only claim removed (in the backup): ' + line)
    if other_claims:
        rep('  4.0 worlds not receiving 3.5 claims: ' + '; '.join(other_claims))

    rep('\nY bounds widened (%d):' % len(widened))
    for w in widened:
        rep('  ' + w)

    names = player_names(server)
    owners = {}
    for c in claims:
        o = str(c['gd'].get('owner-uuid', '')).lower()
        if str(c['gd'].get('claim-type', '')).lower() == 'admin' or o == ADMIN_UUID:
            o = 'admin'
        owners.setdefault(o, []).append(c)
    rep('\nOwners (%d), claim files each; offline = the UUID this name gets on an offline-mode server:' % len(owners))
    for o, cs in sorted(owners.items(), key=lambda e: (-len(e[1]), e[0])):
        if o == 'admin':
            rep('  %-36s %-18s %3d' % ('(admin claims)', '', len(cs)))
            continue
        name = names.get(o)
        off = offline_uuid(name) if name else None
        rep('  %-36s %-18s %3d  %s' % (o, name or '(name unknown)', len(cs),
                                        ('offline %s%s' % (off, ', has joined 4.0' if off in names else '')) if off else ''))

    rep('\nPlayer data: %d files from 3.5 GlobalPlayerData (%d already identical in 4.0), copied as they are; markers: %s' % (
        len(players), same, ', '.join(markers) or '-'))
    rep('  4.0-only files kept (%d): %s' % (
        len(only_40), ', '.join('%s (%s)' % (f, names.get(f.lower(), '?')) for f in only_40) or '-'))
    rep('Other 3.5 data: ' + '; '.join(extra))

    rep('\nNotes (%d):' % len(notes))
    for n in notes:
        rep('  ' + n)
    rep('\nSkipped (%d):' % len(skipped))
    for what, why in skipped:
        rep('  %s: %s' % (what, why))

    if args.dry_run:
        rep('\nDry run: nothing written.')
    else:
        rep('\nWrote %d claim files, %d player data files%s into %s' % (
            len(claims), len(players), ' and world_uuid.conf' if (added_uuids or target_gd != server_gd) else '', target_gd))
        rep('Backups of the replaced 4.0 files: %s' % backup)
        write_text(os.path.join(backup, 'report.txt'), '\n'.join(rep.lines) + '\n')
    return 0


if __name__ == '__main__':
    try:
        sys.exit(main())
    except SystemExit:
        raise
    except Exception as e:
        import traceback
        traceback.print_exc()
        print('failed: %s' % e, file=sys.stderr)
        sys.exit(1)
