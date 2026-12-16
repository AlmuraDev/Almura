"""
Almura 3.5 -> 4.0 CustomNPCs migration: NPCs, waypoint blocks and the world-wide CustomNPCs data.

Runs after the 3.5 worlds were converted into the 4.0 level, with the server stopped. Re-running it is safe: NPCs whose
UUID is already in the 4.0 world and waypoints already in place are left alone.

  python -I migrate.py --legacy C:\\spongesrv\\Dakara --world C:\\NeoSpongeSrv\\Dakara --backup <folder>
                       [--worlds Orilla,Asgard] [--progress <file>] [--dry-run]

  --legacy    3.5 world folder: its region\\ is the main world, Orilla\\ and Asgard\\ hold the other worlds,
              customnpcs\\ the world-wide CustomNPCs data
  --world     4.0 level folder (dimensions\\minecraft\\overworld, dimensions\\terraincontrol\\<world>, customnpcs\\)
  --backup    folder that receives a copy of every 4.0 file before it is replaced
  --worlds    3.5 worlds whose NPCs and waypoints are added (default Orilla,Asgard; Dakara = the main world, which had none)
  --progress  file that gets "<label>\\t<done>\\t<total>" lines while it works
  --dry-run   report only, write nothing

Exit code 0 on success, 1 on failure (2 for bad arguments).
"""
import argparse
import datetime
import gzip
import io
import multiprocessing
import os
import re
import shutil
import struct
import subprocess
import sys
import time
import zlib

# ==== NBT and Anvil region files ====================================================================================
END, BYTE, SHORT, INT, LONG, FLOAT, DOUBLE, BYTE_ARRAY, STRING, LIST, COMPOUND, INT_ARRAY, LONG_ARRAY = range(13)


class Tag:
    """A typed NBT value: type id + python value (dict for compounds, (element type, list) for lists)."""
    __slots__ = ('t', 'v')

    def __init__(self, t, v):
        self.t = t
        self.v = v


def _read_string(f):
    n = struct.unpack('>H', f.read(2))[0]
    return f.read(n).decode('utf-8', errors='surrogateescape')


def _read_payload(f, t):
    if t == BYTE: return struct.unpack('>b', f.read(1))[0]
    if t == SHORT: return struct.unpack('>h', f.read(2))[0]
    if t == INT: return struct.unpack('>i', f.read(4))[0]
    if t == LONG: return struct.unpack('>q', f.read(8))[0]
    if t == FLOAT: return struct.unpack('>f', f.read(4))[0]
    if t == DOUBLE: return struct.unpack('>d', f.read(8))[0]
    if t == BYTE_ARRAY:
        n = struct.unpack('>i', f.read(4))[0]
        return bytearray(f.read(n))
    if t == STRING: return _read_string(f)
    if t == LIST:
        et = f.read(1)[0]
        n = struct.unpack('>i', f.read(4))[0]
        return (et, [Tag(et, _read_payload(f, et)) for _ in range(n)])
    if t == COMPOUND:
        d = {}
        while True:
            ct = f.read(1)[0]
            if ct == END:
                return d
            name = _read_string(f)
            d[name] = Tag(ct, _read_payload(f, ct))
    if t == INT_ARRAY:
        n = struct.unpack('>i', f.read(4))[0]
        return list(struct.unpack('>%di' % n, f.read(4 * n)))
    if t == LONG_ARRAY:
        n = struct.unpack('>i', f.read(4))[0]
        return list(struct.unpack('>%dq' % n, f.read(8 * n)))
    raise ValueError('bad NBT tag type %d' % t)


def read(data):
    f = io.BytesIO(data)
    t = f.read(1)[0]
    _read_string(f)
    return Tag(t, _read_payload(f, t))


def _write_string(out, s):
    b = s.encode('utf-8', errors='surrogateescape')
    out.write(struct.pack('>H', len(b)))
    out.write(b)


def _write_payload(out, tag):
    t, v = tag.t, tag.v
    if t == BYTE: out.write(struct.pack('>b', v))
    elif t == SHORT: out.write(struct.pack('>h', v))
    elif t == INT: out.write(struct.pack('>i', v))
    elif t == LONG: out.write(struct.pack('>q', v))
    elif t == FLOAT: out.write(struct.pack('>f', v))
    elif t == DOUBLE: out.write(struct.pack('>d', v))
    elif t == BYTE_ARRAY:
        out.write(struct.pack('>i', len(v)))
        out.write(bytes(v))
    elif t == STRING: _write_string(out, v)
    elif t == LIST:
        et, items = v
        out.write(bytes([et if items else (et or END)]))
        out.write(struct.pack('>i', len(items)))
        for it in items:
            _write_payload(out, it)
    elif t == COMPOUND:
        for name, ch in v.items():
            out.write(bytes([ch.t]))
            _write_string(out, name)
            _write_payload(out, ch)
        out.write(bytes([END]))
    elif t == INT_ARRAY:
        out.write(struct.pack('>i', len(v)))
        out.write(struct.pack('>%di' % len(v), *v))
    elif t == LONG_ARRAY:
        out.write(struct.pack('>i', len(v)))
        out.write(struct.pack('>%dq' % len(v), *v))
    else:
        raise ValueError('bad NBT tag type %d' % t)


def write(tag):
    out = io.BytesIO()
    out.write(bytes([tag.t]))
    _write_string(out, '')
    _write_payload(out, tag)
    return out.getvalue()


def comp(**kw):
    return Tag(COMPOUND, dict(kw))


def get(tag, key, default=None):
    if tag is None or tag.t != COMPOUND:
        return default
    ch = tag.v.get(key)
    return default if ch is None else ch


def val(tag, key, default=None):
    ch = get(tag, key)
    return default if ch is None else ch.v


class Region:
    """An Anvil region file: 1024 chunk slots of compressed NBT. Chunks are kept as uncompressed NBT bytes."""

    def __init__(self, path, strict=True):
        """strict: any unreadable chunk is an error (4.0 files, which get rewritten); otherwise unreadable chunks are
        skipped and counted in self.bad (3.5 files, only read)."""
        self.path = path
        self.chunks = {}
        self.timestamps = {}
        self.bad = 0
        try:
            data = open(path, 'rb').read()
        except FileNotFoundError:
            return
        if len(data) < 8192:
            return
        for i in range(1024):
            loc = struct.unpack('>I', data[i * 4:i * 4 + 4])[0]
            off, count = loc >> 8, loc & 0xFF
            if off == 0 or count == 0:
                continue
            o = off * 4096
            length = struct.unpack('>I', data[o:o + 4])[0]
            ctype = data[o + 4]
            payload = data[o + 5:o + 4 + length]
            try:
                if ctype & 0x80:
                    raise ValueError('external chunk (.mcc) not supported: %s #%d' % (path, i))
                if ctype == 2:
                    raw = zlib.decompress(payload)
                elif ctype == 1:
                    raw = gzip.decompress(payload)
                elif ctype == 3:
                    raw = payload
                else:
                    raise ValueError('unsupported chunk compression %d in %s #%d' % (ctype, path, i))
            except Exception:
                if strict:
                    raise
                self.bad += 1
                continue
            self.chunks[i] = raw
            self.timestamps[i] = struct.unpack('>I', data[4096 + i * 4:4096 + i * 4 + 4])[0]

    def get(self, cx, cz):
        raw = self.chunks.get((cx & 31) + (cz & 31) * 32)
        return None if raw is None else read(raw)

    def put(self, cx, cz, tag):
        i = (cx & 31) + (cz & 31) * 32
        self.chunks[i] = write(tag)
        self.timestamps[i] = int(time.time())

    def save(self):
        header = bytearray(8192)
        body = io.BytesIO()
        sector = 2
        for i in sorted(self.chunks):
            data = zlib.compress(self.chunks[i])
            blob = struct.pack('>I', len(data) + 1) + bytes([2]) + data
            blob += b'\0' * ((-len(blob)) % 4096)
            count = len(blob) // 4096
            if count > 255:
                raise ValueError('chunk too large for a region slot in ' + self.path)
            struct.pack_into('>I', header, i * 4, (sector << 8) | count)
            struct.pack_into('>I', header, 4096 + i * 4, self.timestamps.get(i, 0))
            body.write(blob)
            sector += count
        os.makedirs(os.path.dirname(self.path), exist_ok=True)
        tmp = self.path + '.tmp'
        with open(tmp, 'wb') as f:
            f.write(header)
            f.write(body.getvalue())
        os.replace(tmp, self.path)


# ==== settings ======================================================================================================
DATA_VERSION = 5023  # 26.3
# 3.5 world -> (its folder below --legacy, its 4.0 dimension folder below --world)
WORLD_DIRS = {
    'dakara': ('', os.path.join('dimensions', 'minecraft', 'overworld')),
    'orilla': ('Orilla', os.path.join('dimensions', 'terraincontrol', 'orilla')),
    'asgard': ('Asgard', os.path.join('dimensions', 'terraincontrol', 'asgard')),
    'dim-1': ('DIM-1', os.path.join('dimensions', 'minecraft', 'the_nether')),
    'dim-17': ('DIM-17', os.path.join('dimensions', 'mocreatures', 'wyvernlairworld')),
    'faerun': ('Faerun', os.path.join('dimensions', 'almura', 'faerun')),
}
# 3.5's other worlds are TerrainControl's: their folder, as terraincontrol:<world>
for _name in ('Atlantis', 'Cemaria', 'ForestRiver', 'Highgarden', 'Keystone', 'Marion', 'Tollana', 'Zeal'):
    WORLD_DIRS[_name.lower()] = (_name, os.path.join('dimensions', 'terraincontrol', _name.lower()))
# 1.12 NpcModelData.EntityClass -> 26.3 entity id (NpcModelData.EntityName)
MODEL_CLASSES = {
    'net.minecraft.entity.passive.EntityVillager': 'minecraft:villager',
    'noppes.npcs.entity.EntityNpcAlex': 'customnpcs:customnpcalex',
    'net.minecraft.entity.monster.EntityMagmaCube': 'minecraft:magma_cube',
    'net.minecraft.entity.monster.EntitySnowman': 'minecraft:snow_golem',
    'net.minecraft.entity.monster.EntityCaveSpider': 'minecraft:cave_spider',
    'net.minecraft.entity.passive.EntityParrot': 'minecraft:parrot',
}
# 1.12 vanilla skins 26.3 renamed; farmer villagers become a villager with the farmer profession
TEXTURES = {
    'minecraft:textures/entity/villager/farmer.png': 'minecraft:textures/entity/villager/villager.png',
    'minecraft:textures/entity/snowman.png': 'minecraft:textures/entity/snow_golem/snow_golem.png',
}
FARMER = 'minecraft:textures/entity/villager/farmer.png'
# 1.12 entity fields with no 26.3 meaning for an NPC (it rebuilds attributes and equipment from its own data)
DROP = ['Attributes', 'HandItems', 'ArmorItems', 'HandDropChances', 'ArmorDropChances', 'ForgeCaps', 'ForgeData',
        'Dimension', 'Leashed', 'UpdateBlocked', 'EnableInvisibleNpcs']

args = None
summary = []
backed_up = set()


def log(msg):
    print(msg, flush=True)


def progress(label, done, total):
    if args.progress:
        with open(args.progress, 'a', encoding='utf-8') as f:
            f.write('%s\t%d\t%d\n' % (label, done, total))


def backup(path):
    """Copies a 4.0 file or folder into --backup once, keeping its path below --world."""
    if args.dry_run or path in backed_up or not os.path.exists(path):
        backed_up.add(path)
        return
    dest = os.path.join(args.backup, os.path.relpath(path, args.world))
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    if os.path.isdir(path):
        shutil.copytree(path, dest, dirs_exist_ok=True)
    else:
        shutil.copy2(path, dest)
    backed_up.add(path)


def s32(x):
    x &= 0xFFFFFFFF
    return x - (1 << 32) if x >= (1 << 31) else x


# ==== reading 3.5: NPCs and waypoints, all regions in parallel ======================================================
def scan_region(path):
    """NPC entity compounds and waypoint tile entities of one 1.12 region file, as (cx, cz, NBT bytes) lists."""
    npcs, waypoints = [], []
    try:
        reg = Region(path, strict=False)
    except Exception as e:
        return path, npcs, waypoints, 0, str(e)
    for raw in reg.chunks.values():
        has_npc = b'customnpcs:customnpc' in raw
        has_wp = b'tilewaypoint' in raw
        if not has_npc and not has_wp:
            continue
        level = get(read(raw), 'Level')
        cx, cz = val(level, 'xPos'), val(level, 'zPos')
        if level is None:
            continue
        if has_npc:
            for e in (val(level, 'Entities') or (COMPOUND, []))[1]:
                if val(e, 'id') == 'customnpcs:customnpc':
                    npcs.append((cx, cz, write(e)))
        if has_wp:
            for te in (val(level, 'TileEntities') or (COMPOUND, []))[1]:
                if val(te, 'id') == 'minecraft:tilewaypoint':
                    waypoints.append((cx, cz, write(te)))
    return path, npcs, waypoints, reg.bad, None


def scan_world(name, region_dir):
    files = [os.path.join(region_dir, f) for f in os.listdir(region_dir) if f.endswith('.mca')] if os.path.isdir(region_dir) else []
    if not files:
        raise SystemExit('3.5 world %s has no region files in %s' % (name, region_dir))
    npcs, waypoints = [], []
    unreadable = [0]
    done = 0
    with multiprocessing.Pool(max(1, (os.cpu_count() or 2) - 1)) as pool:
        for path, n, w, bad, err in pool.imap_unordered(scan_region, files, chunksize=8):
            if err:
                raise SystemExit('cannot read %s: %s' % (path, err))
            if bad:
                unreadable[0] += bad
            npcs.extend(n)
            waypoints.extend(w)
            done += 1
            if done % 64 == 0 or done == len(files):
                progress('CustomNPCs: scanning ' + name, done, len(files))
    if unreadable[0]:
        log('  %s: %d damaged chunks in 3.5 skipped (unreadable there too)' % (name, unreadable[0]))
    return npcs, waypoints


# ==== NPCs ==========================================================================================================
def convert_npc(e):
    d = e.v
    most = d.pop('UUIDMost').v
    least = d.pop('UUIDLeast').v
    d['UUID'] = Tag(INT_ARRAY, [s32(most >> 32), s32(most), s32(least >> 32), s32(least)])
    fall = d.pop('FallDistance', None)
    if fall is not None:
        d['fall_distance'] = Tag(DOUBLE, float(fall.v))
    for k in DROP:
        d.pop(k, None)
    name = val(e, 'Name', '?')
    texture = val(e, 'Texture', '')
    md = get(e, 'NpcModelData')
    if md is not None:
        cls = md.v.pop('EntityClass', None)
        if cls is not None and cls.v:
            target = MODEL_CLASSES.get(cls.v)
            if target is None:
                log('  ! %s: unknown model class %s, shown as an NPC' % (name, cls.v))
            else:
                md.v['EntityName'] = Tag(STRING, target)
                if texture == FARMER:
                    extra = md.v.setdefault('ExtraData', Tag(COMPOUND, {}))
                    extra.v['VillagerData'] = comp(profession=Tag(STRING, 'minecraft:farmer'),
                                                   type=Tag(STRING, 'minecraft:plains'), level=Tag(INT, 1))
    if texture:
        fixed = TEXTURES.get(texture, texture)
        ns, _, path = fixed.partition(':')
        fixed = ns.lower() + ':' + path.lower()
        if fixed != texture:
            d['Texture'] = Tag(STRING, fixed)
    return e


def uuid_of(e):
    u = val(e, 'UUID')
    return tuple(u) if u else None


def add_npcs(label, dim_dir, npcs):
    """Adds converted NPCs: into the chunk's stored entity list while the chunk has one (not loaded since conversion,
    the game adds those on load), else into the entities\\ file. NPCs whose UUID is already there are skipped."""
    by_region = {}
    seen = set()
    for cx, cz, raw in npcs:
        e = read(raw)
        uid = (val(e, 'UUIDMost'), val(e, 'UUIDLeast'))
        if uid in seen:
            log('  %s: duplicate UUID in 3.5, skipped (kept the first)' % val(e, 'Name', '?'))
            continue
        seen.add(uid)
        by_region.setdefault((cx >> 5, cz >> 5), []).append((cx, cz, e))
    added = present = 0
    done = 0
    for (rx, rz), items in sorted(by_region.items()):
        region = Region(os.path.join(dim_dir, 'region', 'r.%d.%d.mca' % (rx, rz)))
        entities = Region(os.path.join(dim_dir, 'entities', 'r.%d.%d.mca' % (rx, rz)))
        region_changed = entities_changed = False
        for cx, cz, e in items:
            npc = convert_npc(e)
            name = val(npc, 'Name', '?')
            chunk = region.get(cx, cz)
            ent_chunk = entities.get(cx, cz)
            stored = get(chunk, 'entities') if chunk is not None else None
            existing = (stored.v[1] if stored is not None else []) + ((val(ent_chunk, 'Entities') or (COMPOUND, []))[1] if ent_chunk is not None else [])
            if any(uuid_of(x) == uuid_of(npc) for x in existing):
                present += 1
                continue
            if stored is not None:
                stored.v = (COMPOUND, stored.v[1] + [npc])
                region.put(cx, cz, chunk)
                region_changed = True
            else:
                if ent_chunk is None:
                    ent_chunk = comp(DataVersion=Tag(INT, DATA_VERSION), Position=Tag(INT_ARRAY, [cx, cz]),
                                     Entities=Tag(LIST, (COMPOUND, [])))
                ents = get(ent_chunk, 'Entities')
                if ents is None:
                    ents = ent_chunk.v['Entities'] = Tag(LIST, (COMPOUND, []))
                ents.v = (COMPOUND, ents.v[1] + [npc])
                entities.put(cx, cz, ent_chunk)
                entities_changed = True
            added += 1
            pos = [round(p.v, 1) for p in val(npc, 'Pos')[1]]
            log('  + %s "%s" at %s' % (name, val(npc, 'Title', ''), pos))
            done += 1
        if not args.dry_run:
            if region_changed:
                backup(region.path)
                region.save()
            if entities_changed:
                backup(entities.path)
                entities.save()
        progress('CustomNPCs: NPCs in ' + label, done, len(npcs))
    return added, present


# ==== waypoints =====================================================================================================
def unpack(data, bits):
    per = 64 // bits
    mask = (1 << bits) - 1
    out = []
    for word in data:
        w = word & 0xFFFFFFFFFFFFFFFF
        for j in range(per):
            if len(out) == 4096:
                break
            out.append((w >> (j * bits)) & mask)
    return out


def pack(values, bits):
    per = 64 // bits
    words = []
    for start in range(0, 4096, per):
        w = 0
        for j, v in enumerate(values[start:start + per]):
            w |= v << (j * bits)
        words.append(w - (1 << 64) if w >= (1 << 63) else w)
    return words


def bits_for(n):
    return max(4, (n - 1).bit_length())


def state_name(p):
    """A 26.3 palette entry's block id: a plain id string, {"": id} or {id, properties}."""
    if p.t == STRING:
        return p.v
    return val(p, '') or val(p, 'id') or val(p, 'Name')


def place_waypoint(chunk, x, y, z, te):
    """Sets the block to customnpcs:npcwaypoint (only where it is air) and adds its block entity. Returns a status."""
    sections = (val(chunk, 'sections') or (COMPOUND, []))[1]
    sec = next((s for s in sections if val(s, 'Y') == y >> 4), None)
    bs = get(sec, 'block_states')
    if bs is None:
        return 'no section'
    palette = val(bs, 'palette')[1]
    indices = [0] * 4096 if len(palette) == 1 else unpack(val(bs, 'data'), bits_for(len(palette)))
    i = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15)
    current = state_name(palette[indices[i]])
    if current == 'customnpcs:npcwaypoint':
        return 'already there'
    if current not in ('minecraft:air', 'minecraft:cave_air', 'minecraft:void_air'):
        return 'occupied by ' + str(current)
    idx = next((k for k, p in enumerate(palette) if state_name(p) == 'customnpcs:npcwaypoint'), None)
    if idx is None:
        # 26.3 palettes: a state with no properties is its id; in a list of compounds it is wrapped as {"": id}
        palette.append(comp(**{'': Tag(STRING, 'customnpcs:npcwaypoint')}) if palette[0].t == COMPOUND else Tag(STRING, 'customnpcs:npcwaypoint'))
        get(bs, 'palette').v = (palette[0].t, palette)
        idx = len(palette) - 1
    indices[i] = idx
    bs.v['data'] = Tag(LONG_ARRAY, pack(indices, bits_for(len(palette))))
    bes = get(chunk, 'block_entities')
    if bes is None:
        bes = chunk.v['block_entities'] = Tag(LIST, (COMPOUND, []))
    be = comp(id=Tag(STRING, 'customnpcs:tilewaypoint'), x=Tag(INT, x), y=Tag(INT, y), z=Tag(INT, z),
              keepPacked=Tag(BYTE, 0), LocationName=Tag(STRING, val(te, 'LocationName', '')),
              LocationRange=Tag(INT, val(te, 'LocationRange', 10)))
    bes.v = (COMPOUND, [b for b in bes.v[1] if not (val(b, 'x') == x and val(b, 'y') == y and val(b, 'z') == z)] + [be])
    return 'placed'


def add_waypoints(label, dim_dir, waypoints):
    by_region = {}
    for cx, cz, raw in waypoints:
        by_region.setdefault((cx >> 5, cz >> 5), []).append(read(raw))
    placed = present = skipped = 0
    for (rx, rz), tes in sorted(by_region.items()):
        region = Region(os.path.join(dim_dir, 'region', 'r.%d.%d.mca' % (rx, rz)))
        changed = False
        for te in tes:
            x, y, z = val(te, 'x'), val(te, 'y'), val(te, 'z')
            chunk = region.get(x >> 4, z >> 4)
            status = 'no 4.0 chunk' if chunk is None else place_waypoint(chunk, x, y, z, te)
            if status == 'placed':
                region.put(x >> 4, z >> 4, chunk)
                changed = True
                placed += 1
            elif status == 'already there':
                present += 1
            else:
                skipped += 1
                log('  ! waypoint "%s" at %d %d %d not placed: %s' % (val(te, 'LocationName', ''), x, y, z, status))
        if changed and not args.dry_run:
            backup(region.path)
            region.save()
    return placed, present, skipped


# ==== world-wide CustomNPCs data (JSON NBT files) ===================================================================
NUM = re.compile(r'-?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?[bBsSlLfFdD]?')


def parse_json_nbt(text):
    pos = 0

    def ws():
        nonlocal pos
        while pos < len(text) and text[pos] in ' \t\r\n':
            pos += 1

    def string():
        nonlocal pos
        pos += 1
        out = []
        while text[pos] != '"':
            if text[pos] == '\\':
                pos += 1
            out.append(text[pos])
            pos += 1
        pos += 1
        return ''.join(out)

    def value():
        nonlocal pos
        ws()
        c = text[pos]
        if c == '{':
            pos += 1
            d = {}
            ws()
            if text[pos] == '}':
                pos += 1
                return Tag(COMPOUND, d)
            while True:
                ws()
                key = string()
                ws()
                pos += 1  # ':'
                d[key] = value()
                ws()
                if text[pos] == ',':
                    pos += 1
                    continue
                pos += 1  # '}'
                return Tag(COMPOUND, d)
        if c == '[':
            pos += 1
            kind = None
            if text[pos:pos + 2] in ('B;', 'I;', 'L;'):
                kind = text[pos]
                pos += 2
            items = []
            ws()
            if text[pos] == ']':
                pos += 1
            else:
                while True:
                    items.append(value())
                    ws()
                    if text[pos] == ',':
                        pos += 1
                        continue
                    pos += 1  # ']'
                    break
            if kind == 'I' or (items and all(t.t == INT for t in items)):
                return Tag(INT_ARRAY, [t.v for t in items])
            if kind == 'B' or (items and all(t.t == BYTE for t in items)):
                return Tag(BYTE_ARRAY, bytearray(t.v & 0xFF for t in items))
            if kind == 'L' or (items and all(t.t == LONG for t in items)):
                return Tag(LONG_ARRAY, [t.v for t in items])
            return Tag(LIST, (items[0].t if items else END, items))
        if c == '"':
            return Tag(STRING, string())
        m = NUM.match(text, pos)
        if not m:
            raise ValueError('bad JSON NBT near: ' + text[max(0, pos - 20):pos + 20])
        pos = m.end()
        s = m.group(0)
        suf = s[-1].lower()
        if suf == 'b': return Tag(BYTE, int(s[:-1]))
        if suf == 's': return Tag(SHORT, int(s[:-1]))
        if suf == 'l': return Tag(LONG, int(s[:-1]))
        if suf == 'f': return Tag(FLOAT, float(s[:-1]))
        if suf == 'd': return Tag(DOUBLE, float(s[:-1]))
        return Tag(DOUBLE, float(s)) if ('.' in s or 'e' in s.lower()) else Tag(INT, int(s))

    return value()


def write_json_nbt(tag):
    lines = []

    def q(s):
        return '"' + s.replace('\\', '\\\\').replace('"', '\\"') + '"'

    def num(t):
        if t.t == BYTE: return '%db' % t.v
        if t.t == SHORT: return '%ds' % t.v
        if t.t == INT: return '%d' % t.v
        if t.t == LONG: return '%dL' % t.v
        if t.t == FLOAT: return repr(float(t.v)) + 'f'
        return repr(float(t.v)) + 'd'

    def emit(name, t, ind):
        pre = '    ' * ind + (q(name) + ': ' if name is not None else '')
        if t.t == COMPOUND:
            lines.append(pre + '{')
            keys = sorted(t.v)
            for k in keys:
                emit(k, t.v[k], ind + 1)
            if keys:
                lines[-1] = lines[-1].rstrip(',')
            lines.append('    ' * ind + '},')
        elif t.t == LIST:
            lines.append(pre + '[')
            for c in t.v[1]:
                emit(None, c, ind + 1)
            if t.v[1]:
                lines[-1] = lines[-1].rstrip(',')
            lines.append('    ' * ind + '],')
        elif t.t == STRING:
            lines.append(pre + q(t.v) + ',')
        elif t.t in (INT_ARRAY, LONG_ARRAY, BYTE_ARRAY):
            k = {INT_ARRAY: 'I', LONG_ARRAY: 'L', BYTE_ARRAY: 'B'}[t.t]
            lines.append(pre + '[' + k + ';' + ','.join(str(x) for x in t.v) + '],')
        else:
            lines.append(pre + num(t) + ',')

    emit(None, tag, 0)
    lines[-1] = lines[-1].rstrip(',')
    return '\n'.join(lines) + '\n'


def convert_backpack(item):
    """Iron Backpacks 1.12 backpack (packInfo/packInv) -> 26.3 backpack_basic with its contents, no owner."""
    tag = get(item, 'tag')
    info = get(tag, 'packInfo')
    if val(info, 'type', 'ironbackpacks:basic').split(':')[-1] != 'basic':
        return None
    contents = []
    for slot, legacy in enumerate((val(tag, 'packInv') or (COMPOUND, []))[1]):
        iid = val(legacy, 'id', 'minecraft:air')
        count = val(legacy, 'Count', 0)
        if iid != 'minecraft:air' and count > 0:
            contents.append(comp(slot=Tag(INT, slot), item=comp(id=Tag(STRING, iid), count=Tag(INT, count))))
    out = comp(id=Tag(STRING, 'ironbackpacks:backpack_basic'), count=Tag(INT, 1))
    if contents:
        out.v['components'] = comp(**{'ironbackpacks:contents': Tag(LIST, (COMPOUND, contents))})
    return out


def fix_backpacks(tag):
    """Replaces every 1.12 Iron Backpacks backpack in a JSON NBT tree (keeps Slot). Returns how many."""
    n = 0
    children = list(tag.v.items()) if tag.t == COMPOUND else list(enumerate(tag.v[1])) if tag.t == LIST else []
    for k, c in children:
        if c.t == COMPOUND and val(c, 'id') == 'ironbackpacks:backpack':
            new = convert_backpack(c)
            if new is not None:
                if 'Slot' in c.v:
                    new.v['Slot'] = c.v['Slot']
                if tag.t == COMPOUND:
                    tag.v[k] = new
                else:
                    tag.v[1][k] = new
                n += 1
                continue
        n += fix_backpacks(c)
    return n


def copy_data():
    """3.5's world-wide CustomNPCs data into the 4.0 level: dialogs and quests replace the defaults the server wrote
    on first start, player data and world script data are copied. Returns (dialogs, quests, players, backpacks)."""
    src = os.path.join(args.legacy, 'customnpcs')
    dst = os.path.join(args.world, 'customnpcs')
    if not os.path.isdir(src):
        raise SystemExit('no 3.5 CustomNPCs data in ' + src)
    if os.path.isdir(dst):
        backup(dst)
    counts = []
    for sub in ('dialogs', 'quests'):
        files = [os.path.join(r, f) for r, _, fs in os.walk(os.path.join(src, sub)) for f in fs if f.endswith('.json')]
        counts.append(len(files))
        if not args.dry_run:
            shutil.rmtree(os.path.join(dst, sub), ignore_errors=True)
            shutil.copytree(os.path.join(src, sub), os.path.join(dst, sub))
    backpacks = 0
    for r, _, fs in os.walk(os.path.join(dst if not args.dry_run else src, 'quests')):
        for f in fs:
            p = os.path.join(r, f)
            text = open(p, encoding='utf-8').read()
            if 'ironbackpacks:backpack' not in text:
                continue
            tree = parse_json_nbt(text)
            n = fix_backpacks(tree)
            backpacks += n
            if n and not args.dry_run:
                with open(p, 'w', encoding='utf-8', newline='\n') as out:
                    out.write(write_json_nbt(tree))
    players = [f for f in os.listdir(os.path.join(src, 'playerdata'))] if os.path.isdir(os.path.join(src, 'playerdata')) else []
    if not args.dry_run:
        os.makedirs(os.path.join(dst, 'playerdata'), exist_ok=True)
        for f in players:
            s = os.path.join(src, 'playerdata', f)
            if os.path.isfile(s):
                shutil.copy2(s, os.path.join(dst, 'playerdata', f))
        wd = os.path.join(src, 'scripts', 'world_data.json')
        if os.path.exists(wd):
            os.makedirs(os.path.join(dst, 'scripts'), exist_ok=True)
            shutil.copy2(wd, os.path.join(dst, 'scripts', 'world_data.json'))
    return counts[0], counts[1], len(players), backpacks


# ==== main ==========================================================================================================
def server_running(folder):
    """True when a java process runs from the server folder holding the 4.0 level."""
    root = os.path.dirname(os.path.abspath(folder)).lower()
    try:
        out = subprocess.run(['powershell', '-NoProfile', '-Command',
                              "Get-CimInstance Win32_Process -Filter \"Name='java.exe' or Name='javaw.exe'\" | ForEach-Object { $_.CommandLine }"],
                             capture_output=True, text=True, timeout=60).stdout.lower()
    except Exception:
        return False
    # a server process from that folder (not, say, a converter JVM whose arguments name the folder)
    return any(root in line and ('server.jar' in line or 'nogui' in line) for line in out.splitlines())


def main():
    global args
    p = argparse.ArgumentParser(description='Almura 3.5 -> 4.0 CustomNPCs migration')
    p.add_argument('--legacy', required=True, help='3.5 world folder (e.g. C:\\spongesrv\\Dakara)')
    p.add_argument('--world', required=True, help='4.0 level folder (e.g. C:\\NeoSpongeSrv\\Dakara)')
    p.add_argument('--backup', required=True, help='folder for copies of the 4.0 files that get replaced')
    p.add_argument('--worlds', default='Orilla,Asgard', help='3.5 worlds to take NPCs and waypoints from')
    p.add_argument('--progress', help='file to append "<label>\\t<done>\\t<total>" lines to')
    p.add_argument('--dry-run', action='store_true', help='report only, write nothing')
    args = p.parse_args()
    args.world = os.path.abspath(args.world)
    args.legacy = os.path.abspath(args.legacy)
    worlds = [w.strip() for w in args.worlds.split(',') if w.strip()]
    for w in worlds:
        if w.lower() not in WORLD_DIRS:
            p.error('unknown world %s (known: %s)' % (w, ', '.join(sorted(WORLD_DIRS))))
    if not os.path.isdir(args.world) or not os.path.isdir(args.legacy):
        raise SystemExit('missing folder: ' + (args.world if not os.path.isdir(args.world) else args.legacy))
    if not args.dry_run and server_running(args.world):
        raise SystemExit('the server using %s is running: stop it first' % args.world)
    log('CustomNPCs migration%s: %s -> %s' % (' (dry run)' if args.dry_run else '', args.legacy, args.world))

    for w in worlds:
        legacy_sub, dim = WORLD_DIRS[w.lower()]
        region_dir = os.path.join(args.legacy, legacy_sub, 'region')
        dim_dir = os.path.join(args.world, dim)
        npcs, waypoints = scan_world(w, region_dir)
        if (npcs or waypoints) and not os.path.isdir(os.path.join(dim_dir, 'region')):
            raise SystemExit('%s has NPCs/waypoints but no converted 4.0 world in %s' % (w, dim_dir))
        added, present = add_npcs(w, dim_dir, npcs) if npcs else (0, 0)
        placed, wp_present, wp_skipped = add_waypoints(w, dim_dir, waypoints) if waypoints else (0, 0, 0)
        line = '%s: NPCs %d added, %d already there (of %d); waypoints %d placed, %d already there, %d not placed (of %d)' % (
            w, added, present, len(npcs), placed, wp_present, wp_skipped, len(waypoints))
        summary.append(line)
        log(line)

    progress('CustomNPCs: data', 0, 1)
    dialogs, quests, players, backpacks = copy_data()
    progress('CustomNPCs: data', 1, 1)
    summary.append('data: %d dialogs, %d quests, %d player files, %d backpack rewards converted' % (dialogs, quests, players, backpacks))

    log('---- CustomNPCs migration summary%s' % (' (dry run, nothing written)' if args.dry_run else ''))
    for line in summary:
        log(line)
    if not args.dry_run and backed_up:
        log('backups in ' + args.backup)
    return 0


if __name__ == '__main__':
    multiprocessing.freeze_support()
    try:
        sys.exit(main())
    except SystemExit as e:
        if isinstance(e.code, str):
            print('CustomNPCs migration failed: ' + e.code, file=sys.stderr)
            sys.exit(1)
        raise
    except Exception as e:
        import traceback
        traceback.print_exc()
        print('CustomNPCs migration failed: %s' % e, file=sys.stderr)
        sys.exit(1)
