"""Paints the auction house and shop menus. Run from the Hephaestus folder: python tools/menu_art.py [preview.png]

The menus are 6 row chests whose title draws a painted panel over the vanilla one. MenuStyle places the
glyphs. The bank in the ErethonSkills repository uses save_panel and save_icon too.
"""
import json
import sys
from pathlib import Path

from PIL import Image, ImageDraw

import crafting_art as art

ASSETS = Path("src/wardrobe/assets/hephaestus")
ICONS = ("browse", "sell", "orders", "collection", "filter", "swap", "coin", "confirm")
STEPS = ("step", "step_done", "step_off")
SELLING, WANTED = 1.18, .92


def finish(image):
    art.player_slots(image)
    return image.convert("RGB")


def start():
    image = art.backdrop()
    art.header(image)
    art.key(image, *art.at(0, 0))
    return image


def market():
    image = start()
    for column in (2, 3, 4, 5, 7, 8):
        art.key(image, *art.at(column, 0))
    art.rows(image, art.at(0, 1)[1], 4, SELLING)
    art.key(image, *art.at(4, 5))
    return finish(image)


def gear():
    image = start()
    for column in (2, 3, 4, 5, 7):
        art.key(image, *art.at(column, 0))
    art.rows(image, art.at(0, 1)[1], 4, SELLING)
    for column in (1, 2, 3, 4, 5, 6):
        art.key(image, *art.at(column, 5))
    return finish(image)


def shop():
    image = start()
    art.rows(image, art.at(0, 1)[1], 4, SELLING)
    art.key(image, *art.at(4, 5))
    return finish(image)


def offers():
    image = start()
    art.result_slot(image, *art.at(4, 0))
    art.rows(image, art.at(0, 1)[1], 2, SELLING)
    art.rows(image, art.at(0, 3)[1], 2, WANTED)
    y = art.at(0, 3)[1] - 1
    art.dry_line(image, art.segment((9, y), (167, y)), 1.6, (176, 60, 52), 220)
    for column in (2, 6):
        art.key(image, *art.at(column, 5), True)
    return finish(image)


def trade():
    image = start()
    x, y = art.at(4, 1)
    art.ember_wash(image, x + 8, y + 10, 62, 26, 220)
    art.result_slot(image, x, y)
    for first in (1, 5):
        left, y = art.at(first, 3)
        for column in (first, first + 2):
            art.key(image, *art.at(column, 3))
        art.cell(image, left + 18, y, .9)
    art.key(image, *art.at(4, 5), True)
    return finish(image)


def arrow(image, x, y):
    mask = Image.new("L", image.size, 0)
    points = ((4, 2.5), (6.4, 2.5), (11.5, 8), (6.4, 13.5), (4, 13.5), (7.6, 8))
    ImageDraw.Draw(mask).polygon([(art.px(x + dx), art.px(y + dy)) for dx, dy in points], fill=255)
    image.paste(art.bristles(image.size, art.CREAM), (0, 0), art.rough(mask, .3))


def reinforcing():
    image = start()
    y = art.at(0, 1)[1] + 8
    art.dry_line(image, art.segment((22, y), (154, y)), 1.6, (150, 166, 172), 190)
    art.ember_wash(image, 88, art.at(0, 3)[1] + 8, 78, 26, 220)
    art.result_slot(image, *art.at(1, 3))
    arrow(image, *art.at(2, 3))
    art.cell(image, *art.at(3, 3), .9)
    art.cell(image, *art.at(5, 3), .9)
    art.key(image, *art.at(7, 3), True)
    art.key(image, *art.at(4, 5))
    return finish(image)


def orb_work():
    image = start()
    left, middle = art.at(1, 3)
    art.ember_wash(image, 88, middle + 8, 78, 32, 220)
    for row in (2, 4):
        x, y = art.at(3, row)
        art.dry_line(image, art.segment((left + 20, middle + 8), (x - 2, y + 8)), 1.4, (150, 166, 172), 190)
        art.cell(image, x, y, .9)
        arrow(image, *art.at(4, row))
        art.cell(image, *art.at(5, row), .9)
        art.key(image, *art.at(7, row), True)
    art.result_slot(image, left, middle)
    art.key(image, *art.at(4, 5))
    return finish(image)


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def save_panel(assets, namespace, name, image, marker=None):
    """Cuts a panel into tiles and writes the font that puts them together."""
    height = art.H // art.ROWS
    # U+F900 + n moves n pixels left, U+FA00 + n moves n pixels right.
    providers = [{"type": "space", "advances": {
        chr(base + (1 << bit)): sign * (1 << bit) for bit in range(8) for base, sign in ((0xF900, -1), (0xFA00, 1))}}]
    folder = assets / "textures/font"
    folder.mkdir(parents=True, exist_ok=True)
    for row in range(art.ROWS):
        file = f"{name}_{row}.png"
        image.crop((0, art.px(height * row), art.W * art.S, art.px(height * (row + 1)))).save(folder / file, optimize=True)
        # The title's baseline is 13 pixels below the top of the window.
        providers.append({"type": "bitmap", "file": f"{namespace}:font/{file}", "height": height, "ascent": 13 - height * row,
                          "chars": ["".join(chr(0xE000 + row * art.COLUMNS + column) for column in range(art.COLUMNS))]})
    if marker:
        marker.save(folder / f"{name}_selected.png", optimize=True)
        providers.append({"type": "bitmap", "file": f"{namespace}:font/{name}_selected.png", "height": 22,
                          "ascent": 13 - (art.at(0, 0)[1] - 3), "chars": [chr(0xE100)]})
    write(assets / f"font/{name}.json", {"providers": providers})


def save_icon(assets, namespace, path, image):
    texture = assets / f"textures/item/{path}.png"
    texture.parent.mkdir(parents=True, exist_ok=True)
    image.save(texture, optimize=True)
    write(assets / f"items/{path}.json", {"model": {"type": "minecraft:model", "model": f"{namespace}:item/{path}"}})
    write(assets / f"models/item/{path}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"{namespace}:item/{path}"}})


def main():
    marker = art.marker()
    panels = {"market": market(), "shop": shop(), "offers": offers(), "trade": trade()}
    for name, image in panels.items():
        save_panel(ASSETS, "hephaestus", name, image, marker if name == "market" else None)
    icons = {name: art.icon(name) for name in ICONS}
    for name, image in icons.items():
        save_icon(ASSETS, "hephaestus", f"menu/{name}", image)
    # Painted last, so that the other pictures keep their random strokes
    benches = {"reinforcing": reinforcing(), "orb_work": orb_work()}
    for name, image in benches.items():
        save_panel(ASSETS, "hephaestus", name, image)
    panels |= benches
    panels["gear"] = gear()
    save_panel(ASSETS, "hephaestus", "gear", panels["gear"], marker)
    for name in STEPS:
        icons[name] = art.icon(name)
        save_icon(ASSETS, "hephaestus", f"menu/{name}", icons[name])
    if len(sys.argv) > 1:
        def item(path):
            return Image.open(ASSETS / f"textures/item/{path}.png").convert("RGBA")

        back = item("accessory/back")
        minus, plus, stack = item("crafting/minus"), item("crafting/plus"), item("crafting/quantity")
        placed = {
            "market": {(2, 0): icons["browse"], (3, 0): icons["sell"], (4, 0): icons["orders"], (5, 0): icons["collection"],
                       (8, 0): icons["filter"], (0, 5): item("crafting/previous"), (4, 5): item("crafting/unknown"), (8, 5): item("crafting/next")},
            "gear": {(2, 0): icons["browse"], (3, 0): icons["sell"], (4, 0): icons["orders"], (5, 0): icons["collection"], (7, 0): icons["swap"],
                     (1, 5): icons["filter"], (2, 5): icons["step"], (3, 5): icons["filter"], (4, 5): item("crafting/unknown"),
                     (5, 5): icons["coin"], (6, 5): icons["orders"]},
            "shop": {(4, 5): icons["coin"]},
            "offers": {(2, 5): icons["orders"], (6, 5): icons["sell"], (0, 3): icons["coin"], (1, 3): icons["coin"]},
            "trade": {(1, 3): minus, (2, 3): stack, (3, 3): plus, (5, 3): minus, (6, 3): icons["coin"], (7, 3): plus, (4, 5): icons["confirm"]},
            "reinforcing": {(2, 1): icons["step_done"], (3, 1): icons["step_done"], (4, 1): icons["step"], (5, 1): icons["step_off"],
                            (6, 1): icons["step_off"], (7, 3): item("crafting/craft"), (4, 5): item("crafting/unknown")},
            "orb_work": {(7, 2): icons["confirm"], (7, 4): icons["swap"], (5, 4): item("crafting/unknown"), (4, 5): item("crafting/unknown")},
        }
        sheet = Image.new("RGBA", ((art.W * art.S + 20) * len(panels), art.H * art.S))
        for index, (name, image) in enumerate(panels.items()):
            preview = image.convert("RGBA")
            if name in ("market", "gear"):
                x, y = art.at(2, 0)
                preview.alpha_composite(marker, (art.px(x - 3), art.px(y - 3)))
            for cell, icon in {(0, 0): back, **placed[name]}.items():
                preview.alpha_composite(icon, tuple(map(art.px, art.at(*cell))))
            sheet.paste(preview, (index * (art.W * art.S + 20), 0))
        sheet.save(sys.argv[1])


if __name__ == "__main__":
    main()
