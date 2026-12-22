#!/usr/bin/env python3
"""Dựng icon.png (432) và banner.png (640×360, Android TV) từ brand/tdeskit-logo.svg (logo app). Cần: pip install cairosvg pillow"""
import io, os
import cairosvg
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
RES = os.path.join(ROOT, 'app/src/main/res/drawable-nodpi')
FONTS = os.path.join(ROOT, 'app/src/main/assets/fonts')
SVG = os.path.join(ROOT, 'brand/tdeskit-logo.svg')
A, B = (0x0F, 0x17, 0x2A), (0x1E, 0x29, 0x3B)


def logo(px):
    return Image.open(io.BytesIO(cairosvg.svg2png(url=SVG, output_width=px, output_height=px))).convert('RGBA')


def back(w, h):
    im = Image.new('RGB', (w, h))
    im.putdata([tuple(round(a + (b - a) * (x / w + y / h) / 2) for a, b in zip(A, B)) for y in range(h) for x in range(w)])
    return im


icon = back(432, 432)
icon.paste(logo(340), (46, 46), logo(340))
icon.save(os.path.join(RES, 'icon.png'), optimize=True)

banner = back(640, 360)
font = ImageFont.truetype(os.path.join(FONTS, [f for f in os.listdir(FONTS) if f.lower().startswith('chakra') and f.endswith('.ttf')][0]), 88)
d = ImageDraw.Draw(banner)
L, GAP = 216, 22
w = L + GAP + d.textlength('tDesKit', font=font)
x = round((640 - w) / 2)
banner.paste(logo(L), (x, (360 - L) // 2), logo(L))
x += L + GAP
d.text((x, 180), 't', font=font, fill='#FFE14D', anchor='lm')
d.text((x + d.textlength('t', font=font), 180), 'DesKit', font=font, fill='#4A9BFF', anchor='lm')
banner.save(os.path.join(RES, 'banner.png'), optimize=True)
