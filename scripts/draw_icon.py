#!/usr/bin/env python3
"""Draws Talarek's mark and writes every file that shows it, so they stay in step: run it after changing the design.

The design (the user's, 2026-11-20): two stacks of gold coins, a coin standing in front of them with a serif T
engraved, and a small Android head sitting on the shorter stack (the Android robot is Google's, CC BY 3.0, credited in
About). Everything here is drawn fresh; nothing comes from the old app's icon.

Writes:
  app/.../drawable/ic_launcher_foreground.xml   the launcher icon's picture (108 dp canvas, safe zone 21..87)
  app/.../drawable/ic_launcher_monochrome.xml   the themed, one-color launcher icon
  core/designsystem/.../drawable/talarek_logo.xml   the icon on its cream tile, for widgets and screens
  core/designsystem/.../drawable/talarek_coins.xml  the picture alone, for a tile of another color
  core/platform/.../drawable/ic_stat_talarek.xml    the status bar icon of every notification
"""
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

GOLD_SIDE, GOLD_TOP, GOLD_RIM = '#C98F16', '#F2C14E', '#E2AA2C'
FACE, FACE_INNER, ENGRAVING = '#F2C14E', '#E7B53C', '#A8720E'
CREAM, ANDROID = '#FBF5E6', '#3DDC84'


def f(value):
    return f'{value:.2f}'.rstrip('0').rstrip('.')


def coin_in_stack(cx, y, rx=12.5, ry=4.0, h=4.6):
    side = f'M{f(cx-rx)},{f(y)}L{f(cx-rx)},{f(y+h)}A{rx},{ry} 0 0,0 {f(cx+rx)},{f(y+h)}L{f(cx+rx)},{f(y)}Z'
    top = f'M{f(cx-rx)},{f(y)}A{rx},{ry} 0 1,0 {f(cx+rx)},{f(y)}A{rx},{ry} 0 1,0 {f(cx-rx)},{f(y)}Z'
    inner = rx - 2.2
    rim = f'M{f(cx-inner)},{f(y)}A{f(inner)},{f(ry-0.9)} 0 1,0 {f(cx+inner)},{f(y)}A{f(inner)},{f(ry-0.9)} 0 1,0 {f(cx-inner)},{f(y)}Z'
    return [(GOLD_SIDE, side), (GOLD_TOP, top), (GOLD_RIM, rim)]


def stack(cx, bottom, count, step=4.8):
    shapes = []
    for i in range(count):
        shapes += coin_in_stack(cx, bottom - i * step)
    return shapes


def circle(cx, cy, r):
    return f'M{f(cx-r)},{f(cy)}a{f(r)},{f(r)} 0 1,0 {f(2*r)},0a{f(r)},{f(r)} 0 1,0 {f(-2*r)},0Z'


def serif_t(cx, cy, s):
    """A T with flared serifs on its bar and a foot, about 18 units wide at scale 1."""
    points = 'M-9,-10H9V-4.4L7.6,-6.1Q6.2,-7 3.6,-7H2V6.9Q2,8.4 4.9,8.6V10H-4.9V8.6Q-2,8.4 -2,6.9V-7H-3.6Q-6.2,-7 -7.6,-6.1L-9,-4.4Z'
    out, number, numbers = [], '', []
    # Scale and move every coordinate pair; the path has only absolute commands with x,y pairs or single values.
    import re
    tokens = re.findall(r'[A-Za-z]|-?\d+(?:\.\d+)?', points)
    command, args = None, []

    def flush():
        if command is None:
            return
        if command in 'MLQ':
            coords = [float(a) for a in args]
            pairs = [f'{f(cx + coords[i] * s)},{f(cy + coords[i + 1] * s)}' for i in range(0, len(coords), 2)]
            out.append(command + ' '.join(pairs))
        elif command == 'H':
            out.append('H' + f(cx + float(args[0]) * s))
        elif command == 'V':
            out.append('V' + f(cy + float(args[0]) * s))
        elif command == 'Z':
            out.append('Z')
    for token in tokens:
        if token.isalpha():
            flush()
            command, args = token, []
        else:
            args.append(token)
    flush()
    return ''.join(out)


def android_head(cx, cy, r):
    """A small Android head: a half disc with two antennae; the eyes are cut out where there is a fill."""
    head = f'M{f(cx-r)},{f(cy)}a{f(r)},{f(r)} 0 0,1 {f(2*r)},0Z'
    a = r * 0.66
    left = f'M{f(cx-a*0.55)},{f(cy-r*0.86)}l{f(-r*0.22)},{f(-r*0.39)}a{f(r*0.07)},{f(r*0.07)} 0 0,1 {f(r*0.12)},{f(-r*0.07)}l{f(r*0.22)},{f(r*0.39)}Z'
    right = f'M{f(cx+a*0.55)},{f(cy-r*0.86)}l{f(r*0.22)},{f(-r*0.39)}a{f(r*0.07)},{f(r*0.07)} 0 0,0 {f(-r*0.12)},{f(-r*0.07)}l{f(-r*0.22)},{f(r*0.39)}Z'
    eyes = circle(cx - r * 0.45, cy - r * 0.45, r * 0.12) + circle(cx + r * 0.45, cy - r * 0.45, r * 0.12)
    return head, left, right, eyes


# The scene, on the 108-unit launcher canvas.
TALL = stack(38, 66, 6)
SHORT = stack(70, 69, 4)
COIN = (54, 66, 16.5)  # the standing coin: centre and radius
HEAD = (70, 54.8, 12.5)  # as wide as the shorter stack, sitting on its top coin


def scene():
    shapes = TALL + SHORT
    # The head sits on the shorter stack, behind the standing coin.
    head, left, right, eyes = android_head(*HEAD)
    shapes += [(ANDROID, head), (ANDROID, left), (ANDROID, right), ('#FFFFFF', eyes)]
    cx, cy, r = COIN
    shapes += [(GOLD_SIDE, circle(cx + 1.2, cy + 1.4, r)), (FACE, circle(cx, cy, r)), (FACE_INNER, circle(cx, cy, r - 2.6)),
               (ENGRAVING, serif_t(cx, cy + 0.4, 0.95))]
    return shapes


def vector(comment, size, viewport, paths, viewbox_origin=(0, 0)):
    x0, y0 = viewbox_origin
    lines = ['<?xml version="1.0" encoding="utf-8"?>', f'<!-- {comment} Written by scripts/draw_icon.py; change it there. -->',
             '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
             f'    android:width="{size}dp"', f'    android:height="{size}dp"',
             f'    android:viewportWidth="{viewport}"', f'    android:viewportHeight="{viewport}">']
    if (x0, y0) != (0, 0):
        lines.append(f'    <group android:translateX="{f(-x0)}" android:translateY="{f(-y0)}">')
    indent = '        ' if (x0, y0) != (0, 0) else '    '
    for path in paths:
        lines.append(indent + path)
    if (x0, y0) != (0, 0):
        lines.append('    </group>')
    lines.append('</vector>')
    return '\n'.join(lines) + '\n'


def fill(color, data, even_odd=False):
    rule = ' android:fillType="evenOdd"' if even_odd else ''
    return f'<path android:fillColor="{color}"{rule} android:pathData="{data}" />'


def write(relative, text):
    path = ROOT / relative
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text)
    print('wrote', relative)


def main():
    picture = [fill(c, d) for c, d in scene()]
    write('app/src/main/res/drawable/ic_launcher_foreground.xml',
          vector('Two stacks of coins, a standing coin with a T, and a small Android head (Google, CC BY 3.0).', 108, 108, picture))

    cx, cy, r = COIN
    head, left, right, eyes = android_head(*HEAD)
    def outline(cx, bottom, count, step=4.8, rx=12.5, ry=4.0, h=4.6):
        top = bottom - (count - 1) * step
        return (f'M{f(cx-rx)},{f(top)}A{rx},{ry} 0 1,0 {f(cx+rx)},{f(top)}A{rx},{ry} 0 1,0 {f(cx-rx)},{f(top)}Z'
                f'M{f(cx-rx)},{f(top)}L{f(cx-rx)},{f(bottom+h)}A{rx},{ry} 0 0,0 {f(cx+rx)},{f(bottom+h)}L{f(cx+rx)},{f(top)}')
    stroke = '<path android:strokeColor="#FFFFFF" android:strokeWidth="2.2" android:strokeLineJoin="round" android:pathData="{}" />'
    mono = [stroke.format(outline(38, 66, 6)), stroke.format(outline(70, 69, 4)),
            fill('#FFFFFF', circle(cx, cy, r) + serif_t(cx, cy + 0.4, 0.95), even_odd=True),
            fill('#FFFFFF', head + left + right + eyes, even_odd=True)]
    write('app/src/main/res/drawable/ic_launcher_monochrome.xml',
          vector('The themed launcher icon in one color: stack outlines, the coin with its T cut out, the Android head.', 108, 108, mono))

    # The tile for widgets and screens: the picture on a rounded cream square, cropped to the safe zone.
    tile = [fill(CREAM, 'M30,21h48a9,9 0 0,1 9,9v48a9,9 0 0,1 -9,9h-48a9,9 0 0,1 -9,-9v-48a9,9 0 0,1 9,-9Z')] + picture
    write('core/designsystem/src/main/res/drawable/talarek_logo.xml',
          vector("Talarek's icon on its tile, for widgets and screens.", 48, 66, tile, viewbox_origin=(21, 21)))

    # The picture alone, cropped like the tile, for the 1x1 widget, whose tile has the account's color.
    write('core/designsystem/src/main/res/drawable/talarek_coins.xml',
          vector("Talarek's picture without its tile, to lay on a tile of another color.", 48, 66, picture, viewbox_origin=(21, 21)))

    # The status bar icon: one color, so the standing coin with its T cut out, on a 24-unit canvas.
    status = [fill('#FFFFFF', circle(12, 12, 10) + circle(12, 12, 8.4) + serif_t(12, 12.2, 0.62), even_odd=True)]
    write('core/platform/src/main/res/drawable/ic_stat_talarek.xml',
          vector("Talarek's notification icon: a coin with a T.", 24, 24, status))


if __name__ == '__main__':
    main()
