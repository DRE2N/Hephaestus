"""Paints the item tooltips. Run from the Hephaestus folder: python tools/tooltip_art.py

Writes two looks for every rarity: a frayed sheet of ink with a coloured brush stroke behind the name, and a
single stroke for items that only have a name. Also writes the small icons of the tooltip text, the fonts and
the letter widths that ItemTooltip needs to wrap and align text. Uses the brushes of the Rhea menus, and every
result is seeded.
"""
import json
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFont

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "Rhea/theme"))
from brush import noise, stroke  # noqa: E402

ASSETS = Path("src/wardrobe/assets/hephaestus")
SPRITES = ASSETS / "textures/gui/sprites/tooltip"
TTF = Path("src/main/rhea/assets")
S, SIZE = 4, 100  # texels per GUI pixel, sprite size in GUI pixels. The text starts 12 pixels inside
INK = (13, 18, 20)
RARITIES = {
    "trash": (44, 50, 53), "common": (62, 75, 80), "uncommon": (44, 98, 54), "rare": (34, 78, 124),
    "epic": (88, 48, 126), "legendary": (150, 96, 22), "mythic": (166, 22, 24),
}
FONTS = {  # name: file, size, vertical shift
    "item_title": ("AlegreyaSans-Bold", 13, 0),
    "item_caps": ("AlegreyaSans-Bold", 8.5, 0),
    "item_body": ("AlegreyaSans-Medium", 10.5, .5),
}
OVERSAMPLE = 4
LETTERS = [chr(c) for c in range(0x20, 0x180) if chr(c).isprintable()] + list("–—‘’“”„•…×€")
DIVIDER_WIDTH = 110


def layer(height, box, mask):
    """Places a stroke on an empty sprite. The box is x, y in GUI pixels."""
    cover = np.zeros((height * S, SIZE * S), np.float32)
    x, y = (round(v * S) for v in box)
    cover[y:y + mask.shape[0], x:x + mask.shape[1]] = mask
    return cover


def brushed(rng, width, height, ends, dry=.3, bristle=2.6):
    return stroke(rng, round(width * S), round(height * S), bristle, dry, (ends[0] / width, ends[1] / width), min(.09, 1.2 / height))


def coloured(rng, cover, colour, glow):
    grain = noise(rng, *cover.shape, 3, cover.shape[1] * .5) - .5
    fine = noise(rng, *cover.shape, 2, cover.shape[1] * .15) - .5
    return np.array(colour, np.float32) / 255 * (1 + grain * glow + fine * glow * .5)[..., None], cover


def over(top, bottom):
    (rgb, a), (below, b) = top, bottom
    alpha = a + b * (1 - a)
    return (rgb * a[..., None] + below * (b * (1 - a))[..., None]) / np.maximum(alpha, 1e-3)[..., None], alpha


def save(name, part, picture, height, border):
    rgb, alpha = picture
    data = (np.clip(np.dstack([rgb, alpha]), 0, 1) * 255 + .5).astype(np.uint8)
    path = SPRITES / f"{name}_{part}.png"
    Image.fromarray(data, "RGBA").save(path, optimize=True)
    left, top, right, bottom = border
    meta = {"gui": {"scaling": {"type": "nine_slice", "width": SIZE, "height": height, "stretch_inner": True,
                                "border": {"left": left, "top": top, "right": right, "bottom": bottom}}}}
    path.with_name(path.name + ".mcmeta").write_text(json.dumps(meta, indent=2) + "\n")


def sheet(rng):
    """Ink laid down in wide overlapping strokes, so all four edges are uneven."""
    cover = np.zeros((SIZE * S, SIZE * S), np.float32)
    for y, height in ((5.5, 24), (22, 24), (39, 24), (56, 22), (71, 23.5)):
        left, right = rng.uniform(2.5, 5), rng.uniform(95, 98.5)
        cover = np.maximum(cover, layer(SIZE, (left, y), brushed(rng, right - left, height, (3.5, 6))))
    # Closed behind the text
    hairs = noise(rng, SIZE * S, 1, 3, 1)[:, :1] * 5 * S
    columns = np.arange(SIZE * S)[None, :]
    core = (columns >= 10 * S - hairs) & (columns < 88.5 * S + hairs)
    core[:9 * S] = core[-9 * S:] = False
    cover = np.maximum(cover, core)
    return coloured(rng, cover * .97, INK, .3)


def card(name, colour, seed):
    rng = np.random.default_rng(seed)
    border = (16, 24, 30, 14)
    save(f"item_{name}", "background", sheet(rng), SIZE, border)
    under = coloured(rng, layer(SIZE, (6, 8.4), brushed(rng, 90, 15, (3, 16))), tuple(v * .42 for v in colour), .16)
    band = coloured(rng, layer(SIZE, (5, 7), brushed(rng, 89.5, 15.2, (3, 17))), colour, .3)
    save(f"item_{name}", "frame", over(band, under), SIZE, border)


def plain(name, colour, seed):
    rng = np.random.default_rng(seed)
    height, border = 32, (16, 12, 24, 12)
    ink = coloured(rng, layer(height, (3, 6.6), brushed(rng, 95, 20, (4, 10))) * .97, INK, .3)
    paint = coloured(rng, layer(height, (4, 6), brushed(rng, 91, 18.4, (3, 9), .22)), tuple(v * .72 for v in colour), .3)
    save(f"item_{name}_plain", "background", ink, height, border)
    save(f"item_{name}_plain", "frame", paint, height, border)


def white(alpha):
    image = Image.new("RGBA", alpha.shape[::-1], (255, 255, 255, 0))
    image.putalpha(Image.fromarray((alpha.clip(0, 1) * 255).astype("uint8")))
    # The client measures a glyph by its last visible column
    image.putpixel((image.width - 1, image.height // 2), (255, 255, 255, max(1, image.getpixel((image.width - 1, image.height // 2))[3])))
    return image


def icons():
    """White glyphs that the text colour tints: a full socket, an empty socket and the divider."""
    rng = np.random.default_rng(8)
    side = 8 * S
    y, x = np.mgrid[0:side, 0:side] / S + .5 / S - 4
    gems = []
    for full in (True, False):
        edge = np.abs(x) + np.abs(y) + (noise(rng, side, side, 5, 9) - .5) * .6
        shape = np.clip((3.7 - edge) * 3, 0, 1)
        if full:
            shape *= .8 + .4 * noise(rng, side, side, 2, 14)
        else:
            shape *= np.clip((edge - 2.5) * 3, 0, 1)
        gems.append(shape)
    white(np.hstack(gems)).save(ASSETS / "textures/font/item_sockets.png", optimize=True)

    # Two texels per pixel, because the client drops glyphs wider than 256 texels
    line = np.zeros((10, DIVIDER_WIDTH * 2), np.float32)
    big = stroke(rng, DIVIDER_WIDTH * 8, 14, 2.2, .5, (.02, .3), .25)
    small = np.asarray(Image.fromarray(big).resize((DIVIDER_WIDTH * 2, 4), Image.BOX))
    line[3:7] = small * np.linspace(.85, .35, DIVIDER_WIDTH * 2)
    white(line).save(ASSETS / "textures/font/item_divider.png", optimize=True)

    steps = {chr(0xF900 + (1 << bit)): -(1 << bit) for bit in range(8)}
    steps |= {chr(0xFA00 + (1 << bit)): 1 << bit for bit in range(8)}
    write_font("item_icons", [
        {"type": "space", "advances": steps},
        {"type": "bitmap", "file": "hephaestus:font/item_sockets.png", "height": 8, "ascent": 7, "chars": ["\ue000\ue001"]},
        {"type": "bitmap", "file": "hephaestus:font/item_divider.png", "height": 5, "ascent": 5, "chars": ["\ue002"]},
    ])


def write_font(name, providers):
    (ASSETS / f"font/{name}.json").write_text(json.dumps({"providers": providers}, indent=2) + "\n")


def fonts():
    widths = {}
    for name, (file, size, shift) in FONTS.items():
        write_font(name, [
            {"type": "ttf", "file": f"hephaestus:{file.lower()}.ttf", "shift": [0, shift], "size": size, "oversample": OVERSAMPLE},
            {"type": "reference", "id": "minecraft:default"},
        ])
        font = ImageFont.truetype(str(TTF / f"{file}.ttf"), size * OVERSAMPLE)
        widths[name] = {letter: round(font.getlength(letter) / OVERSAMPLE, 2) for letter in LETTERS}
    Path("src/main/resources/tooltip-widths.json").write_text(
        json.dumps(widths, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")


if __name__ == "__main__":
    SPRITES.mkdir(parents=True, exist_ok=True)
    for index, (rarity, tint) in enumerate(RARITIES.items()):
        card(rarity, tint, 300 + index)
        plain(rarity, tint, 400 + index)
    icons()
    fonts()
