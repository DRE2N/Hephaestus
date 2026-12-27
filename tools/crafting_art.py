"""Paints the crafting station and recipe discovery menus. Run from the Hephaestus folder: python tools/crafting_art.py [preview folder]

Both menus are 6 row chests whose title draws a painted panel over the vanilla one. The client drops
glyphs wider than 256 texels, so the panels are cut into tiles. CraftingMenuStyle places the glyphs.
The forge shown while crafting is made of items that are drawn larger than their slot.
Everything uses the brush strokes and colours of the Rhea menus.
"""
import json
import math
import random
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter

S = 4  # texels per GUI pixel
W, H = 176, 222
COLUMNS, ROWS = 4, 6
ASSETS = Path("src/wardrobe/assets/hephaestus")
RHEA = Path(__file__).resolve().parent.parent / "src/main/rhea/assets"
# The client writes "Inventory" in this colour below the slots. A stroke in the same colour hides it.
LABEL = (0x40, 0x40, 0x40)
INK = (12, 17, 20)
CREAM, SLATE, RED = (241, 236, 226), (72, 86, 92), (176, 26, 28)
BAR = (117, 111, 50, 10)  # x, y, width, height of the progress stroke
random.seed(4)
np.random.seed(4)


def px(value):
    return round(value * S)


def at(column, row):
    return 8 + column * 18, 18 + row * 18


# Brush tools

def noise(size, cell):
    """Smooth noise from -1 to 1; cell is the size of one grain in texels."""
    small = np.random.rand(max(2, size[1] // cell[1]), max(2, size[0] // cell[0]))
    return np.asarray(Image.fromarray((small * 255).astype("uint8")).resize(size, Image.BICUBIC), dtype=float) / 127.5 - 1


def stroke(image, name, box, opacity=1.0, tone=1.0, tint=None, flip=False):
    """One of the brush strokes of the Rhea menus."""
    x, y, w, h = box
    paint = Image.open(RHEA / f"{name}.png").convert("RGBA").resize((px(w), px(h)), Image.LANCZOS)
    if flip:
        paint = paint.transpose(Image.ROTATE_180)
    data = np.asarray(paint, dtype=float).copy()
    if tint:
        grey = data[..., :3].mean(axis=2, keepdims=True)
        data[..., :3] = np.array(tint) * grey / max(1, np.average(grey[..., 0], weights=data[..., 3] + .01))
    data[..., :3] = np.clip(data[..., :3] * tone, 0, 255)
    data[..., 3] *= opacity
    layer = Image.new("RGBA", image.size, (0, 0, 0, 0))
    layer.paste(Image.fromarray(data.astype("uint8")), (px(x), px(y)))
    image.alpha_composite(layer)


def solid_box(alpha):
    """Left, top, right and bottom of the paint without its frayed ends, from 0 to 1."""
    data = np.asarray(alpha, dtype=float) / 255
    columns, lines = np.flatnonzero(data.mean(axis=0) > .7), np.flatnonzero(data.mean(axis=1) > .7)
    return columns[0] / data.shape[1], lines[0] / data.shape[0], (columns[-1] + 1) / data.shape[1], (lines[-1] + 1) / data.shape[0]


def patch(image, name, centre, size, **options):
    """A stroke whose solid paint has the given size and lies exactly around the centre."""
    left, top, right, bottom = solid_box(Image.open(RHEA / f"{name}.png").convert("RGBA").getchannel("A"))
    if options.get("flip"):
        left, right, top, bottom = 1 - right, 1 - left, 1 - bottom, 1 - top
    w, h = size[0] / (right - left), size[1] / (bottom - top)
    stroke(image, name, (centre[0] - size[0] / 2 - left * w, centre[1] - size[1] / 2 - top * h, w, h), **options)


def rough(mask, amount=.55, cell=(9, 5)):
    """Frays the edge of a mask like bristles."""
    size = mask.size
    soft = np.asarray(mask.filter(ImageFilter.GaussianBlur(3.2)), dtype=float) / 255
    edge = soft + (noise(size, cell) * .6 + noise(size, (22, 2)) * .4) * amount * .5
    return Image.fromarray((np.clip((edge - .5) * 5 + .5, 0, 1) * 255).astype("uint8"))


def bristles(size, colour, strength=.13):
    """A flat colour with horizontal brush marks."""
    marks = 1 + (noise(size, (60, 3)) * .7 + noise(size, (24, 2)) * .3) * strength * 2
    return Image.fromarray(np.clip(np.array(colour)[None, None, :] * marks[..., None], 0, 255).astype("uint8"))


def dry_line(image, points, width, colour, strength):
    """A line drawn with a dry brush: a few loose bristles that skip."""
    layer = Image.new("RGBA", image.size, colour + (0,))
    draw = ImageDraw.Draw(layer)
    lanes = max(2, round(width * S / 3))
    for lane in range(lanes):
        side = (lane / (lanes - 1) - .5) * width * S
        run, visible = 0, True
        for a, b in zip(points, points[1:]):
            if run <= 0:
                visible = random.random() < .8
                run = random.randint(4, 14)
            run -= 1
            if visible:
                length = math.dist(a, b) or 1
                nx, ny = -(b[1] - a[1]) / length * side, (b[0] - a[0]) / length * side
                draw.line((px(a[0]) + nx, px(a[1]) + ny, px(b[0]) + nx, px(b[1]) + ny),
                          fill=colour + (int(strength * random.uniform(.6, 1)),), width=random.choice((2, 3, 4)))
    image.alpha_composite(layer.filter(ImageFilter.GaussianBlur(.6)))


def segment(a, b, steps=60, wobble=.25):
    return [(a[0] + (b[0] - a[0]) * i / steps + random.uniform(-wobble, wobble) * .4,
             a[1] + (b[1] - a[1]) * i / steps + random.uniform(-wobble, wobble) * .4) for i in range(steps + 1)]


def circle(cx, cy, radius, steps=170):
    return [(cx + math.cos(math.tau * i / steps) * radius, cy + math.sin(math.tau * i / steps) * radius) for i in range(steps + 1)]


class Painter:
    """Repaints pictures with brush strokes. The strokes stay in place, so frames of an animation do not flicker."""

    def __init__(self, size, seed, detail=1.0):
        rng = random.Random(seed)
        self.layers = []
        for count, length, width, blur in ((.004, 46, 13, 7), (.014, 26, 7, 3), (.05, 13, 3.4, 1.2)):
            strokes = [(rng.uniform(0, size[0]), rng.uniform(0, size[1]), length * rng.uniform(.6, 1.3), width * rng.uniform(.7, 1.2),
                        rng.uniform(-.35, .35), rng.uniform(.88, 1.14)) for _ in range(int(size[0] * size[1] * count * detail))]
            self.layers.append((strokes, blur))

    def paint(self, picture):
        result = picture.filter(ImageFilter.GaussianBlur(6))
        draw = ImageDraw.Draw(result)
        width, height = picture.size
        for index, (strokes, blur) in enumerate(self.layers):
            soft = picture.filter(ImageFilter.GaussianBlur(blur))
            colours = np.asarray(soft)
            grey = np.asarray(soft.convert("L").filter(ImageFilter.GaussianBlur(blur)), dtype=float)
            gy, gx = np.gradient(grey)
            for x, y, length, thick, turn, tone in strokes:
                ix, iy = min(width - 1, int(x)), min(height - 1, int(y))
                dx, dy = gx[iy, ix], gy[iy, ix]
                slope = math.hypot(dx, dy)
                if index == 2 and slope < .5:
                    continue
                # Strokes follow the shapes; empty areas are brushed sideways.
                angle = (math.atan2(dy, dx) + math.pi / 2 if slope > .35 else 0) + turn
                colour = colours[iy, ix]
                cos, sin = math.cos(angle), math.sin(angle)
                for lane, shade in ((-.33, .9), (0, 1), (.33, 1.1)):
                    ox, oy = x - sin * lane * thick, y + cos * lane * thick
                    fill = tuple(int(min(255, max(0, c * tone * shade))) for c in colour)
                    draw.line((ox - cos * length / 2, oy - sin * length / 2, ox + cos * length / 2, oy + sin * length / 2),
                              fill=fill, width=max(1, round(thick / 2.4)))
        return result


# Panels

def backdrop():
    """The dark brushed ground of the Rhea menus with a frayed edge."""
    paint = Image.open(RHEA / "paint-backdrop.png").convert("RGB")
    ground = paint.crop((40, 420, 40 + W * S, 420 + 460)).resize((W * S, H * S), Image.LANCZOS)
    ground = ground.point(lambda v: min(255, int(v * 1.3 + 4)))
    mask = Image.new("L", ground.size, 0)
    ImageDraw.Draw(mask).rectangle((px(1.6), px(1.6), px(W - 1.6), px(H - 1.6)), fill=255)
    image = Image.new("RGB", ground.size, (4, 7, 8))
    image.paste(ground, (0, 0), rough(mask, 1.1, (14, 6)))
    return image.convert("RGBA")


def cell(image, x, y, opacity=.62):
    patch(image, "paint-button-small", (x + 8, y + 8), (16.4, 16.4), opacity=opacity, tint=(15, 21, 24), flip=(x + y) % 4 > 1)


def rows(image, y, count, tone):
    for row in range(count):
        stroke(image, f"paint-row-{row % 2 + 1}", (5.5, y + row * 18 - 1.4, W - 9, 18.6), tone=tone)
        for column in range(9):
            cell(image, 8 + column * 18, y + row * 18)


def key(image, x, y, accent=False):
    if accent:
        patch(image, "paint-button", (x + 8, y + 8), (24, 18))
    else:
        patch(image, "paint-button-small", (x + 8, y + 8), (17.4, 17), tone=1.05)


def result_slot(image, x, y):
    """Cream stroke that marks where the finished piece lies."""
    patch(image, "paint-button-small", (x + 8, y + 8), (21.6, 21.2), tint=(205, 194, 172), flip=True)
    patch(image, "paint-button-small", (x + 8, y + 8), (17.2, 17), tint=(20, 27, 31))


def player_slots(image):
    rows(image, 139, 3, .74)
    rows(image, 197, 1, .74)
    draw = ImageDraw.Draw(image)
    # Frayed stroke behind the client's own label
    for row in range(px(126.8), px(137)):
        left, right = px(6) + random.randint(0, 5), px(70) - random.randint(0, 26)
        draw.line((left, row, right, row), fill=LABEL)


def header(image):
    stroke(image, "paint-row-2", (5, 2.8, W - 9, 13), tint=(30, 39, 44))


def ember_wash(image, cx, cy, rx, ry, strength):
    """Loose red strokes that fade outwards."""
    layer = Image.new("RGBA", image.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    for _ in range(420):
        angle, distance = random.uniform(0, math.tau), abs(random.gauss(0, .48))
        if distance > 1:
            continue
        x, y = cx + math.cos(angle) * rx * distance, cy + math.sin(angle) * ry * distance
        length = random.uniform(5, 15)
        colour = random.choice(((120, 28, 28), (92, 26, 30), (142, 52, 34), (70, 34, 42)))
        draw.line((px(x - length / 2), px(y), px(x + length / 2), px(y + random.uniform(-.6, .6))),
                  fill=colour + (int(strength * (1 - distance)),), width=random.randint(3, 9))
    image.alpha_composite(layer.filter(ImageFilter.GaussianBlur(.8)))


def crafting():
    image = backdrop()
    header(image)
    rows(image, 18, 4, 1.18)
    y = at(0, 4)[1]
    ember_wash(image, 88, y + 12, 46, 18, 210)
    for x in (8, 44):
        key(image, x, y)
    cell(image, 26, y, .9)
    key(image, 80, y, True)
    result_slot(image, 116, y)
    arrow = Image.new("L", image.size, 0)
    ImageDraw.Draw(arrow).polygon([(px(x), px(y + dy)) for x, dy in ((104, 2.5), (106.4, 2.5), (111.5, 8), (106.4, 13.5), (104, 13.5), (107.6, 8))], fill=255)
    image.paste(bristles(image.size, CREAM), (0, 0), rough(arrow, .3))
    y = at(0, 5)[1]
    for x in (8, 62, 98):
        key(image, x, y)
    x, y, w, h = BAR
    stroke(image, "paint-button", (x - 1, y - .8, w + 3, h + 1.8), tint=(16, 22, 25))
    player_slots(image)
    return image.convert("RGB")


CENTRE = (88, 62)
INGREDIENTS = ((4, 0), (2, 1), (6, 1), (3, 4), (5, 4))


def discovery():
    image = backdrop()
    header(image)
    cx, cy = CENTRE
    ember_wash(image, cx, cy, 62, 44, 235)
    pale = (150, 166, 172)
    dry_line(image, circle(cx, cy, 43), 2.6, SLATE, 235)
    dry_line(image, circle(cx, cy, 38.5), .9, pale, 150)
    dry_line(image, circle(cx, cy, 17.5), 1.6, SLATE, 220)
    for i in range(30):
        angle = math.tau * i / 30
        a, b = [(cx + math.cos(angle) * r, cy + math.sin(angle) * r) for r in ((33.5 if i % 5 == 0 else 35.5), 38)]
        dry_line(image, segment(a, b, 8), 1, pale, 170)
    points = [(at(c, r)[0] + 8, at(c, r)[1] + 8) for c, r in INGREDIENTS]
    for point in points:
        dry_line(image, segment(point, CENTRE), 2, pale, 170)
    # Notes in the margins
    for x0, x1, top in ((10, 36, 24), (140, 166, 24), (10, 34, 78), (142, 166, 78)):
        for line in range(5):
            x, y = x0, top + line * 4.4
            end = x1 - random.uniform(0, 9)
            while x < end:
                length = random.uniform(2, 5)
                dry_line(image, segment((x, y), (min(end, x + length), y), 6, 1.6), .7, pale, 120)
                x += length + 1.5
    for c, r in INGREDIENTS:
        x, y = at(c, r)
        for radius, colour in ((13, (92, 108, 114)), (10.8, (18, 25, 29))):
            mask = Image.new("L", image.size, 0)
            ImageDraw.Draw(mask).ellipse((px(x + 8 - radius), px(y + 8 - radius), px(x + 8 + radius), px(y + 8 + radius)), fill=255)
            image.paste(bristles(image.size, colour), (0, 0), rough(mask, .9))
    result_slot(image, *at(4, 2))
    y = at(0, 5)[1]
    key(image, 8, y)
    key(image, 80, y, True)
    key(image, 152, y)
    player_slots(image)
    return image.convert("RGB")


# Icons

def icon(name):
    """16x16 item icon, painted at 256 and scaled to 64."""
    if name == "billet":
        return billet()
    kind = name.removesuffix("_off")
    colour = (104, 116, 120) if name.endswith("_off") else CREAM
    mask = Image.new("L", (256, 256), 0)
    draw = ImageDraw.Draw(mask)

    def shape(points):
        draw.polygon(points, fill=255)

    if kind == "minus":
        shape([(44, 106), (212, 100), (208, 150), (48, 156)])
    elif kind == "plus":
        shape([(46, 106), (212, 100), (208, 150), (48, 154)])
        shape([(104, 44), (152, 48), (150, 212), (102, 208)])
    elif kind in ("previous", "next"):
        points = [(40, 128), (138, 40), (134, 98), (216, 100), (214, 156), (134, 158), (138, 216)]
        shape(points if kind == "previous" else [(256 - x, y) for x, y in points])
    elif kind == "clear":
        draw.line((58, 58, 200, 196), fill=255, width=42)
        draw.line((198, 56, 58, 200), fill=255, width=42)
    elif kind == "craft":
        draw.line((52, 208, 150, 108), fill=255, width=30)
        shape([(84, 76), (126, 32), (226, 128), (184, 172)])
    elif kind == "station":
        shape([(24, 78), (90, 66), (230, 66), (228, 108), (168, 126), (158, 156), (196, 190), (196, 214), (68, 214), (70, 190), (106, 156), (98, 126)])
    elif kind == "quantity":
        for offset in (0, 48, 96):
            shape([(48, 178 - offset), (128, 142 - offset), (208, 178 - offset), (128, 214 - offset)])
            if offset < 96:
                draw.line([(48, 160 - offset), (128, 196 - offset), (208, 160 - offset)], fill=0, width=14)
    elif kind in ("research", "discover"):  # flask
        draw.line([(104, 42), (106, 108), (50, 206), (206, 206), (150, 108), (152, 42)], fill=255, width=24, joint="curve")
        draw.line((84, 42, 172, 42), fill=255, width=22)
        shape([(88, 152), (168, 152), (198, 204), (58, 204)])
    elif kind == "browse":  # magnifying glass
        draw.ellipse((40, 40, 168, 168), outline=255, width=30)
        draw.line((150, 150, 212, 212), fill=255, width=36)
    elif kind == "coin":
        draw.ellipse((38, 38, 218, 218), fill=255)
        draw.ellipse((66, 66, 190, 190), outline=0, width=12)
        shape([(128, 88), (160, 128), (128, 168), (96, 128)])
        draw.polygon([(128, 88), (160, 128), (128, 168), (96, 128)], fill=0)
    elif kind == "sell":  # price tag
        shape([(40, 48), (136, 44), (218, 128), (132, 214), (42, 136)])
        draw.ellipse((68, 72, 104, 108), fill=0)
    elif kind == "orders":  # written page
        shape([(56, 34), (204, 38), (200, 222), (52, 218)])
        for y in (76, 114, 152):
            draw.line((82, y, 174, y + 2), fill=0, width=16)
    elif kind == "collection":  # chest
        shape([(36, 110), (54, 58), (202, 58), (220, 110)])
        shape([(36, 124), (220, 124), (214, 206), (42, 206)])
        draw.rectangle((112, 98, 144, 150), fill=0)
        draw.rectangle((120, 106, 136, 142), fill=255)
    elif kind == "filter":  # funnel
        shape([(36, 48), (220, 48), (150, 134), (148, 216), (108, 194), (106, 134)])
    elif kind == "swap":
        shape([(40, 92), (150, 88), (150, 48), (220, 104), (150, 152), (150, 120), (40, 122)])
        shape([(216, 176), (106, 180), (106, 216), (36, 168), (106, 116), (106, 148), (216, 146)])
    elif kind == "confirm":
        draw.line([(46, 136), (106, 194), (212, 64)], fill=255, width=40, joint="curve")
    elif kind.startswith("step"):  # rivet of the reinforcing track
        colour = {"step": CREAM, "step_done": (206, 160, 84)}.get(name, colour)
        shape([(128, 40), (216, 128), (128, 216), (40, 128)])
        if name != "step_done":
            draw.polygon([(128, 84), (172, 128), (128, 172), (84, 128)], fill=0)
    elif kind == "unknown":
        colour = (170, 164, 150)
        draw.arc((74, 34, 182, 142), 165, 85, fill=255, width=32)
        draw.line((134, 132, 128, 172), fill=255, width=32)
        draw.ellipse((108, 190, 148, 228), fill=255)
    left, top, right, bottom = mask.getbbox()
    mask = ImageChops.offset(mask, 128 - (left + right) // 2, 128 - (top + bottom) // 2)
    image = bristles((256, 256), colour, .09).convert("RGBA")
    image.putalpha(rough(mask, .75, (12, 8)))
    shadow = Image.new("RGBA", image.size, (6, 9, 11, 0))
    shadow.putalpha(ImageChops.offset(image.getchannel("A"), 7, 9).filter(ImageFilter.GaussianBlur(3)).point(lambda v: v * 150 // 255))
    return Image.alpha_composite(shadow, image).resize((64, 64), Image.LANCZOS)


ICONS = ("minus", "plus", "quantity", "previous", "previous_off", "next", "next_off", "craft", "craft_off", "research", "station", "discover",
         "clear", "unknown", "billet")


def marker():
    """Red stroke with a cream rim behind the selected recipe, 22x22 GUI pixels."""
    image = Image.new("RGBA", (22 * S, 22 * S), (0, 0, 0, 0))
    patch(image, "paint-button-small", (11, 11), (20, 20), tint=(214, 204, 184))
    patch(image, "paint-button-small", (11, 11), (16.6, 16.6), tint=RED)
    # The client measures a glyph up to its last visible column.
    image.putpixel((22 * S - 1, 0), CREAM + (26,))
    return image


# The forge

FORGE = (4, 17, 168, 72)  # the painting covers the recipe rows
STRIKE = (28, 0, 112, 72)  # part of the painting the hammer and sparks need
ITEM_SCALE = 3.6  # GUI pixels per model unit
STRIKE_FRAMES, HIT_FRAME, FINISH_FRAMES, HEAT_STEPS = 8, 5, 7, 24
SCENE_FRAMES = 8
ANVIL_X = 84  # the finished piece lies in the middle slot


def light(image, points, blur):
    layer = Image.new("RGB", image.size)
    draw = ImageDraw.Draw(layer)
    for x, y, rx, ry, colour in points:
        draw.ellipse((px(x - rx), px(y - ry), px(x + rx), px(y + ry)), fill=colour)
    return ImageChops.screen(image, layer.filter(ImageFilter.GaussianBlur(px(blur))))


def forge_base():
    """Smithy with tools on the wall and the hearth at the right."""
    w, h = FORGE[2:]
    image = Image.new("RGB", (w * S, h * S), (27, 36, 44))
    draw = ImageDraw.Draw(image)
    for _ in range(420):
        x, y, tone = random.uniform(0, w), random.uniform(0, h), random.choice(((38, 48, 62), (24, 33, 40), (48, 56, 74), (44, 38, 46), (30, 42, 50)))
        draw.rectangle((px(x), px(y), px(x + random.uniform(5, 14)), px(y + random.uniform(2, 5))), fill=tone)
    draw.rectangle((0, px(62), w * S, h * S), fill=(30, 28, 32))
    # Tools on a rail
    draw.rectangle((px(12), px(14), px(60), px(16.5)), fill=(92, 72, 70))
    steel, wood = (92, 104, 124), (98, 70, 66)
    draw.rectangle((px(17), px(16), px(18.8), px(44)), fill=wood)
    draw.rectangle((px(12.5), px(17), px(23.5), px(23.5)), fill=steel)
    for side in (-1, 1):  # tongs
        draw.line([(px(32 + side), px(17)), (px(32 + side * 3.4), px(27)), (px(32 - side * 1.6), px(36)), (px(32 - side * 3), px(47))], fill=steel, width=px(1.5))
    draw.rectangle((px(43), px(17), px(44.8), px(40)), fill=wood)
    draw.polygon([(px(40), px(38)), (px(48), px(38)), (px(49), px(46)), (px(39), px(46))], fill=steel)
    draw.rectangle((px(54), px(17), px(55.6), px(48)), fill=steel)
    # Hearth
    cx = 139
    draw.pieslice((px(cx - 24), px(7), px(cx + 24), px(59)), 180, 360, fill=(70, 74, 88))
    draw.rectangle((px(cx - 24), px(33), px(cx + 24), px(65)), fill=(70, 74, 88))
    draw.pieslice((px(cx - 17), px(14), px(cx + 17), px(54)), 180, 360, fill=(26, 12, 14))
    draw.rectangle((px(cx - 17), px(34), px(cx + 17), px(63)), fill=(26, 12, 14))
    return image


def flame(draw, cx, base, width, height, phase, colour):
    left, right = [], []
    for i in range(13):
        t = i / 12
        sway = math.sin(phase + t * 4.2) * 2.8 * t
        half = width * (1 - t) ** .75 * (1 + .2 * math.sin(phase + t * 7))
        left.append((px(cx + sway - half), px(base - height * t)))
        right.append((px(cx + sway + half), px(base - height * t)))
    draw.polygon(left + right[::-1], fill=colour)


def anvil(draw):
    def points(*pairs):
        return [(px(ANVIL_X + x), px(y)) for x, y in pairs]
    draw.polygon(points((-26, 51), (-14, 48.5), (28, 48.5), (28, 55), (16, 58), (11, 62), (17, 66), (20, 70.5), (-18, 70.5), (-15, 66), (-9, 62), (-12, 58), (-21, 55)),
                 fill=(98, 106, 126))
    draw.polygon(points((-12, 58), (16, 58), (11, 62), (-9, 62)), fill=(60, 64, 82))
    draw.polygon(points((-24, 50.8), (-14, 48.6), (27.5, 48.6), (27.5, 51.4), (-14, 51.8)), fill=(224, 218, 212))
    draw.polygon(points((16, 52), (28, 52), (28, 55), (16, 58)), fill=(150, 78, 52))
    draw.polygon(points((-14, 67), (15, 67), (18, 70), (-17, 70)), fill=(132, 138, 154))


def frayed(size, inset):
    """Mask with the torn sides of a brushed area."""
    mask = Image.new("L", size, 0)
    draw = ImageDraw.Draw(mask)
    y = 0
    while y < size[1]:
        band = random.randint(3, 11)
        if px(inset * .35) <= y <= size[1] - px(inset * .35) - band:
            draw.rectangle((random.randint(1, px(inset)), y, size[0] - random.randint(1, px(inset)), y + band), fill=255)
        y += band
    return rough(mask, .5)


def forge_scene():
    """Frames of the painting, stacked for the client's texture animation. Every motion repeats after the last frame."""
    w, h = FORGE[2:]
    base = forge_base()
    painter = Painter(base.size, 9)
    mask = frayed(base.size, 5)
    cx = 139
    embers = [(cx + random.uniform(-13, 13), random.random(), random.uniform(-26, 3)) for _ in range(15)]
    frames = Image.new("RGBA", (w * S, h * S * SCENE_FRAMES))
    for frame_index in range(SCENE_FRAMES):
        turn = math.tau * frame_index / SCENE_FRAMES
        image = base.copy()
        draw = ImageDraw.Draw(image)
        for dx, width, height, shift in ((-9, 7, 25, 0), (9, 7, 23, 2), (0, 10, 36, 4)):
            flame(draw, cx + dx, 63, width, height + 4 * math.sin(turn + shift), turn + shift, (172, 30, 26))
        for dx, width, height, shift in ((-6, 5, 16, 1), (7, 5, 15, 3), (0, 7, 25, 5)):
            flame(draw, cx + dx, 63, width, height + 3 * math.sin(turn + shift), turn + shift, (226, 104, 38))
        flame(draw, cx, 63, 5, 15 + 2 * math.sin(turn), turn, (252, 224, 164))
        pulse = 1 + .13 * math.sin(turn)
        image = light(image, [(cx, 50, 34, 28, tuple(int(v * pulse) for v in (92, 30, 16)))], 9)
        anvil(ImageDraw.Draw(image))
        image = light(image, [(ANVIL_X, 48, 16, 6, tuple(int(v * pulse) for v in (130, 44, 18)))], 5)
        image = painter.paint(image)
        draw = ImageDraw.Draw(image)
        for x, start, drift in embers:
            t = (start + frame_index / SCENE_FRAMES) % 1
            y, size = 46 - 42 * t, 1.5 * (1 - t) + .4
            ex = x + drift * t + math.sin(t * 9) * 1.5
            colour = tuple(int(a + (b - a) * t) for a, b in zip((250, 176, 96), (120, 40, 36)))
            draw.line((px(ex - size), px(y + size * .5), px(ex + size), px(y - size * .5)), fill=colour, width=px(.7))
        image.putalpha(mask)
        frames.paste(image, (0, h * S * frame_index))
    return frames


HIT = (ANVIL_X - STRIKE[0], 42)


def repaint(image, painter):
    """Brushes a picture with transparency."""
    alpha = image.getchannel("A")
    flat = Image.new("RGB", image.size, (60, 62, 72))
    # Spread the colours past the edge so the strokes there do not pick up the ground.
    spread = image.convert("RGBA")
    for blur in (12, 5, 2):
        soft = spread.filter(ImageFilter.GaussianBlur(blur))
        flat.paste(soft.convert("RGB"), (0, 0), soft.getchannel("A").point(lambda v: 255 if v > 8 else 0))
    flat.paste(image.convert("RGB"), (0, 0), alpha)
    result = painter.paint(flat).convert("RGBA")
    result.putalpha(rough(alpha, .45))
    return result


def hammer_layer(angle):
    """The hammer swings around the smith's hand at the right."""
    image = Image.new("RGBA", (STRIKE[2] * S, STRIKE[3] * S), (52, 40, 44, 0))
    draw = ImageDraw.Draw(image)
    hand = (HIT[0] + 46, HIT[1] - 7)
    cos, sin = math.cos(math.radians(angle)), math.sin(math.radians(angle))

    def part(points, fill):
        # The first value runs from the hand to the head, the second points down at the anvil.
        draw.polygon([(px(hand[0] - a * cos - b * sin), px(hand[1] - a * sin + b * cos)) for a, b in points], fill=fill)
    part([(-7, -2), (42, -1.6), (42, 1.6), (-7, 2.3)], (112, 62, 46))
    part([(-7, -2), (42, -1.6), (42, -.4), (-7, -.2)], (168, 108, 74))
    part([(39.5, -8), (52.5, -8), (52.5, 5.5), (51, 8), (41, 8), (39.5, 5.5)], (92, 100, 122))
    part([(47, -8), (52.5, -8), (52.5, 5.5), (51, 8), (47, 8)], (198, 198, 204))
    part([(39.5, -8), (42, -8), (42, 8), (41, 8), (39.5, 5.5)], (52, 48, 66))
    return image


def sparks(image, age, seed, count, reach):
    """Short dabs of paint thrown up by a hit; age runs from 0 to 1."""
    rng = random.Random(seed)
    layer = Image.new("RGBA", image.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    for _ in range(count):
        angle, speed, thick = rng.uniform(math.pi * 1.02, math.pi * 1.98), rng.uniform(.3, 1) * reach, rng.uniform(.7, 1.7)
        palette = rng.choice((((255, 240, 206), (232, 120, 46)), ((250, 190, 96), (190, 40, 30)), ((226, 92, 40), (120, 24, 30))))

        def place(t):
            t = max(0, t)
            return px(HIT[0] + math.cos(angle) * speed * t), px(HIT[1] + 4 + math.sin(angle) * speed * t + 24 * t * t)
        alpha = int(255 * min(1, (1 - age) * 1.7))
        colour = tuple(int(a + (b - a) * age) for a, b in zip(*palette))
        draw.line([place(age - .1), place(age)], fill=colour + (alpha,), width=max(2, round(px(thick) * (1 - age * .55))))
    return Image.alpha_composite(image, layer)


def burst(image, radius, strength, seed, count):
    """Loose light strokes around the hit."""
    rng = random.Random(seed)
    layer = Image.new("RGBA", image.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    for _ in range(count):
        angle, distance = rng.uniform(0, math.tau), rng.random() ** .7
        x, y = HIT[0] + math.cos(angle) * radius * distance, HIT[1] + 4 + math.sin(angle) * radius * .72 * distance
        length = rng.uniform(.12, .3) * radius
        inner, outer = (255, 238, 200), (206, 70, 34)
        colour = tuple(int(a + (b - a) * distance) for a, b in zip(inner, outer))
        draw.line((px(x - math.cos(angle) * length), px(y - math.sin(angle) * length * .72), px(x + math.cos(angle) * length), px(y + math.sin(angle) * length * .72)),
                  fill=colour + (int(strength * (1 - distance * .75)),), width=rng.randint(4, 10))
    return Image.alpha_composite(image, layer.filter(ImageFilter.GaussianBlur(.7)))


def strike_frames():
    angles = (8, 30, 46, 50, 32, 0, 0, 3)
    size = (STRIKE[2] * S, STRIKE[3] * S)
    painter = Painter(size, 3, 1.2)
    result = []
    for index, angle in enumerate(angles):
        since = (index - HIT_FRAME) % STRIKE_FRAMES
        image = Image.new("RGBA", size, (0, 0, 0, 0))
        if since < 2:
            image = burst(image, 17 + since * 4, (230, 120)[since], 5, 150)
        image = Image.alpha_composite(image, repaint(hammer_layer(angle), painter))
        result.append(sparks(image, (since + .6) / 6, 11, 30, 42) if since < 5 else image)
    for index in range(FINISH_FRAMES):
        t = index / FINISH_FRAMES
        image = burst(Image.new("RGBA", size, (0, 0, 0, 0)), 20 + 16 * t, int(250 * (1 - t) ** 1.5), 8 + index, 300)
        result.append(sparks(image, (index + .5) / FINISH_FRAMES, 23, 70, 50))
    return result


def billet():
    """Glowing metal on the anvil."""
    big = Image.new("RGBA", (256, 256), (206, 70, 34, 0))
    draw = ImageDraw.Draw(big)
    draw.polygon([(14, 178), (50, 138), (228, 136), (246, 178), (214, 216), (32, 216)], fill=(204, 58, 30, 255))
    draw.polygon([(30, 176), (56, 142), (222, 140), (234, 174), (200, 190), (50, 192)], fill=(244, 146, 62, 255))
    draw.polygon([(52, 166), (68, 146), (210, 144), (216, 160)], fill=(255, 236, 196, 255))
    return repaint(big, Painter(big.size, 6, 1.4)).resize((64, 64), Image.LANCZOS)


def heat():
    """Red stroke that is uncovered as the piece progresses."""
    image = Image.new("RGBA", (BAR[2] * S, BAR[3] * S), (0, 0, 0, 0))
    stroke(image, "paint-button", (0, 0, BAR[2], BAR[3]), tone=1.15)
    return image


# Output

def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def save(image, name):
    path = ASSETS / "textures" / name
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, optimize=True)


def overlay_model(slot_position, box, texture, uv=(0, 0, 16, 16)):
    """A flat picture that covers box (GUI pixels) when the item lies in the given slot."""
    sx, sy = at(*slot_position)
    x, y, w, h = box
    left, top = 8 + (x - sx - 8) / ITEM_SCALE, 8 - (y - sy - 8) / ITEM_SCALE
    corners = [left, top - h / ITEM_SCALE, left + w / ITEM_SCALE, top]
    assert min(corners) >= -16 and max(corners) <= 32, corners  # the client rejects larger models
    return {
        "gui_light": "front",
        "textures": {"picture": f"hephaestus:item/crafting/{texture}"},
        "elements": [{"from": [round(corners[0], 4), round(corners[1], 4), 8], "to": [round(corners[2], 4), round(corners[3], 4), 8],
                      "shade": False, "light_emission": 15, "faces": {"south": {"uv": list(uv), "texture": "#picture"}}}],
        "display": {"gui": {"scale": [ITEM_SCALE] * 3}},
    }


def forge():
    items, models = ASSETS / "items/crafting", ASSETS / "models/item/crafting"

    def stepped(name, step_models):
        for index, model in enumerate(step_models):
            write(models / f"{name}_{index}.json", model)
        write(items / f"{name}.json", {"oversized_in_gui": True, "model": {
            "type": "minecraft:range_dispatch", "property": "minecraft:custom_model_data", "fallback": {"type": "minecraft:empty"},
            "entries": [{"threshold": index, "model": {"type": "minecraft:model", "model": f"hephaestus:item/crafting/{name}_{index}"}}
                        for index in range(len(step_models))]}})

    scene = forge_scene()
    save(scene.quantize(200, method=Image.Quantize.FASTOCTREE), "item/crafting/forge.png")
    write(ASSETS / "textures/item/crafting/forge.png.mcmeta",
          {"animation": {"frametime": 3, "interpolate": True, "width": FORGE[2] * S, "height": FORGE[3] * S}})
    write(models / "forge.json", overlay_model((4, 1), FORGE, "forge"))
    write(items / "forge.json", {"oversized_in_gui": True, "model": {"type": "minecraft:model", "model": "hephaestus:item/crafting/forge"}})
    strikes = strike_frames()
    for index, image in enumerate(strikes):
        save(image, f"item/crafting/strike_{index}.png")
    box = (FORGE[0] + STRIKE[0], FORGE[1] + STRIKE[1], STRIKE[2], STRIKE[3])
    stepped("strike", [overlay_model((4, 3), box, f"strike_{index}") for index in range(len(strikes))])
    save(heat(), "item/crafting/heat.png")
    x, y, w, h = BAR
    stepped("heat", [overlay_model((6, 5), (x, y, w * (step + 1) / HEAT_STEPS, h), "heat", (0, 0, round(16 * (step + 1) / HEAT_STEPS, 4), 16))
                     for step in range(HEAT_STEPS)])
    return scene, strikes


def main():
    panels = {"crafting_station": crafting(), "recipe_discovery": discovery()}
    height = H // ROWS
    # U+F900 + n moves n pixels left, U+FA00 + n moves n pixels right.
    advances = {}
    for bit in range(8):
        advances[chr(0xF900 + (1 << bit))] = -(1 << bit)
        advances[chr(0xFA00 + (1 << bit))] = 1 << bit
    for name, image in panels.items():
        providers = [{"type": "space", "advances": advances}]
        for row in range(ROWS):
            file = f"font/{name}_{row}.png"
            save(image.crop((0, px(height * row), W * S, px(height * (row + 1)))), file)
            # The title's baseline is 13 pixels below the top of the window.
            providers.append({"type": "bitmap", "file": f"hephaestus:{file}", "height": height, "ascent": 13 - height * row,
                              "chars": ["".join(chr(0xE000 + row * COLUMNS + column) for column in range(COLUMNS))]})
        if name == "crafting_station":
            for row in range(4):
                providers.append({"type": "bitmap", "file": "hephaestus:font/crafting_selected.png", "height": 22,
                                  "ascent": 13 - (at(0, row)[1] - 3), "chars": [chr(0xE100 + row)]})
        write(ASSETS / f"font/{name}.json", {"providers": providers})
    save(marker(), "font/crafting_selected.png")
    icons = {name: icon(name) for name in ICONS}
    for name, image in icons.items():
        save(image, f"item/crafting/{name}.png")
        write(ASSETS / f"items/crafting/{name}.json", {"model": {"type": "minecraft:model", "model": f"hephaestus:item/crafting/{name}"}})
        write(ASSETS / f"models/item/crafting/{name}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"hephaestus:item/crafting/{name}"}})
    write(ASSETS / "items/crafting/blank.json", {"model": {"type": "minecraft:empty"}})
    scene, strikes = forge()
    if len(sys.argv) > 1:
        preview(panels, icons, scene, strikes, Path(sys.argv[1]))


def preview(panels, icons, scene, strikes, folder):
    layouts = {"crafting_station": {(0, 4): "minus", (1, 4): "quantity", (2, 4): "plus", (4, 4): "craft", (6, 4): "unknown", (0, 5): "research",
                                    (3, 5): "previous_off", (5, 5): "next"},
               "recipe_discovery": {(4, 2): "unknown", (4, 5): "discover", (0, 5): "station", (8, 5): "clear"}}

    def put(image, picture, x, y):
        image.alpha_composite(picture, (px(x), px(y)))
    for name, panel in panels.items():
        image = panel.convert("RGBA")
        if name == "crafting_station":
            put(image, marker(), at(2, 1)[0] - 3, at(2, 1)[1] - 3)
        for position, kind in layouts[name].items():
            put(image, icons[kind], *at(*position))
        image.save(folder / f"{name}.png")
        if name != "crafting_station":
            continue
        frames, total = [], STRIKE_FRAMES * 3 + FINISH_FRAMES
        for index in range(total):
            strike = index % STRIKE_FRAMES if index < STRIKE_FRAMES * 3 else index - STRIKE_FRAMES * 2
            shown = image.copy()
            top = (index * 2 // 3 % SCENE_FRAMES) * FORGE[3] * S
            put(shown, scene.crop((0, top, FORGE[2] * S, top + FORGE[3] * S)), *FORGE[:2])
            if strike < STRIKE_FRAMES:
                put(shown, icons["billet"], *at(4, 2))
            put(shown, strikes[strike], FORGE[0] + STRIKE[0], FORGE[1] + STRIKE[1])
            put(shown, heat().crop((0, 0, px(BAR[2] * min(1, (index + 1) / STRIKE_FRAMES / 3)), px(BAR[3]))), *BAR[:2])
            frames.append(shown.convert("RGB").resize((W * 2, H * 2), Image.LANCZOS))
        frames[0].save(folder / "crafting.gif", save_all=True, append_images=frames[1:], duration=100, loop=0)
        sheet = Image.new("RGB", (W * 2 * 4, 250 * 3))
        for place, index in enumerate((0, 1, 2, 4, 5, 6, 7, 24, 25, 26, 28, 30)):
            sheet.paste(frames[index].crop((0, 0, W * 2, 250)), ((place % 4) * W * 2, (place // 4) * 250))
        sheet.save(folder / "crafting_frames.png")


if __name__ == "__main__":
    main()
