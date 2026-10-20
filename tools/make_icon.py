"""Draws the mod icon (a leather quest journal with a gold quest mark) as pixel art.

Writes src/main/resources/assets/storyquest/icon.png: drawn at 32x32, scaled up 4x without
smoothing so the pixels stay sharp in Mod Menu and launchers.

Usage: python3 tools/make_icon.py   (needs Pillow)
"""

from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "src" / "main" / "resources" / "assets" / "storyquest" / "icon.png"
SIZE = 32
SCALE = 4

OUTLINE = (42, 23, 8, 255)
COVER = (122, 74, 35, 255)
COVER_LIGHT = (154, 99, 52, 255)
COVER_DARK = (90, 52, 23, 255)
SPINE = (78, 44, 18, 255)
SPINE_BAND = (107, 62, 27, 255)
PAGES = (232, 221, 181, 255)
PAGE_LINE = (201, 188, 142, 255)
GOLD = (232, 184, 74, 255)
GOLD_DARK = (184, 134, 42, 255)
EMBLEM = (58, 34, 16, 255)
MARK = (255, 228, 92, 255)


def main():
    img = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    # Pages, visible on the right and bottom edge (the cover sits slightly up and left).
    d.rectangle([8, 5, 26, 28], fill=OUTLINE)
    d.rectangle([9, 6, 25, 27], fill=PAGES)
    for y in range(8, 27, 2):
        d.point((25, y), fill=PAGE_LINE)
    for x in range(10, 25, 2):
        d.point((x, 27), fill=PAGE_LINE)

    # Cover with a raised look: light top-left edge, dark bottom-right edge.
    d.rectangle([5, 3, 24, 26], fill=OUTLINE)
    d.rectangle([6, 4, 23, 25], fill=COVER)
    d.line([(6, 4), (23, 4)], fill=COVER_LIGHT)
    d.line([(6, 4), (6, 25)], fill=COVER_LIGHT)
    d.line([(7, 25), (23, 25)], fill=COVER_DARK)
    d.line([(23, 5), (23, 25)], fill=COVER_DARK)

    # Spine with two bands.
    d.rectangle([6, 4, 8, 25], fill=SPINE)
    for y in (8, 21):
        d.line([(6, y), (8, y)], fill=SPINE_BAND)

    # Gold corner fittings on the open side.
    for (x, y) in ((21, 4), (21, 23)):
        d.rectangle([x, y, x + 2, y + 2], fill=GOLD)
        d.point((x + 2, y + 2 if y > 10 else y), fill=GOLD_DARK)

    # Emblem: dark round plate with a gold rim and a yellow "!" quest mark.
    cx, cy, r = 15, 14, 6
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=GOLD)
    d.ellipse([cx - r + 1, cy - r + 1, cx + r - 1, cy + r - 1], fill=EMBLEM)
    d.rectangle([cx - 1, cy - 4, cx, cy + 1], fill=MARK)
    d.rectangle([cx - 1, cy + 3, cx, cy + 4], fill=MARK)

    OUT.parent.mkdir(parents=True, exist_ok=True)
    img.resize((SIZE * SCALE, SIZE * SCALE), Image.NEAREST).save(OUT)
    print(f"wrote {OUT.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
