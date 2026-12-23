"""Paints the accessory menu for the resource pack. Run from the Hephaestus folder: python tools/accessory_art.py [preview.png]

The menu is a 3 row chest whose title draws a painted panel over the vanilla one. The client drops
glyphs wider than 256 texels, so the panel is cut into tiles.
"""
import json
import math
import random
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

S = 4  # texels per GUI pixel
W, H = 176, 168
COLUMNS, ROWS = 4, 3
ASSETS = Path("src/wardrobe/assets/hephaestus")
PAINT = Path("src/main/rhea/assets/paint-backdrop.png")
ARROW = Path("src/main/rhea/assets/paint-back.png")
GOLD, GOLD_DARK, GOLD_LIGHT = (196, 152, 74), (104, 76, 36), (244, 214, 140)
# The client writes "Inventory" in this colour below the slots. A strip in the same colour hides it.
LABEL = (0x40, 0x40, 0x40)
NECKLACE, RINGS = (80, 36), ((26, 36), (134, 36))


def px(value):
    return round(value * S)


def slot(draw, x, y, gold):
    """x and y are the top left of the 16x16 item."""
    draw.rectangle((px(x - 1), px(y - 1), px(x + 17) - 1, px(y + 17) - 1), fill=GOLD_DARK if gold else (38, 46, 49))
    draw.rectangle((px(x - .5), px(y - .5), px(x + 16.5) - 1, px(y + 16.5) - 1), fill=(17, 22, 25) if gold else (15, 20, 22))
    if gold:
        draw.rectangle((px(x - 2), px(y - 2), px(x + 18) - 1, px(y + 18) - 1), outline=GOLD, width=3)
        for cx, cy in ((x - 2, y - 2), (x + 18, y - 2), (x - 2, y + 18), (x + 18, y + 18)):
            r = 2
            draw.polygon([(px(cx), px(cy - r)), (px(cx + r), px(cy)), (px(cx), px(cy + r)), (px(cx - r), px(cy))], fill=GOLD_LIGHT, outline=GOLD_DARK)


def chain(draw, start, end, sag):
    """Links hanging between two points."""
    points = []
    for i in range(201):
        t = i / 200
        points.append((start[0] + (end[0] - start[0]) * t, start[1] + (end[1] - start[1]) * t + sag * math.sin(math.pi * t)))
    travelled, last = 0, points[0]
    index = 0
    for point in points:
        travelled += math.dist(last, point)
        last = point
        if travelled >= 2.6:
            travelled = 0
            index += 1
            r = 1.5 if index % 2 else 1.0
            x, y = point
            draw.ellipse((px(x - r), px(y - r), px(x + r), px(y + r)), outline=GOLD if index % 2 else GOLD_LIGHT, width=3)


def panel():
    paint = Image.open(PAINT).convert("RGB")
    # Lower left part of the menus' backdrop: only dark brush strokes.
    base = paint.crop((40, 420, 40 + W * S, 420 + 460)).resize((W * S, H * S), Image.LANCZOS)
    image = base.point(lambda v: min(255, int(v * 1.25 + 4)))
    glow = Image.new("L", image.size, 0)
    ImageDraw.Draw(glow).ellipse((px(28), px(2), px(148), px(78)), fill=90)
    glow = glow.filter(ImageFilter.GaussianBlur(px(12)))
    image = Image.composite(Image.new("RGB", image.size, (96, 38, 30)), image, glow)
    draw = ImageDraw.Draw(image)

    draw.rectangle((0, 0, W * S - 1, H * S - 1), outline=(8, 11, 13), width=px(1))
    draw.rectangle((px(1), px(1), px(W - 1) - 1, px(H - 1) - 1), outline=GOLD_DARK, width=2)
    draw.rectangle((px(2.5), px(2.5), px(W - 2.5) - 1, px(H - 2.5) - 1), outline=(52, 60, 63), width=2)
    for x, y in ((2, 2), (W - 2, 2), (2, H - 2), (W - 2, H - 2)):
        r = 3
        draw.polygon([(px(x), px(y - r)), (px(x + r), px(y)), (px(x), px(y + r)), (px(x - r), px(y))], fill=GOLD, outline=GOLD_DARK)

    # The necklace slot is the pendant, the ring slots hang on the same chain.
    for ring, direction in zip(RINGS, (-1, 1)):
        edge = (NECKLACE[0] + 8 + direction * 10, NECKLACE[1] + 2)
        chain(draw, (ring[0] + 8 - direction * 11, ring[1] + 2), edge, 9)
    slot(draw, *NECKLACE, True)
    for ring in RINGS:
        slot(draw, *ring, True)

    # Rough brush stroke behind the client's own label
    randomizer = random.Random(7)
    for row in range(px(72.5), px(83)):
        left, right = px(6) + randomizer.randint(0, 5), px(68) - randomizer.randint(0, 26)
        draw.line((left, row, right, row), fill=LABEL)
    for row in range(3):
        for column in range(9):
            slot(draw, 8 + column * 18, 85 + row * 18, False)
    for column in range(9):
        slot(draw, 8 + column * 18, 143, False)
    return image


def silhouette(kind):
    big = Image.new("RGBA", (256, 256), (0, 0, 0, 0))
    draw = ImageDraw.Draw(big)
    ink = (150, 128, 88, 150)
    if kind == "ring":
        draw.ellipse((60, 84, 196, 220), outline=ink, width=22)
        draw.polygon([(128, 24), (168, 56), (128, 100), (88, 56)], fill=ink)
    else:
        draw.arc((48, -60, 208, 156), 8, 172, fill=ink, width=14)
        draw.polygon([(128, 138), (164, 178), (128, 234), (92, 178)], fill=ink)
    return big.resize((64, 64), Image.LANCZOS)


def write(path, data):
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def main():
    image = panel()
    height = H // ROWS
    providers = [{"type": "space", "advances": {"\uf801": -8, "\uf802": -1, "\uf803": -W, "\uf804": 11}}]
    for row in range(ROWS):
        name = f"accessories_{row}.png"
        image.crop((0, px(height * row), W * S, px(height * (row + 1)))).save(ASSETS / "textures/font" / name, optimize=True)
        # The title's baseline is 13 pixels below the top of the window.
        providers.append({"type": "bitmap", "file": f"hephaestus:font/{name}", "height": height, "ascent": 13 - height * row,
                          "chars": ["".join(chr(0xE000 + row * COLUMNS + column) for column in range(COLUMNS))]})
    write(ASSETS / "font/accessories.json", {"providers": providers})
    write(ASSETS / "font/accessories_title.json", {"providers": [
        {"type": "ttf", "file": "hephaestus_ui:body.ttf", "shift": [0, 0], "size": 12, "oversample": 4}]})
    for kind in ("ring", "necklace"):
        silhouette(kind).save(ASSETS / f"textures/item/accessory/{kind}_empty.png", optimize=True)
        write(ASSETS / f"items/accessory/{kind}_empty.json", {"model": {"type": "minecraft:model", "model": f"hephaestus:item/accessory/{kind}_empty"}})
        write(ASSETS / f"models/item/accessory/{kind}_empty.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"hephaestus:item/accessory/{kind}_empty"}})
    # The arrow of the menu pages, centred on a square.
    painted = Image.open(ARROW).convert("RGBA")
    arrow = Image.new("RGBA", (painted.width, painted.width))
    arrow.paste(painted, (0, (painted.width - painted.height) // 2))
    arrow = arrow.resize((64, 64), Image.LANCZOS)
    arrow.save(ASSETS / "textures/item/accessory/back.png", optimize=True)
    write(ASSETS / "items/accessory/back.json", {"model": {"type": "minecraft:model", "model": "hephaestus:item/accessory/back"}})
    write(ASSETS / "models/item/accessory/back.json", {"parent": "minecraft:item/generated", "textures": {"layer0": "hephaestus:item/accessory/back"}})
    if len(sys.argv) > 1:
        preview = image.convert("RGBA")
        for kind, places in (("necklace", (NECKLACE,)), ("ring", RINGS)):
            for x, y in places:
                preview.alpha_composite(silhouette(kind), (px(x), px(y)))
        preview.alpha_composite(arrow, (px(8), px(18)))
        preview.save(sys.argv[1])


main()
