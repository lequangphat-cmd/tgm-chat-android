#!/usr/bin/env python3
"""Builds TGM Chat icons and header logos for Android, iOS and the web theme.

Usage: make_logos.py ROUND_SRC WIDE_SRC [--android DIR] [--ios DIR] [--web DIR] [--preview DIR]

ROUND_SRC is the round 30/10 years emblem (app icon), WIDE_SRC the
horizontal 30 | 10 years lockup (header logo). Each target is optional.
"""
import argparse
import os

from PIL import Image, ImageChops, ImageDraw

WHITE = (255, 255, 255, 255)


def trim(im, tol=18):
    """Crops away a near-white (or flat) border."""
    rgb = im.convert('RGB')
    bg = Image.new('RGB', rgb.size, rgb.getpixel((0, 0)))
    diff = ImageChops.difference(rgb, bg).convert('L').point(lambda v: 255 if v > tol else 0)
    box = diff.getbbox()
    return im.crop(box) if box else im


def round_emblem(path):
    """Square RGBA emblem: the circle, transparent outside it."""
    im = trim(Image.open(path).convert('RGBA'))
    side = max(im.size)
    sq = Image.new('RGBA', (side, side), WHITE)
    sq.paste(im, ((side - im.width) // 2, (side - im.height) // 2), im)
    big = 4 * side
    mask = Image.new('L', (big, big), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, big - 1, big - 1), fill=255)
    sq.putalpha(mask.resize((side, side), Image.LANCZOS))
    return sq


def wide_logo(path):
    """Horizontal lockup on white, trimmed."""
    im = trim(Image.open(path).convert('RGBA'))
    out = Image.new('RGBA', im.size, WHITE)
    out.alpha_composite(im)
    return out


def on_canvas(emblem, canvas, ratio, bg=None):
    """Emblem centred on a square canvas, its diameter = ratio * canvas."""
    d = round(canvas * ratio)
    out = Image.new('RGBA', (canvas, canvas), bg or (0, 0, 0, 0))
    e = emblem.resize((d, d), Image.LANCZOS)
    out.alpha_composite(e, ((canvas - d) // 2, (canvas - d) // 2))
    return out


def card(wide, width, pad=0.06, radius=0.08):
    """Wide logo on a white rounded card, transparent corners."""
    w = round(width * (1 - 2 * pad))
    h = round(wide.height * w / wide.width)
    p = round(width * pad)
    H = h + 2 * p
    out = Image.new('RGBA', (width, H), (0, 0, 0, 0))
    big = Image.new('L', (width * 4, H * 4), 0)
    r = round(min(width, H) * radius * 4 * 2)
    ImageDraw.Draw(big).rounded_rectangle((0, 0, width * 4 - 1, H * 4 - 1), r, fill=255)
    bg = Image.new('RGBA', (width, H), WHITE)
    bg.putalpha(big.resize((width, H), Image.LANCZOS))
    out.alpha_composite(bg)
    out.alpha_composite(wide.resize((w, h), Image.LANCZOS), (p, p))
    return out


def save(im, path, rgb=False):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    if rgb:
        flat = Image.new('RGB', im.size, (255, 255, 255))
        flat.paste(im, mask=im.split()[3])
        im = flat
    im.save(path, optimize=True)


DENS = {'mdpi': 1, 'hdpi': 1.5, 'xhdpi': 2, 'xxhdpi': 3, 'xxxhdpi': 4}


def android(root, emblem, wide):
    res = os.path.join(root, 'app/src/main/res')
    for d, k in DENS.items():
        # adaptive foreground: 108dp canvas, emblem inside the 66dp safe zone
        save(on_canvas(emblem, round(108 * k), 66 / 108), f'{res}/drawable-{d}/ic_launcher_foreground.png')
        save(on_canvas(emblem, round(48 * k), 46 / 48), f'{res}/mipmap-{d}/ic_launcher.png')
        save(card(wide, round(240 * k)), f'{res}/drawable-{d}/ic_logo.png')
    save(on_canvas(emblem, 512, 0.94, WHITE), os.path.join(root, 'app/src/main/ic_launcher-web.png'), rgb=True)


def ios(root, emblem, wide):
    app = os.path.join(root, 'NextcloudTalk')
    xc = os.path.join(app, 'Images.xcassets')
    save(emblem.resize((1024, 1024), Image.LANCZOS), f'{app}/AppIcon.icon/Assets/tgm-logo.png')
    save(on_canvas(emblem, 1024, 0.94, WHITE), f'{xc}/AppIcon.appiconset/talk-icon1024@1x.png', rgb=True)
    for s in (1, 2, 3):
        sfx = '' if s == 1 else f'@{s}x'
        save(card(wide, 250 * s, pad=0.04), f'{xc}/loginLogo.imageset/loginLogo{sfx}.png')
        save(card(wide, 280 * s, pad=0.04), f'{xc}/launchscreen.imageset/launchscreen{sfx}.png')


def web(root, emblem, wide):
    img = os.path.join(root, 'apps/tgm_theme/img')
    save(emblem.resize((512, 512), Image.LANCZOS), f'{img}/logo-round.png')
    save(emblem.resize((192, 192), Image.LANCZOS), f'{img}/icon-192.png')
    save(emblem.resize((64, 64), Image.LANCZOS), f'{img}/favicon.png')
    save(on_canvas(emblem, 180, 0.94, WHITE), f'{img}/apple-touch-icon.png', rgb=True)
    # maskable: keep the emblem inside the 80% safe circle
    save(on_canvas(emblem, 512, 0.80, WHITE), f'{img}/icon-maskable-512.png')
    save(card(wide, 1200, pad=0.04), f'{img}/logo-header.png')


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('round_src')
    ap.add_argument('wide_src')
    ap.add_argument('--android')
    ap.add_argument('--ios')
    ap.add_argument('--web')
    a = ap.parse_args()
    emblem = round_emblem(a.round_src)
    wide = wide_logo(a.wide_src)
    print('emblem', emblem.size, 'wide', wide.size)
    if a.android:
        android(a.android, emblem, wide)
    if a.ios:
        ios(a.ios, emblem, wide)
    if a.web:
        web(a.web, emblem, wide)


if __name__ == '__main__':
    main()
