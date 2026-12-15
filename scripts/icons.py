#!/usr/bin/env python3
"""Builds GlassDrive's icon set: Lucide SVGs (ISC) -> Android vector drawables with one stroke width,
round caps and joins, white (tinted at runtime). Usage:
  npm pack lucide-static && tar xzf lucide-static-*.tgz   (in a scratch folder)
  scripts/icons.py <lucide>/package/icons app/src/main/res/drawable
The list below is the whole set; add names there, not by hand in res/.
"""
import re, sys, xml.etree.ElementTree as ET
from pathlib import Path

STROKE = 1.9   # Tokens.IconSize.STROKE

ICONS = {
    'house': 'home', 'layout-grid': 'grid', 'music': 'music', 'message-circle': 'messages', 'mic': 'mic',
    'mic-off': 'mic_off', 'settings': 'settings', 'play': 'play', 'pause': 'pause', 'skip-back': 'prev',
    'skip-forward': 'next', 'shuffle': 'shuffle', 'repeat': 'repeat', 'repeat-1': 'repeat_one', 'list-music': 'queue',
    'volume-2': 'volume', 'volume-1': 'volume_low', 'volume-x': 'volume_off', 'bell': 'bell', 'bell-off': 'bell_off',
    'x': 'close', 'search': 'search', 'star': 'star', 'eye-off': 'hidden', 'eye': 'visible',
    'chevron-left': 'chevron_left', 'chevron-right': 'chevron_right', 'chevron-up': 'chevron_up', 'chevron-down': 'chevron_down',
    'arrow-up': 'up', 'arrow-down': 'down', 'car': 'car', 'wifi': 'wifi', 'usb': 'usb', 'bluetooth': 'bluetooth',
    'gauge': 'gauge', 'sun': 'sun', 'moon': 'moon', 'sun-moon': 'sun_moon', 'sparkles': 'sparkles', 'check': 'check',
    'reply': 'reply', 'phone': 'phone', 'user': 'user', 'radio': 'radio', 'activity': 'activity',
    'smartphone': 'smartphone', 'info': 'info', 'triangle-alert': 'alert', 'trash-2': 'trash', 'grip-vertical': 'grip',
    'plus': 'plus', 'minus': 'minus', 'keyboard': 'keyboard', 'delete': 'backspace', 'clock': 'clock',
    'battery-medium': 'battery', 'audio-lines': 'waves', 'loader-circle': 'thinking', 'palette': 'palette',
    'app-window': 'app', 'send': 'send', 'thumbs-up': 'thumbs_up', 'layout-list': 'list', 'message-square-text': 'message_text',
    'sliders-horizontal': 'sliders', 'lock': 'lock', 'power': 'power', 'disc-3': 'disc', 'image-off': 'no_image',
    'circle-check': 'ok', 'circle-x': 'error', 'link-2-off': 'unlinked', 'refresh-cw': 'refresh', 'monitor-smartphone': 'mirror',
}


def num(s):
    return float(s) if s not in (None, '') else 0.0


def fmt(v):
    v = round(v, 3)
    return str(int(v)) if v == int(v) else str(v)


def to_path(el):
    tag = el.tag.split('}')[-1]
    a = el.attrib
    if tag == 'path':
        return a['d']
    if tag == 'circle':
        cx, cy, r = num(a['cx']), num(a['cy']), num(a['r'])
        return f"M{fmt(cx - r)},{fmt(cy)}a{fmt(r)},{fmt(r)} 0 1,0 {fmt(2 * r)},0a{fmt(r)},{fmt(r)} 0 1,0 {fmt(-2 * r)},0"
    if tag == 'ellipse':
        cx, cy, rx, ry = num(a['cx']), num(a['cy']), num(a['rx']), num(a['ry'])
        return f"M{fmt(cx - rx)},{fmt(cy)}a{fmt(rx)},{fmt(ry)} 0 1,0 {fmt(2 * rx)},0a{fmt(rx)},{fmt(ry)} 0 1,0 {fmt(-2 * rx)},0"
    if tag == 'line':
        return f"M{fmt(num(a['x1']))},{fmt(num(a['y1']))}L{fmt(num(a['x2']))},{fmt(num(a['y2']))}"
    if tag in ('polyline', 'polygon'):
        pts = re.findall(r'-?[\d.]+', a['points'])
        pairs = [f"{pts[i]},{pts[i + 1]}" for i in range(0, len(pts), 2)]
        return 'M' + 'L'.join(pairs) + ('Z' if tag == 'polygon' else '')
    if tag == 'rect':
        x, y, w, h = num(a.get('x')), num(a.get('y')), num(a['width']), num(a['height'])
        rx = num(a.get('rx') or a.get('ry')); ry = num(a.get('ry') or a.get('rx'))
        if rx == 0:
            return f"M{fmt(x)},{fmt(y)}h{fmt(w)}v{fmt(h)}h{fmt(-w)}Z"
        return (f"M{fmt(x + rx)},{fmt(y)}h{fmt(w - 2 * rx)}a{fmt(rx)},{fmt(ry)} 0 0,1 {fmt(rx)},{fmt(ry)}v{fmt(h - 2 * ry)}"
                f"a{fmt(rx)},{fmt(ry)} 0 0,1 {fmt(-rx)},{fmt(ry)}h{fmt(-(w - 2 * rx))}a{fmt(rx)},{fmt(ry)} 0 0,1 {fmt(-rx)},{fmt(-ry)}"
                f"v{fmt(-(h - 2 * ry))}a{fmt(rx)},{fmt(ry)} 0 0,1 {fmt(rx)},{fmt(-ry)}Z")
    return None


def convert(svg: Path) -> str:
    root = ET.parse(svg).getroot()
    out = []
    for el in root.iter():
        if el is root:
            continue
        d = to_path(el)
        if not d:
            continue
        fill = el.attrib.get('fill')
        filled = fill not in (None, 'none')
        if filled:
            out.append(f'    <path android:fillColor="#FFFFFFFF" android:pathData="{d}" />')
        else:
            out.append(f'    <path android:strokeColor="#FFFFFFFF" android:strokeWidth="{STROKE}" android:strokeLineCap="round" '
                       f'android:strokeLineJoin="round" android:fillColor="#00000000" android:pathData="{d}" />')
    return ('<?xml version="1.0" encoding="utf-8"?>\n<!-- Lucide "%s" (ISC, design/licenses/Lucide-ISC.txt), converted by scripts/icons.py -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n'
            % svg.stem) + '\n'.join(out) + '\n</vector>\n'


def main():
    src, dst = Path(sys.argv[1]), Path(sys.argv[2])
    missing = []
    for lucide, name in ICONS.items():
        f = src / f'{lucide}.svg'
        if not f.exists():
            missing.append(lucide)
            continue
        (dst / f'gd_{name}.xml').write_text(convert(f))
    print(f'{len(ICONS) - len(missing)} icons written', ('missing: ' + ', '.join(missing)) if missing else '')


if __name__ == '__main__':
    main()
