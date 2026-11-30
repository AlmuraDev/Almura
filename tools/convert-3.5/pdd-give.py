"""Prints a /give command that copies a player's SGCraft PDD (all its addresses and locked addresses) to another player.

Reads the source player's saved data (the server writes it on stop or autosave), so the source player needn't be online; the target
must be. The command is usually far over chat's 256 characters: paste it into the server console (no leading slash).

    python -I pdd-give.py "C:/NeoSpongeSrv/Dakara/players/data/<source uuid>.dat" <target name>
"""
import gzip
import io
import struct
import sys


def read(f, t):
    if t == 1: return struct.unpack('>b', f.read(1))[0]
    if t == 2: return struct.unpack('>h', f.read(2))[0]
    if t == 3: return struct.unpack('>i', f.read(4))[0]
    if t == 4: return struct.unpack('>q', f.read(8))[0]
    if t == 5: return struct.unpack('>f', f.read(4))[0]
    if t == 6: return struct.unpack('>d', f.read(8))[0]
    if t == 7: n = struct.unpack('>i', f.read(4))[0]; f.read(n); return None
    if t == 8: n = struct.unpack('>H', f.read(2))[0]; return f.read(n).decode('utf-8', 'replace')
    if t == 9:
        element = f.read(1)[0]
        n = struct.unpack('>i', f.read(4))[0]
        return [read(f, element) for _ in range(n)]
    if t == 10:
        compound = {}
        while True:
            tag = f.read(1)[0]
            if tag == 0:
                return compound
            n = struct.unpack('>H', f.read(2))[0]
            name = f.read(n).decode('utf-8', 'replace')
            compound[name] = read(f, tag)
    if t == 11: n = struct.unpack('>i', f.read(4))[0]; f.read(4 * n); return None
    if t == 12: n = struct.unpack('>i', f.read(4))[0]; f.read(8 * n); return None
    raise ValueError(t)


def quoted(text):
    return '"' + text.replace('\\', '\\\\').replace('"', '\\"') + '"'


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    data = io.BytesIO(gzip.open(sys.argv[1]).read())
    data.read(1)
    data.read(struct.unpack('>H', data.read(2))[0])
    player = read(data, 10)
    pdds = [item for item in player.get('Inventory', []) if item.get('id') == 'sgcraft:pdd']
    if not pdds:
        sys.exit('No PDD in that player\'s inventory')
    components = pdds[0].get('components', {})
    parts = []
    addresses = components.get('sgcraft:addresses', [])
    if addresses:
        parts.append('sgcraft:addresses=[%s]' % ','.join(
            '{address:%s,name:%s}' % (quoted(entry['address']), quoted(entry['name'])) for entry in addresses))
    locked = components.get('sgcraft:locked_addresses', [])
    if locked:
        parts.append('sgcraft:locked_addresses=[%s]' % ','.join(quoted(address) for address in locked))
    print('# %d addresses, %d locked, from inventory slot %s' % (len(addresses), len(locked), pdds[0].get('Slot')), file=sys.stderr)
    print('give %s sgcraft:pdd[%s]' % (sys.argv[2], ','.join(parts)))


if __name__ == '__main__':
    main()
