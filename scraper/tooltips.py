#!/usr/bin/env python3
"""Reads the text and the colors of every item's in-game tooltip into the JSON file that the mod bundles.

    python3 scraper/tooltips.py --pack pack.zip

Run it after scrape.py. The wiki shows each item's tooltip as a picture, drawn with the fonts of MineBounds' resource
pack. This finds the letters in that picture, with their colors and places, and checks them against the tooltip's
text on the same page. Only text, colors and places are saved. No picture from the wiki or the pack is.

Needs numpy and Pillow, and a copy of the resource pack that the server sends. An item whose picture can't be read in
full is left out and named in scraper/tooltips-report.txt; the mod then shows its plain tooltip.
"""
import argparse
import io
import json
import multiprocessing
import re
import struct
import unicodedata
import zipfile
import zlib

import numpy
from PIL import Image

import scrape

OUTPUT = scrape.OUTPUT.with_name("tooltips.json")
REPORT = scrape.HERE / "tooltips-report.txt"

# The pictures are twice the game's size. Everything named "double" below counts those smaller pixels.
MARGIN, LINE = 24, 20
SMALL_CAPS = dict(zip("ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫꞯʀᴛᴜᴠᴡʏᴢ", "abcdefghijklmnopqqrtuvwyz"))
SYMBOLS = "∞☠→•·"
# The colors of the shapes that the pack's shader draws, in the shader's order, which is also that of the rarities.
ACCENTS = [(168, 168, 168), (75, 210, 75), (56, 168, 240), (199, 125, 255), (95, 208, 255)]
TITLE_FONTS = ["item_name_raised", "item_name_thin_raised"]
TITLE_SPACE = 4
TYPE_ICONS = range(0xA50F, 0xA525)


class Pack:
    """The resource pack. Its zip's local headers are scrambled, so the index's sizes and places are used."""

    def __init__(self, path):
        self.path = path
        self.names = {x.filename: x for x in zipfile.ZipFile(path).infolist()}

    def read(self, name):
        entry = self.names[name]
        with open(self.path, "rb") as file:
            file.seek(entry.header_offset + 26)
            name_length, extra_length = struct.unpack("<HH", file.read(4))
            file.seek(name_length + extra_length, 1)
            content = file.read(entry.compress_size)
        return zlib.decompress(content, -15) if entry.compress_type else content

    def font(self, name):
        space, path = name.split(":")
        return json.loads(self.read(f"assets/{space}/font/{path}.json"))["providers"]

    def texture(self, name):
        space, path = name.split(":") if ":" in name else ("minecraft", name)
        file = f"assets/{space}/textures/{path}"
        return numpy.array(Image.open(io.BytesIO(self.read(file))).convert("RGBA")) if file in self.names else None


class Glyph:
    def __init__(self, char, image, ascent, advance, font="", left=0):
        self.char, self.image, self.ascent, self.advance, self.font, self.left = char, image, ascent, advance, font, left
        self.top = 2 * (7 - ascent)
        self.ys, self.xs = numpy.nonzero(image[..., 3] > 200)
        self.size = len(self.ys)

        if self.size:
            self.colors = image[self.ys, self.xs, :3].astype(int)
            self.white = bool((self.colors == 255).all())
            self.start = int(self.xs.min())
            self.first = {int(y) + self.top for y in self.ys[self.xs == self.start]}

    def italic(self):
        """Minecraft leans each row of pixels by a quarter of a pixel."""
        height, width = self.image.shape[:2]
        leaning = numpy.zeros((height, width + 6, 4), numpy.uint8)
        for y in range(height):
            at = 2 + int(numpy.floor(2.5 - 0.25 * (y + 0.5)))
            leaning[y, at:at + width] = self.image[y]
        return Glyph(self.char, leaning, self.ascent, self.advance, "i", -2)


def glyphs(pack, providers, font, ascent=None, wanted=lambda char: True):
    found = {}
    for provider in providers:
        height = provider.get("height", 8)
        top = provider.get("ascent", 0) if ascent is None else ascent
        if provider["type"] != "bitmap" or not -1 <= top <= 20 or height > 60 or not any(map(wanted, "".join(provider["chars"]))):
            continue
        sheet = pack.texture(provider["file"])
        if sheet is None:
            continue
        rows = provider["chars"]
        cell_height, cell_width = sheet.shape[0] // len(rows), sheet.shape[1] // len(rows[0])
        scale = height / cell_height
        for r, row in enumerate(rows):
            for c, char in enumerate(row):
                if char in "\0 " or char in found or not wanted(char):
                    continue
                cell = sheet[r * cell_height:(r + 1) * cell_height, c * cell_width:(c + 1) * cell_width]
                used = numpy.nonzero(cell[..., 3].any(0))[0]
                if not len(used):
                    continue
                width = int(used[-1]) + 1
                size = max(1, round(width * scale * 2)), max(1, round(height * 2))
                image = numpy.array(Image.fromarray(cell[:, :width]).resize(size, Image.Resampling.NEAREST))
                found[char] = Glyph(char, image, top, int(0.5 + width * scale) + 1, font)
    return found


class Reader:
    def __init__(self, pack):
        # Copies of Minecraft's own letters, which the pack uses for its on-screen texts.
        copies = [p for p in pack.font("minebounds:hud_text_plain_h8_am1007519") if "font/default/" in p.get("file", "")]
        letters = glyphs(pack, copies, "d", 7, lambda c: "!" <= c <= "~" or c in SMALL_CAPS or c in SYMBOLS)
        small_q = numpy.zeros((18, 10, 4), numpy.uint8)
        small_q[:16] = letters["o"].image
        small_q[14:16, 6:8] = small_q[16:18, 8:10] = 255
        letters["ǫ"] = Glyph("ǫ", small_q, 7, 6, "d")
        degree = numpy.zeros((16, 8, 4), numpy.uint8)
        degree[:2, 2:6] = degree[6:8, 2:6] = degree[2:6, :2] = degree[2:6, 6:8] = 255
        letters["°"] = Glyph("°", degree, 7, 5, "d")
        default = pack.font("minecraft:default")
        icons = glyphs(pack, pack.font("nexo:glyphs"), "g")
        extra = glyphs(pack, default, "m", wanted=lambda c: not 0xA4EE <= ord(c) <= 0xA527)

        self.all = [*letters.values(), *(x.italic() for x in letters.values()),
                    *glyphs(pack, pack.font("minebounds:digits"), "n").values(),
                    *(x for x in [*icons.values(), *extra.values()]
                      if 5 <= x.ascent <= 9 and x.image.shape[0] <= 20 and x.image.shape[1] <= 26)]
        self.all = sorted((x for x in self.all if x.size), key=lambda x: -x.size)
        self.types = glyphs(pack, default, "m", wanted=lambda c: ord(c) in TYPE_ICONS)
        self.shapes = list(glyphs(pack, [p for p in default if "utility_shape" in p.get("file", "")][:1], "m").values())
        self.titles = [glyphs(pack, pack.font("minebounds:" + name), "t") for name in TITLE_FONTS]

    def line(self, image, done, y, height):
        """Every glyph of the line whose top is at y, as (glyph, color or None, left end in game pixels)."""
        found, x, last = [], 0, None
        solid = (image[..., 3] > 250) & ~done
        full_height, full_width = solid.shape
        while True:
            columns = numpy.nonzero(solid[y:y + height, x:].any(0))[0]
            if not len(columns):
                return sorted(found, key=lambda entry: entry[2])
            x += int(columns[0])
            starts = set((numpy.nonzero(solid[:, x])[0] - y).tolist())
            best, score = None, 0
            for glyph in self.all:
                if glyph.size + 0.5 < score:
                    break
                if len(glyph.first & starts) < len(glyph.first) * (1 if glyph.white else 0.5):
                    continue
                ys, xs = glyph.ys + y + glyph.top, glyph.xs + x - glyph.start
                if ys.min() < 0 or ys.max() >= full_height or xs.min() < 0 or xs.max() >= full_width:
                    continue
                covered = solid[ys, xs].mean()
                pixels = image[ys, xs, :3]
                if glyph.white:
                    color = pixels[0]
                    if covered < 1 or abs(pixels - color).max() > 3 or not self.has_shadow(image, done, ys, xs, color):
                        continue
                    value = glyph.size + (0.5 if last == glyph.font else 0)
                else:
                    if covered < 0.9 or (abs(pixels - glyph.colors).max(1) < 12).mean() < 0.5:
                        continue
                    color, value = None, glyph.size * 0.9
                if value > score:
                    best, score = (glyph, color, ys, xs), value
            if best is None:
                raise ValueError(f"unknown shape at {x // 2 - 12}, {y // 2 - 12}")
            glyph, color, ys, xs = best
            solid[ys, xs] = False
            if color is None:
                box = numpy.s_[ys.min():ys.max() + 3, xs.min():xs.max() + 3]
                # Most icons have no shadow, but a few do.
                solid[box] &= image[box][..., :3].max(2) >= 64
                solid[ys.min():ys.max() + 1, xs.min():xs.max() + 1] = False
            else:
                done[ys, xs] = True
                last = glyph.font
                inside = (ys + 2 < full_height) & (xs + 2 < full_width)
                ys, xs = ys[inside] + 2, xs[inside] + 2
                solid[ys, xs] &= abs(image[ys, xs, :3] - color // 4).max(1) > 4
                color = "%02x%02x%02x" % tuple(color)
            found.append((glyph, color, (x - glyph.start - glyph.left) / 2 - 12))

    @staticmethod
    def has_shadow(image, done, ys, xs, color):
        """Each letter throws a shadow in a quarter of its color. A neighbor can cover part of it."""
        own = numpy.zeros(done.shape, bool)
        own[ys, xs] = True
        inside = (ys + 2 < done.shape[0]) & (xs + 2 < done.shape[1])
        ys, xs = ys[inside] + 2, xs[inside] + 2
        free = ~own[ys, xs] & ~done[ys, xs]
        pixels = image[ys[free], xs[free]]
        if not len(pixels):
            return False
        shadow = abs(pixels[:, :3] - color // 4).max(1) <= 4
        neighbor = abs(pixels[:, :3] - color).max(1) <= 4
        return ((pixels[:, 3] > 250) & (shadow | neighbor)).mean() >= 0.8

    def title(self, image, text):
        """(font number, one color for each character, right end). The colors of a title change from letter to letter."""
        for number, font in enumerate(self.titles):
            x, colors, wrong = MARGIN + 50, [], 0
            for char in text:
                if char == " ":
                    colors.append(None)
                    x += 2 * TITLE_SPACE
                    continue
                glyph = font.get(char.upper())
                if glyph is None:
                    break
                ys, xs = glyph.ys + MARGIN + 4 + LINE + glyph.top, glyph.xs + x
                if xs.max() >= image.shape[1]:
                    break
                bright = glyph.colors.min(1) > 250
                pixels = image[ys[bright], xs[bright]]
                color = numpy.median(pixels[:, :3], 0).astype(int)
                wrong += ((pixels[:, 3] < 250) | (abs(pixels[:, :3] - color).max(1) > 8)).mean() > 0.1
                colors.append(color)
                x += 2 * glyph.advance
            # The thin X has pixels in another color.
            if len(colors) == len(text) and wrong <= text.upper().count("X"):
                # The rarity below the title is up to 58 pixels wide.
                return number, colors, max(x, MARGIN + 166)
        raise ValueError("unknown title")

    def shape(self, image, right):
        """The room that a utility takes in its locker, at the top right: a color, and [left end, top, glyph] for each tile."""
        solid = image[:MARGIN + 3 * LINE + 4, :, 3] > 250
        solid &= image[:MARGIN + 3 * LINE + 4, :, :3].max(2) > 40
        solid[:, :right + 2] = False
        if not solid.any():
            return None
        ys, xs = numpy.nonzero(solid)
        color = max((image[y, x, :3] for y, x in zip(ys, xs)), key=sum)
        tiles = []
        while solid.any():
            x = int(numpy.nonzero(solid.any(0))[0][0])
            y = int(numpy.nonzero(solid[:, x])[0][0])
            fits = []
            for glyph in self.shapes:
                top = int(glyph.ys[glyph.xs == glyph.start].min())
                down, along = y - top, x - glyph.start
                ys, xs = glyph.ys + down, glyph.xs + along
                if ys.min() < 0 or ys.max() >= len(solid) or xs.max() >= solid.shape[1]:
                    continue
                if solid[ys, xs].all() and abs(image[ys, xs, :3] - glyph.colors * color // 255).max() <= 4:
                    fits.append((glyph.size, glyph.char, along, down, ys, xs, glyph.ascent))
            if not fits:
                raise ValueError("unknown shape at the top right")
            _, char, along, down, ys, xs, ascent = max(fits, key=lambda fit: fit[:2])
            solid[ys, xs] = False
            tiles.append([(along - MARGIN) // 2, (down - MARGIN) // 2 + ascent - 7, char])
        return {"color": "%02x%02x%02x" % tuple(color), "tiles": tiles}

    def type_icon(self, image):
        def difference(glyph):
            y = MARGIN + 4 + LINE + glyph.top
            height, width = glyph.image.shape[:2]
            shown = image[y:y + height, MARGIN:MARGIN + width]
            return abs(shown - glyph.image.astype(int))[glyph.image[..., 3] > 100].mean()
        char, glyph = min(self.types.items(), key=lambda entry: difference(entry[1]))
        if difference(glyph) > 3:
            raise ValueError("unknown type icon")
        return ord(char) - TYPE_ICONS.start

    def tooltip(self, picture, tip, rarity):
        image = numpy.array(Image.open(io.BytesIO(picture)).convert("RGBA")).astype(int)
        done = numpy.zeros(image.shape[:2], bool)
        text = tip["text"].split("\n")
        font, colors, right = self.title(image, text[0])
        shape = self.shape(image, right)
        frame = special_frame(image, done, tip["rows"]) if tip.get("special") else None
        rows = []
        for row in range(3, tip["rows"]):
            y = MARGIN + 4 + LINE * row
            inside = frame and frame["row"] <= row < frame["row"] + frame["rows"]
            entry = {"row": row}
            if not inside:
                entry |= rule(image, done, y) or bar(image, done, y) or {}
            # The text below the special ability's name sits two pixels lower.
            low = 4 if inside and row >= frame["row"] + 3 else 0
            runs = join(self.line(image, done, y + low, 18 - low))
            if runs:
                entry["text"] = runs
            if low:
                entry["low"] = True
            if len(entry) > 1 + bool(low):
                rows.append(entry)
        result = {"rows": tip["rows"], "width": tip["width"] - 24, "rarity": rarity, "icon": self.type_icon(image),
                  "title": squeeze(colors), "body": rows}
        if font:
            result["thin"] = True
        if frame:
            result["frame"] = frame
        if shape:
            result["shape"] = shape
        if not says(text[1:], rows):
            correct(text[1:], rows)
            result["corrected"] = True
        return result


def accent(pixel):
    return next((i for i, color in enumerate(ACCENTS) if abs(pixel[:3] - color).max() <= 4), None)


def special_frame(image, done, rows):
    """The box around a special ability. Its name is on a plate, which is as wide as the name needs."""
    middle = image.shape[1] // 2
    for row in range(3, rows):
        top = MARGIN + 4 + LINE * row + 12
        if top >= image.shape[0]:
            break
        color = accent(image[top, middle])
        if color is None or image[top, middle, 3] < 250:
            continue
        same = abs(image[..., :3] - ACCENTS[color]).max(2) <= 4
        line = numpy.nonzero(same[top] & (image[top, :, 3] > 250))[0]
        left, right = int(line[0]) // 2 * 2, int(line[-1]) // 2 * 2
        if len(line) != line[-1] - line[0] + 1 or len(line) < 100:
            continue
        sides = same & (image[..., 3] > 250)
        bottom = next(y for y in range(image.shape[0] - 2, top, -2) if sides[y, 20] and sides[y, 240] and sides[y, 440])
        lines = numpy.zeros(done.shape, bool)
        lines[[top, top + 1, top + 46, top + 47], left:right + 2] = True
        lines[[top + 26, top + 27, bottom, bottom + 1]] = True
        lines[top:top + 48, [left, left + 1]] = True
        lines[top + 26:top + 48, right - 14:right + 2] = lines[top:top + 28, right:right + 2] = True
        lines[top + 26:bottom + 2, 16:22] = lines[top + 26:bottom + 2, 456:464] = True
        done |= same & lines
        return {"row": row, "rows": round((bottom - top + 12 + 16) / LINE), "plate": (right - left) // 2 + 1, "color": color}
    raise ValueError("no box around the special ability")


def rule(image, done, y):
    """A line across the tooltip. One in the rarity's color has a diamond or a gap in the middle."""
    if y + 8 >= image.shape[0] or not 20 < image[y + 8, 60, 3] < 240 or (image[y + 8, [30, 100, 400], 3] != image[y + 8, 60, 3]).any():
        return None
    done[y + 8:y + 10] = True
    color = accent(image[y + 8, 60])
    if color is None:
        if image[y + 8, 60, :3].min() < 250:
            raise ValueError("a line in an unknown color")
        return {"line": 0}
    if image[y + 8, 240, 3] > 250:
        done[y:y + 18] = True
        return {"divider": color}
    # The shader leaves this many pixels free on each side of the middle.
    clear = numpy.nonzero(image[y + 8, :, 3] == 0)[0]
    clear = clear[(clear > MARGIN) & (clear < MARGIN + 434)]
    return {"divider": color, "gap": (int(clear[-1]) - int(clear[0]) + 1) // 4 if len(clear) else 0}


def bar(image, done, y):
    """A bar in a black outline, for durability and charges. True for a full one, false for an empty one."""
    for kind, left, right in (("bar", 90, 216), ("wide", 0, 216)):
        outline = image[y + 4:y + 6, MARGIN + 2 * left + 2:MARGIN + 2 * right] if y + 6 < image.shape[0] else image[:0]
        if outline.size and outline[..., :3].max() == 0 and outline[..., 3].min() == 255:
            color = image[y + 8, MARGIN + 2 * left + 4]
            full = tuple(color[:3]) == (85, 255, 85)
            if not full and color[:3].max() > 0:
                raise ValueError("a bar in an unknown color")
            done[y:y + 18, MARGIN + 2 * left:] = True
            return {kind: full}
    return None


def join(found):
    """[left end, font, color, text] for each stretch of glyphs in the same color. Icons have an empty color."""
    runs, end = [], None
    for glyph, color, x in found:
        font, color = glyph.font, color or ""
        space = 4 if font in "di" else 0
        gap = x - end if end is not None else -1
        if runs and [font, color] == runs[-1][1:3] and color and (gap == 0 or space and gap > 0 and gap % space == 0):
            runs[-1][3] += " " * (int(gap) // space if gap else 0) + glyph.char
        else:
            # The mod puts each stretch at its own place. The space tells it where words end.
            if x != int(x):
                raise ValueError("a stretch between two pixels")
            runs.append([int(x), font, color, " " * bool(runs and gap >= 2) + glyph.char])
        end = x + glyph.advance
    return runs


def squeeze(colors):
    """One color, two for an even change from the first letter to the last, or one for each character."""
    known = [(i, c) for i, c in enumerate(colors) if c is not None]
    first, last = known[0][1], known[-1][1]
    if all(abs(c - first).max() <= 1 for _, c in known):
        chosen = [first]
    elif all(abs(first + (last - first) * i / (len(colors) - 1) - c).max() <= 2 for i, c in known):
        chosen = [first, last]
    else:
        chosen = [first if c is None else c for c in colors]
    return ["%02x%02x%02x" % tuple(int(v) for v in c) for c in chosen]


def plain(text):
    text = "".join(SMALL_CAPS.get(c, c) for c in unicodedata.normalize("NFKC", text)).lower()
    return re.sub("melee|ranged|magic|combat", "", re.sub("[^a-z0-9]", "", text))


def says(lines, rows):
    """Whether the words are those of the page's text, except for the words and mine letters that the picture has icons for."""
    seen = plain("".join(run[3] for row in rows for run in row.get("text", []) if run[2]))
    return seen == plain("".join(re.sub(r"[A-Z]- [A-Z] (?=mines)", "", line) for line in lines))


def correct(lines, rows):
    """A few pictures are older than their page's text. If one stretch differs, it gets the text's words."""
    for row in rows:
        for run in row.get("text", []):
            old = run[3]
            for line in lines:
                for start in [0] + [m.end() for m in re.finditer(" ", line)]:
                    run[3] = line[start:]
                    if says(lines, rows):
                        return
            run[3] = old
    raise ValueError("the picture has other words than the page's text")


reader = None


def start(pack):
    global reader
    reader = Reader(Pack(pack))


def read(job):
    slug, picture, tip, rarity = job
    try:
        return slug, reader.tooltip(picture, tip, rarity), None
    except (ValueError, IndexError, StopIteration) as e:
        return slug, None, str(e) or type(e).__name__


def main():
    arguments = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    arguments.add_argument("--pack", required=True, help="the resource pack that MineBounds sends, as a zip file")
    arguments.add_argument("--fresh", action="store_true", help="ignore saved pages and pictures")
    arguments = arguments.parse_args()
    site = scrape.Site(arguments.fresh)
    items = json.loads(scrape.OUTPUT.read_text(encoding="utf-8"))["items"]

    def jobs():
        for item in items:
            entry = scrape.item_entry(site, item["url"].removeprefix(scrape.SITE))
            yield item["slug"], site.picture(f"/assets/wiki/tips/{item['slug']}.webp"), entry["tip"], entry["rarity"]

    with multiprocessing.Pool(initializer=start, initargs=(arguments.pack,)) as pool:
        results = list(pool.imap(read, jobs(), chunksize=4))

    tooltips = {slug: tooltip for slug, tooltip, _ in results if tooltip}
    failed = [f"  {slug}: {problem}" for slug, _, problem in results if problem]
    corrected = [slug for slug, tooltip in tooltips.items() if tooltip.pop("corrected", False)]
    report = "\n".join([f"Tooltips read: {len(tooltips)} of {len(items)}",
                        f"Pictures with older words than their page, corrected from the page: {', '.join(corrected) or 'none'}", f"Left out: {len(failed)}", *failed])
    OUTPUT.write_text("{\n" + ",\n".join(f"{json.dumps(slug)}: {json.dumps(tooltip, ensure_ascii=False, separators=(',', ':'))}"
                                         for slug, tooltip in sorted(tooltips.items())) + "\n}\n", encoding="utf-8")
    REPORT.write_text(report + "\n", encoding="utf-8")
    print(report)


if __name__ == "__main__":
    main()
