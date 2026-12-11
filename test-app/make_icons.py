"""Draws the TV Check icon (96x96) and TV banner (320x180) into res/drawable."""
import os
import sys

from PIL import Image, ImageDraw, ImageFont

out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "res", "drawable")
os.makedirs(out, exist_ok=True)


def font(size):
    for path in ("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
                 "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf"):
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def pill_mark(d, x, y, w, h):
    # A black "now playing" pill with three green bars: the launcher's own motif.
    d.rounded_rectangle([x, y, x + w, y + h], radius=h // 2, fill=(11, 11, 14))
    bar_w = max(3, h // 6)
    gap = bar_w
    bx = x + h // 2
    for i, frac in enumerate((0.45, 0.8, 0.6)):
        bh = int(h * 0.55 * frac) + 2
        left = bx + i * (bar_w + gap)
        d.rounded_rectangle([left, y + h // 2 + h * 0.28 - bh, left + bar_w, y + h // 2 + h * 0.28],
                            radius=bar_w // 2, fill=(47, 208, 138))


banner = Image.new("RGB", (320, 180), (243, 243, 245))
d = ImageDraw.Draw(banner)
for gx in range(10, 320, 20):
    for gy in range(10, 180, 20):
        d.ellipse([gx - 1, gy - 1, gx + 1, gy + 1], fill=(211, 211, 218))
pill_mark(d, 26, 44, 120, 40)
d.text((26, 104), "TV Check", font=font(40), fill=(20, 20, 24))
banner.save(os.path.join(out, "banner.png"))

icon = Image.new("RGBA", (96, 96), (0, 0, 0, 0))
d = ImageDraw.Draw(icon)
d.rounded_rectangle([0, 0, 95, 95], radius=22, fill=(243, 243, 245))
pill_mark(d, 14, 33, 68, 30)
icon.save(os.path.join(out, "icon.png"))
print("icons written to", out, file=sys.stderr)
