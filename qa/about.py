#!/usr/bin/env python3
"""Tubify About QA: the six rows in his order, no Error log without developer options,
Share the app opens the system share sheet, Privacy policy opens the policy text."""
import subprocess, sys, re, time, os
import xml.etree.ElementTree as ET

OUT = 'shots'
os.makedirs(OUT, exist_ok=True)
RES = open(f'{OUT}/results.txt', 'w')
PKG = 'com.tubify.lite'
APK = sys.argv[1]
ROWS = ['Check for updates', 'Source code', 'Report an issue', 'Contact developer', 'Share the app', 'Privacy policy']


def log(msg):
    print(msg, flush=True)
    RES.write(msg + '\n')
    RES.flush()


def sh(*a, t=90):
    try:
        return subprocess.run(['adb', *a], capture_output=True, timeout=t).stdout
    except Exception:
        return b''


def dump():
    for _ in range(3):
        sh('shell', 'uiautomator', 'dump', '/sdcard/u.xml')
        raw = sh('exec-out', 'cat', '/sdcard/u.xml').decode('utf-8', 'ignore')
        i = raw.find('<?xml')
        if i >= 0:
            try:
                return ET.fromstring(raw[i:])
            except Exception:
                pass
        time.sleep(1)
    return None


def nodes(root):
    return list(root.iter('node')) if root is not None else []


def center(b):
    l, t, r, bo = map(int, re.findall(r'-?\d+', b))
    return (l + r) // 2, (t + bo) // 2


def find(root, txt):
    for n in nodes(root):
        if txt in (n.get('text') or ''):
            return n
    return None


def screen():
    out = sh('shell', 'wm', 'size').decode()
    m = re.search(r'(\d+)x(\d+)', out)
    return (int(m.group(1)), int(m.group(2))) if m else (1080, 1920)


def scroll_down():
    w, h = screen()
    sh('shell', 'input', 'swipe', str(w // 2), str(int(h * 0.82)), str(w // 2), str(int(h * 0.3)), '300')
    time.sleep(1)


def shot(name):
    sh('shell', 'screencap', '-p', '/sdcard/s.png')
    sh('pull', '/sdcard/s.png', f'{OUT}/{name}.png')
    log(f'shot {name}')


def has(txt, scrolls=0):
    for i in range(scrolls + 1):
        if find(dump(), txt) is not None:
            log(f'PASS has {txt}')
            return True
        if i < scrolls:
            scroll_down()
    log(f'FAIL missing {txt}')
    return False


def tap_text(txt, scrolls=8):
    for i in range(scrolls + 1):
        n = find(dump(), txt)
        if n is not None:
            x, y = center(n.get('bounds'))
            sh('shell', 'input', 'tap', str(x), str(y))
            log(f'tapped {txt}')
            return True
        if i < scrolls:
            scroll_down()
    log(f'FAIL cannot tap {txt}')
    return False


def order(labels):
    root = dump()
    pos = {}
    for n in nodes(root):
        s = n.get('text') or ''
        for L in labels:
            if L in s and L not in pos:
                pos[L] = center(n.get('bounds'))[1]
    for L in labels:
        log(f'  {L}: y={pos.get(L, "MISSING")}')
    ys = [pos[L] for L in labels if L in pos]
    log('ORDER ' + ('PASS' if len(ys) == len(labels) and ys == sorted(ys) else 'FAIL'))


def open_settings():
    sh('shell', 'am', 'force-stop', PKG)
    time.sleep(1)
    sh('shell', 'am', 'start', '-n', f'{PKG}/.MainActivity', '--ez', 'tubify_open_settings', 'true')
    time.sleep(7)


sh('wait-for-device')
out = sh('install', '-r', APK).decode()
log('install: ' + out.strip().splitlines()[-1] if out.strip() else 'install: no output')

open_settings()
has('Tubify settings')
for _ in range(4):
    scroll_down()
shot('01-about')
for row in ROWS:
    has(row, scrolls=3)
order(ROWS)
root = dump()
log('PASS no Error log row' if find(root, 'Error log') is None else 'FAIL Error log row present without developer options')

# Share the app: the system share sheet must come up
tap_text('Share the app')
time.sleep(3)
shot('02-share')
foc = sh('shell', 'dumpsys', 'activity', 'activities').decode()
log('PASS share sheet opened' if re.search(r'ChooserActivity|ResolverActivity|IntentResolver', foc) else 'FAIL share sheet did not open')
sh('shell', 'input', 'keyevent', '4')
time.sleep(2)

# Privacy policy
open_settings()
for _ in range(4):
    scroll_down()
tap_text('Privacy policy')
time.sleep(2)
shot('03-privacy')
has('Tubify collects nothing about you')
log('DONE')
