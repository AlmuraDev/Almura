"""Merge Almura 3.5's LuckPerms yaml storage into 4.0's. 3.5 wins.

Every group and user file of 3.5 is merged into 4.0's file of the same name:
  - a node (permission, parent or meta key) is the same node when its name and context match;
    3.5's entry replaces 4.0's, keeping 4.0's position, and 3.5's other entries are added at the end
  - meta is matched on its key, so 3.5's griefdefender.accrued-blocks replaces 4.0's value
  - primary-group comes from 3.5; a user's name comes from 3.5 when 4.0 has none
  - groups, users and nodes that only 4.0 has are kept
Each 3.5 user with a name is also merged into their offline-mode UUID's file (the server runs with
online-mode=false), created when missing. Tracks are left alone.

Re-runnable: a second run changes nothing.

  python merge.py --source C:\\NeoSpongeSrv\\Migration\\luckperms\\yaml-storage
                  --target C:\\NeoSpongeSrv\\config\\luckperms\\yaml-storage
                  [--usercache C:\\NeoSpongeSrv\\Migration\\usercache.json]
                  (--backup <dir> | --out <trial dir>)
The server must be stopped for a real run: LuckPerms rewrites these files.
"""
import argparse
import hashlib
import json
import os
import shutil
import sys
import time
import uuid

SECTIONS = ('permissions', 'parents', 'meta', 'prefixes', 'suffixes')


def parse(text):
    """Returns (scalars: list of (key, raw line)), sections: dict name -> list of item blocks), order."""
    lines = text.replace('\r\n', '\n').split('\n')
    scalars = {}
    sections = {}
    order = []
    current = None
    for line in lines:
        if not line.strip() or line.lstrip().startswith('#'):
            continue
        if not line.startswith((' ', '-')):
            key, _, rest = line.partition(':')
            order.append(key)
            if rest.strip():
                scalars[key] = rest.strip()
                current = None
            else:
                current = sections.setdefault(key, [])
            continue
        if current is None:
            raise ValueError('unexpected line: ' + line)
        if line.startswith('- '):
            current.append([line])
        else:
            current[-1].append(line)
    return scalars, sections, order


def unquote(s):
    s = s.strip()
    if len(s) >= 2 and s[0] == s[-1] and s[0] in '\'"':
        return s[1:-1]
    return s


def identity(section, block):
    head = block[0][2:]
    if head.endswith(':') and len(block) > 1:
        head = head[:-1]
    name = unquote(head)
    context = []
    extra = []
    in_ctx = False
    for line in block[1:]:
        if line.startswith('    context:'):
            in_ctx = True
            continue
        if line.startswith('      ') and in_ctx:
            context.append(line.strip())
            continue
        in_ctx = False
        extra.append(line.strip())
    # meta: the key decides, not its value; everything else: name + context
    return (name, tuple(sorted(context)))


def merge(old, new):
    """old, new: parsed files. Returns merged text and counts."""
    o_sc, o_se, o_order = old
    n_sc, n_se, n_order = new
    scalars = dict(o_sc)
    changed = 0
    for key, value in n_sc.items():
        if key == 'uuid':
            continue
        if key == 'name' and unquote(value) in ('null', '') :
            continue
        if key == 'name' and unquote(o_sc.get('name', 'null')) not in ('null', ''):
            continue
        if scalars.get(key) != value:
            scalars[key] = value
            changed += 1
    sections = {k: [list(b) for b in v] for k, v in o_se.items()}
    added = replaced = 0
    for sec, blocks in n_se.items():
        target = sections.setdefault(sec, [])
        index = {identity(sec, b): i for i, b in enumerate(target)}
        for b in blocks:
            ident = identity(sec, b)
            if ident in index:
                if target[index[ident]] != b:
                    target[index[ident]] = list(b)
                    replaced += 1
            else:
                index[ident] = len(target)
                target.append(list(b))
                added += 1
    order = list(o_order)
    for k in n_order:
        if k not in order:
            order.append(k)
    out = []
    for k in order:
        if k in sections:
            if sections[k]:
                out.append(k + ':')
                for b in sections[k]:
                    out.extend(b)
        elif k in scalars:
            out.append(k + ': ' + scalars[k])
    return '\n'.join(out) + '\n', changed, added, replaced


def offline_uuid(name):
    d = bytearray(hashlib.md5(('OfflinePlayer:' + name).encode('utf-8')).digest())
    d[6] = (d[6] & 0x0f) | 0x30
    d[8] = (d[8] & 0x3f) | 0x80
    return str(uuid.UUID(bytes=bytes(d)))


def read(path):
    with open(path, encoding='utf-8') as f:
        return f.read()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--source', required=True)
    ap.add_argument('--target', required=True)
    ap.add_argument('--usercache')
    g = ap.add_mutually_exclusive_group(required=True)
    g.add_argument('--backup')
    g.add_argument('--out')
    a = ap.parse_args()

    stamp = time.strftime('%Y%m%d-%H%M%S')
    if a.out:
        dest = a.out
        if os.path.exists(dest):
            shutil.rmtree(dest)
        shutil.copytree(a.target, dest)
        report_dir = dest
    else:
        dest = a.target
        report_dir = os.path.join(a.backup, 'luckperms-' + stamp)
        shutil.copytree(a.target, os.path.join(report_dir, 'yaml-storage'))

    names = {}
    if a.usercache and os.path.exists(a.usercache):
        for e in json.load(open(a.usercache, encoding='utf-8')):
            names[e['uuid'].lower()] = e['name']

    report = []
    totals = {'files new': 0, 'files changed': 0, 'files same': 0, 'nodes added': 0, 'nodes replaced': 0}

    def apply(src_text, dst_path, label, uuid_override=None):
        new = parse(src_text)
        if uuid_override:
            new[0]['uuid'] = uuid_override
        if os.path.exists(dst_path):
            old_text = read(dst_path)
            old = parse(old_text)
        else:
            old = ({}, {}, [])
            old_text = None
            if uuid_override:
                new[0]['uuid'] = uuid_override
            # a new file takes all of 3.5's scalars including uuid
            new_sc = dict(new[0])
            old = ({'uuid': new_sc.get('uuid')} if 'uuid' in new_sc else {}, {}, ['uuid'] if 'uuid' in new_sc else [])
        text, changed, added, replaced = merge(old, new)
        if old_text is None:
            totals['files new'] += 1
        elif text.replace('\r\n', '\n') == old_text.replace('\r\n', '\n'):
            totals['files same'] += 1
            return
        else:
            totals['files changed'] += 1
        totals['nodes added'] += added
        totals['nodes replaced'] += replaced
        with open(dst_path, 'w', encoding='utf-8', newline='\n') as f:
            f.write(text)
        report.append('%-60s %s: +%d nodes, %d replaced, %d fields' % (
            label, 'new' if old_text is None else 'changed', added, replaced, changed))

    for f in sorted(os.listdir(os.path.join(a.source, 'groups'))):
        if f.endswith('.yml'):
            apply(read(os.path.join(a.source, 'groups', f)), os.path.join(dest, 'groups', f), 'groups/' + f)

    offline = 0
    for f in sorted(os.listdir(os.path.join(a.source, 'users'))):
        if not f.endswith('.yml'):
            continue
        text = read(os.path.join(a.source, 'users', f))
        apply(text, os.path.join(dest, 'users', f), 'users/' + f)
        sc = parse(text)[0]
        name = unquote(sc.get('name', ''))
        if name in ('', 'null'):
            name = names.get(f[:-4].lower(), '')
        if name:
            off = offline_uuid(name)
            if off != f[:-4]:
                offline += 1
                apply(text, os.path.join(dest, 'users', off + '.yml'), 'users/%s.yml (offline %s)' % (off, name), off)
        else:
            report.append('users/%s: no name, no offline copy' % f)

    summary = ['LuckPerms 3.5 -> 4.0 merge (3.5 wins)', 'source ' + a.source, 'target ' + dest,
               ', '.join('%s %d' % kv for kv in totals.items()) + ', offline copies %d' % offline, '']
    out = '\n'.join(summary + report) + '\n'
    os.makedirs(report_dir, exist_ok=True)
    with open(os.path.join(report_dir, 'luckperms-report.txt'), 'w', encoding='utf-8') as f:
        f.write(out)
    print('\n'.join(summary))
    print('report: ' + os.path.join(report_dir, 'luckperms-report.txt'))


if __name__ == '__main__':
    sys.exit(main())
