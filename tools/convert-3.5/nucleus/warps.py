"""
3.5's Nucleus warps (and first-join spawn) into 4.0's Nucleus.

3.5 kept each warp's world as its Sponge world UUID; 4.0's Nucleus keeps the world's key (terraincontrol:orilla). The UUIDs are read from
each 3.5 world's level_sponge.dat and mapped to 4.0 worlds as the world converter maps them (LegacyWorldConversionTest.worldKey).
A 3.5 warp replaces a 4.0 warp of the same name; 4.0's other warps are kept. Run with the server stopped.

  python -I warps.py --legacy <3.5 Dakara folder> --legacy-nucleus <3.5 nucleus folder> --server <4.0 server root> --backup <folder>
                     [--dry-run]
"""
import argparse
import gzip
import io
import json
import os
import shutil
import struct
import sys
import uuid


def read_nbt(path):
    raw = open(path, 'rb').read()
    try:
        raw = gzip.decompress(raw)
    except OSError:
        pass
    f = io.BytesIO(raw)

    def payload(t):
        if t == 1: return struct.unpack('>b', f.read(1))[0]
        if t == 2: return struct.unpack('>h', f.read(2))[0]
        if t == 3: return struct.unpack('>i', f.read(4))[0]
        if t == 4: return struct.unpack('>q', f.read(8))[0]
        if t == 5: return struct.unpack('>f', f.read(4))[0]
        if t == 6: return struct.unpack('>d', f.read(8))[0]
        if t == 7: n = struct.unpack('>i', f.read(4))[0]; f.read(n); return None
        if t == 8: n = struct.unpack('>H', f.read(2))[0]; return f.read(n).decode('utf-8', 'replace')
        if t == 9:
            et = f.read(1)[0]; n = struct.unpack('>i', f.read(4))[0]
            return [payload(et) for _ in range(n)]
        if t == 10:
            d = {}
            while True:
                tt = f.read(1)[0]
                if tt == 0:
                    return d
                n = struct.unpack('>H', f.read(2))[0]
                name = f.read(n).decode('utf-8', 'replace')
                d[name] = payload(tt)
        if t == 11: n = struct.unpack('>i', f.read(4))[0]; f.read(4 * n); return None
        if t == 12: n = struct.unpack('>i', f.read(4))[0]; f.read(8 * n); return None
        raise ValueError('NBT tag %d' % t)

    t = f.read(1)[0]
    n = struct.unpack('>H', f.read(2))[0]
    f.read(n)
    return payload(t)


def world_key(folder):
    # As LegacyWorldConversionTest.worldKey
    return {'DIM-1': 'minecraft:the_nether', 'DIM1': 'minecraft:the_end', 'DIM-17': 'mocreatures:wyvernlairworld',
            'Faerun': 'almura:faerun'}.get(folder, 'terraincontrol:' + folder.lower())


def legacy_worlds(legacy):
    """3.5's world UUIDs as 4.0 world keys."""
    worlds = {}
    candidates = [(legacy, 'minecraft:overworld')]
    for name in os.listdir(legacy):
        if os.path.isfile(os.path.join(legacy, name, 'level_sponge.dat')):
            candidates.append((os.path.join(legacy, name), world_key(name)))
    for folder, key in candidates:
        data = read_nbt(os.path.join(folder, 'level_sponge.dat'))
        data = data.get('SpongeData', data)
        most, least = data.get('UUIDMost'), data.get('UUIDLeast')
        if most is None or least is None:
            continue
        worlds[str(uuid.UUID(int=((most & (2 ** 64 - 1)) << 64) | (least & (2 ** 64 - 1))))] = key
    return worlds


def converted(location, worlds, what, report):
    key = worlds.get(str(location.get('world', '')).lower())
    if key is None:
        report.append('  %s: its 3.5 world %s has no 4.0 world; left out' % (what, location.get('world')))
        return None
    out = {'world': key}
    for name in ('x', 'y', 'z', 'rotx', 'roty', 'rotz'):
        if name in location:
            out[name] = float(location[name])
    return out


def main():
    p = argparse.ArgumentParser()
    p.add_argument('--legacy', required=True)
    p.add_argument('--legacy-nucleus', required=True)
    p.add_argument('--server', required=True)
    p.add_argument('--backup', required=True)
    p.add_argument('--dry-run', action='store_true')
    args = p.parse_args()

    worlds = legacy_worlds(args.legacy)
    old = json.load(open(os.path.join(args.legacy_nucleus, 'general.json'), encoding='utf-8'))
    target = os.path.join(args.server, 'nucleus', 'general.json')
    current = json.load(open(target, encoding='utf-8')) if os.path.isfile(target) else {'data_version': 1}
    warps = dict(current.get('warps') or {})
    report = []
    added = replaced = 0
    for key, warp in sorted((old.get('warps') or {}).items()):
        location = converted(warp, worlds, 'warp ' + key, report)
        if location is None:
            continue
        new = dict(location)
        new['name'] = warp.get('name', key)
        if warp.get('cost', -1) not in (-1, None):
            new['cost'] = warp['cost']
        if warp.get('category'):
            new['category'] = warp['category']
        if warp.get('description'):
            new['description'] = warp['description']
        if key.lower() in warps:
            replaced += 1
        else:
            added += 1
        warps[key.lower()] = new
        report.append('  %s -> %s %.0f %.0f %.0f' % (key, new['world'], new.get('x', 0), new.get('y', 0), new.get('z', 0)))
    current['warps'] = warps
    current.setdefault('warpCategories', {})
    spawn = old.get('firstSpawn') or old.get('firstspawn')
    if spawn:
        location = converted(spawn, worlds, 'first-join spawn', report)
        if location is not None:
            current['firstSpawn'] = location
            report.append('  first-join spawn -> %s %.0f %.0f %.0f' % (location['world'], location['x'], location['y'], location['z']))

    print('Warps: %d added, %d replaced, %d in all' % (added, replaced, len(warps)))
    print('\n'.join(report))
    if args.dry_run:
        return
    os.makedirs(args.backup, exist_ok=True)
    if os.path.isfile(target):
        shutil.copy2(target, os.path.join(args.backup, 'general.json'))
    tmp = target + '.tmp'
    with open(tmp, 'w', encoding='utf-8') as f:
        json.dump(current, f, indent=4)
    os.replace(tmp, target)
    print('Written: %s (4.0\'s was copied to %s)' % (target, args.backup))


if __name__ == '__main__':
    sys.exit(main())
