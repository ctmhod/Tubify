#!/usr/bin/env python3
"""Read the uiautomator dump and answer where to tap. No product logic, only pixels."""
import re
import sys
import xml.etree.ElementTree as ET

PATH = '/tmp/u.xml'


def nodes():
    try:
        root = ET.parse(PATH).getroot()
    except Exception:
        return []
    out = []
    for n in root.iter('node'):
        m = re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', n.get('bounds') or '')
        if not m:
            continue
        a = list(map(int, m.groups()))
        out.append({
            'text': n.get('text') or '',
            'desc': n.get('content-desc') or '',
            'rid': n.get('resource-id') or '',
            'clickable': n.get('clickable') == 'true',
            'xy': ((a[0] + a[2]) // 2, (a[1] + a[3]) // 2),
            'area': (a[2] - a[0]) * (a[3] - a[1]),
        })
    return out


def _height():
    try:
        root = ET.parse(PATH).getroot()
        return int(root.get('display_height') or 0) or 2400
    except Exception:
        return 2400


def main():
    if len(sys.argv) < 2:
        return 2
    cmd = sys.argv[1]
    if cmd == 'texts':
        print(' | '.join(x['text'] or x['desc'] for x in nodes() if x['text'] or x['desc']))
        return 0
    if cmd == 'rid':
        want = sys.argv[2]
        hits = [x for x in nodes() if want in x['rid']]
        if hits:
            print(hits[0]['xy'][0], hits[0]['xy'][1])
            return 0
        return 1
    if cmd == 'lowest':
        hits = [x for x in nodes() if x['clickable'] and x['xy'][1] > 0.75 * _height()]
        if not hits:
            return 1
        hits.sort(key=lambda x: -x['xy'][1])
        print(hits[0]['xy'][0], hits[0]['xy'][1])
        return 0
    if cmd == 'bottomright':
        frac = float(sys.argv[2]) if len(sys.argv) > 2 else 0.85
        hits = [x for x in nodes() if x['clickable'] and x['xy'][1] > frac * _height()]
        if not hits:
            return 1
        hits.sort(key=lambda x: -x['xy'][0])
        print(hits[0]['xy'][0], hits[0]['xy'][1])
        return 0
    if cmd == 'biggest':
        frac = float(sys.argv[2]) if len(sys.argv) > 2 else 0.6
        cands = [x for x in nodes() if x['clickable'] and x['xy'][1] > frac * _height()]
        if not cands:
            return 1
        cands.sort(key=lambda x: -x.get('area', 0))
        print(cands[0]['xy'][0], cands[0]['xy'][1])
        return 0
    if cmd == 'tap':
        want = sys.argv[2].lower()
        mode = sys.argv[3] if len(sys.argv) > 3 else ''
        hits = []
        for x in nodes():
            t = (x['text'] or '').lower()
            d = (x['desc'] or '').lower()
            if not t and not d:
                continue
            if mode == 'exact':
                ok = t == want or d == want
            else:
                ok = want in t or want in d
            if ok:
                hits.append(x)
        if not hits:
            return 1
        if mode == 'bottom':
            hits.sort(key=lambda x: -x['xy'][1])
        else:
            hits.sort(key=lambda x: (not x['clickable'], x['xy'][1], x['xy'][0]))
        print(hits[0]['xy'][0], hits[0]['xy'][1])
        return 0
    return 2


if __name__ == '__main__':
    sys.exit(main())
