#!/usr/bin/env python3
"""Render the RoyalConsole icon set from design/icon.svg.

Outputs:
  app/src/main/res/drawable/ic_launcher_foreground.xml  (vector, 108dp)
  app/src/main/res/drawable/ic_launcher_monochrome.xml  (vector, 108dp)
  app/src/main/res/drawable/ic_notification.xml        (24dp white)
  app/src/main/res/mipmap-*/ic_launcher*.png            (48..192 px)
  docs/icon-512.png, build/icon.png, design/preview.png
"""
import os
import subprocess
import cairosvg
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
RES = os.path.join(ROOT, "android/app/src/main/res")
ACCENT = (90, 160, 240, 255)
BG = (20, 22, 26, 255)
WHITE = (255, 255, 255, 255)

SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def render_svg(svg, size):
    png = os.path.join("/tmp", "rc-icon-%d.png" % size)
    cairosvg.svg2png(url=svg, write_to=png, output_width=size, output_height=size)
    return Image.open(png).convert("RGBA")


def rounded(img, radius_ratio):
    w, h = img.size
    mask = Image.new("L", (w, h), 0)
    d = ImageDraw.Draw(mask)
    d.rounded_rectangle([0, 0, w - 1, h - 1], radius=int(w * radius_ratio), fill=255)
    out = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    out.paste(img, (0, 0), mask)
    return out


def main():
    icon = os.path.join(HERE, "icon.svg")
    mono = os.path.join(HERE, "icon-mono.svg")

    # Legacy launcher PNGs (full square, the launcher applies its own mask).
    for density, px in SIZES.items():
        folder = os.path.join(RES, "mipmap-%s" % density)
        os.makedirs(folder, exist_ok=True)
        img = render_svg(icon, px)
        img.save(os.path.join(folder, "ic_launcher.png"))
        rounded(img, 0.22).save(os.path.join(folder, "ic_launcher_round.png"))

    # Hi-res assets.
    render_svg(icon, 512).save(os.path.join(ROOT, "docs/icon-512.png"))
    render_svg(icon, 512).save(os.path.join(ROOT, "build/icon.png"))

    # Notification: white silhouette on transparent, 24dp.
    n = render_svg(mono, 96)
    alpha = n.split()[3]
    white = Image.new("RGBA", n.size, WHITE)
    white.putalpha(alpha)
    white.save(os.path.join(RES, "drawable/ic_notification_png.png"))
    # The vector drawable is authored by hand; remove the temporary PNG.
    os.remove(os.path.join(RES, "drawable/ic_notification_png.png"))

    # Preview sheet: masks, sizes, monochrome, notification strip.
    sheet = Image.new("RGBA", (900, 560), (245, 246, 248, 255))
    d = ImageDraw.Draw(sheet)
    x = 40
    for label, im in [
        ("adaptive", rounded(render_svg(icon, 192), 0.28)),
        ("round", rounded(render_svg(icon, 192), 0.5)),
        ("square", render_svg(icon, 192)),
    ]:
        sheet.alpha_composite(im, (x, 40))
        d.text((x, 245), label, fill=(20, 22, 26, 255))
        x += 220
    # sizes
    x = 40
    for px in (96, 48, 24):
        im = render_svg(icon, px)
        sheet.alpha_composite(im, (x, 300))
        d.text((x, 300 + px + 6), "%dpx" % px, fill=(20, 22, 26, 255))
        x += px + 40
    # monochrome tinted on dark
    m = render_svg(mono, 128)
    a = m.split()[3]
    tinted = Image.new("RGBA", m.size, (20, 22, 26, 255))
    tinted.putalpha(a)
    sheet.alpha_composite(tinted, (700, 290))
    d.text((700, 430), "monochrome", fill=(20, 22, 26, 255))
    # notification strip
    d.rectangle([40, 460, 860, 510], fill=(20, 22, 26, 255))
    sheet.alpha_composite(white.resize((36, 36)), (60, 467))
    d.text((110, 478), "status bar notification", fill=(255, 255, 255, 255))
    sheet.save(os.path.join(HERE, "preview.png"))
    print("icon set written")


if __name__ == "__main__":
    main()
