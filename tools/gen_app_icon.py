"""Draws Sonin's program icon (the file keeps its old name for the updater) (desktop/app/PairFree.ico) from the same shapes as the Android launcher icon (res/drawable/ic_launcher_foreground.xml):
an orange earbud dot, an orange sound arc and a cream outer arc on graphite. Needs Pillow.

    python tools/gen_app_icon.py
"""
import math
import pathlib

from PIL import Image, ImageDraw

ROOT = pathlib.Path(__file__).resolve().parent.parent
TARGET = ROOT / "desktop" / "app" / "PairFree.ico"
BACK = (0x20, 0x21, 0x24, 255)
ORANGE = (0xFF, 0x7A, 0x1A, 255)
CREAM = (0xF5, 0xF2, 0xEC, 255)
SIZES = [16, 24, 32, 48, 64, 128, 256]
SCALE = 8  # supersampling, for edges that are smooth at every size


def draw(size: int) -> Image.Image:
    n = size * SCALE
    img = Image.new("RGBA", (n, n), BACK)
    d = ImageDraw.Draw(img)
    # The launcher icon's canvas is 108 units and its middle 66 show: x and y from 21 to 87.
    unit = n / 66.0

    def box(cx, cy, r):
        return [(cx - r - 21) * unit, (cy - r - 21) * unit, (cx + r - 21) * unit, (cy + r - 21) * unit]

    # The launcher paths exactly: dot M34,54 r10; arcs M56,38 A22 to M56,70 in
    # orange and M66,28 A36 to M66,80 in cream, stroke 6, round caps. Each
    # arc's centre sits left of its chord by sqrt(radius^2 - half-chord^2).
    d.ellipse(box(44.0, 54.0, 10.0), fill=ORANGE)
    for ex, ey, radius, colour in ((56.0, 38.0, 22.0, ORANGE), (66.0, 28.0, 36.0, CREAM)):
        half = 54.0 - ey
        cx = ex - math.sqrt(radius ** 2 - half ** 2)
        limit = abs(math.degrees(math.atan2(ey - 54.0, ex - cx)))
        d.arc(box(cx, 54.0, radius), start=-limit, end=limit, fill=colour, width=round(6 * unit))
        for sign in (-1, 1):
            d.ellipse(box(ex, 54.0 + sign * half, 3.0), fill=colour)
    return img.resize((size, size), Image.LANCZOS)


def main():
    frames = [draw(s) for s in SIZES]
    frames[-1].save(TARGET, format="ICO", sizes=[(s, s) for s in SIZES], append_images=frames[:-1])
    print("wrote", TARGET.relative_to(ROOT), TARGET.stat().st_size, "bytes")


if __name__ == "__main__":
    main()
