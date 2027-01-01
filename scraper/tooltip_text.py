"""Compares the tooltips in tooltips.json with the words on the wiki, and updates them from those words alone.

tooltips.py reads a tooltip's exact look from its picture, but needs MineBounds' resource pack for that. The daily check
has no pack. When only numbers changed it puts the new ones into the look that is already known. Otherwise it builds the tooltip
line by line: a line that another tooltip has too, apart from its numbers, looks as it does there. Other lines are gray.
"""
import copy
import re
import unicodedata

SMALL_CAPS = dict(zip("ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫꞯʀᴛᴜᴠᴡʏᴢ", "abcdefghijklmnopqqrtuvwyz"))
# The colors of the rarities, from Common to Hyper Rare.
ACCENTS = [(168, 168, 168), (75, 210, 75), (56, 168, 240), (199, 125, 255), (95, 208, 255)]
STYLE_ICONS = {"\ua739": "melee", "\ua738": "ranged", "\ua73a": "magic"}
NUMBER = re.compile(r"\d[\d,.]*\d|\d")
# What the lines below the box of a special ability start with.
STAT = re.compile(r"[\d∞→☠]|Ammo:|Use \d|Req\.|Collector:")
GRAY, WHITE = "a8a8a8", "ffffff"
DIGIT = {"d": 6, "i": 6, "n": 5}
COLLECTOR = "coʟʟᴇcᴛoʀ:"
FIRST_ROW, WIDTH = 4, 225
# How wide Minecraft's letters are, with the pixel after each. All others are taken as 6.
LETTERS = {**dict.fromkeys("i.,!:;'|", 2), **dict.fromkeys("l`", 3), **dict.fromkeys("tI[] ", 4), **dict.fromkeys('fk()"<>{}', 5),
           **dict.fromkeys("~@", 7), **dict.fromkeys("→☠∞", 9)}


def plain(text):
    text = "".join(SMALL_CAPS.get(c, c) for c in unicodedata.normalize("NFKC", text)).lower()
    return re.sub("melee|ranged|magic|combat", "", re.sub("[^a-z0-9]", "", text))


def says(lines, rows):
    """Whether the words are those of the page's text, except for the words and mine letters that the picture has icons for."""
    seen = plain("".join(run[3] for row in rows for run in row.get("text", []) if run[2]))
    return seen == plain("".join(re.sub(r"[A-Z]- [A-Z] (?=mines)", "", line) for line in lines))


def styles(lines):
    """The styles of attack that the words name. A tooltip leaves out some of the page's mentions."""
    return set(re.findall("melee|ranged|magic", " ".join(lines).lower()))


def shown_styles(rows):
    """The same from a tooltip, which has icons for most of them."""
    words = "".join(STYLE_ICONS.get(run[3].strip(), "") + " " if not run[2] else "".join(SMALL_CAPS.get(c, c) for c in run[3]) + " "
                    for row in rows for run in row.get("text", []))
    return styles([words])


def numbers(rows):
    """Where every number is, as (row, run, match)."""
    return [(row, run, found) for row in rows for run in row.get("text", []) if run[2] for found in NUMBER.finditer(run[3])]


def with_numbers(lines, tooltip):
    """The tooltip with the page's numbers, or None if more than numbers changed."""
    result = copy.deepcopy(tooltip)
    old, new = numbers(result["body"]), NUMBER.findall(" ".join(re.sub(r"[A-Z]- [A-Z] (?=mines)", "", line) for line in lines))
    if len(old) != len(new):
        return None
    # From the end, so that the places of the earlier numbers in a run stay right.
    for (row, run, found), number in reversed(list(zip(old, new))):
        longer = len(number) - len(found[0])
        run[3] = run[3][:found.start()] + number + run[3][found.end():]
        if not longer:
            continue
        move = DIGIT[run[1]] * longer
        at = next(i for i, other in enumerate(row["text"]) if other is run)
        label = next((i for i, other in enumerate(row["text"]) if other[3].strip() == COLLECTOR), None)
        if label is not None and at > label:
            # The collector's number ends at the right edge.
            for other in row["text"][label:]:
                other[0] = max(0, other[0] - move)
        else:
            for other in row["text"][at + 1:label]:
                other[0] += move
    return result if says(lines, result["body"]) else None


def width(text):
    return sum(LETTERS.get(char, 6) for char in text)


def wrapped(line, room):
    lines = [""]
    for word in line.split():
        longer = (lines[-1] + " " + word).strip()
        if width(longer) <= room:
            lines[-1] = longer
        else:
            lines.append(word)
    return [line for line in lines if line]


def template(line):
    return NUMBER.sub("#", line)


def rule_of(row):
    return {name: row[name] for name in ("line", "divider", "gap") if name in row}


def known_lines(entries, tooltips):
    """How each line of the page's texts looks: template -> [(slug, row, the rule above it, the line above it)]. Boxes have their own look."""
    found = {}
    for slug, entry in entries.items():
        tooltip, lines = tooltips.get(slug), entry["tip"]["text"].split("\n")[1:]
        if tooltip is None:
            continue
        box = tooltip.get("frame", {"row": 0, "rows": 0})
        above, before = {}, ""
        for row in tooltip["body"]:
            if "text" in row and not box["row"] <= row["row"] < box["row"] + box["rows"]:
                # Numbers may have changed since. Most rows show the style of attack as an icon, and that has to be right.
                shown = shown_styles([row])
                line = next((x for x in lines if (not shown or shown == styles([x])) and with_numbers([x], {"body": [row]})), None)
                if line:
                    look = {name: value for name, value in row.items() if name not in ("row", "line", "divider", "gap")}
                    # Hints such as "Right-click" have the first color of the item's name.
                    if line[0] == "→":
                        look = copy.deepcopy(look)
                        look["text"] = [run[:2] + ["title" if run[2] == tooltip["title"][0] else run[2]] + run[3:] for run in look["text"]]
                    found.setdefault(template(line), []).append((slug, look, rule_of(above), before))
                    before = template(line)
            above = row
    return found


def look_up(line, known, before=""):
    """The row and the rule above it, from an item with the same line, or None. Best is one with the same line above."""
    choices = sorted(known.get(template(line), []), key=lambda choice: (choice[3] != template(before), not choice[2]))
    for _, row, rule, _ in choices:
        filled = with_numbers([line], {"body": [row]})
        if filled:
            return filled["body"][0], rule
    return None


def highlighted(x, line):
    """Gray words with white numbers."""
    runs, at = [], x
    for part in re.split(r"( ?\+?(?:\d[\d,.]*\d|\d)[%xs]?)", line):
        if part:
            space = 4 if runs and part[0] == " " else 0
            runs.append([at + space, "d", WHITE if NUMBER.search(part) else GRAY, part])
            at += width(part)
    return runs


def written(entry, before, known):
    """A tooltip from the page's words, and what is known of the item's look."""
    name, *lines = entry["tip"]["text"].split("\n")
    rarity, row, previous = entry["rarity"], FIRST_ROW, ""
    title = before["title"] if before and len(before["title"]) in (1, 2, len(name)) else ["%02x%02x%02x" % ACCENTS[rarity]]
    body, frame, story, last = [{"row": FIRST_ROW - 1, "divider": rarity}], None, True, None

    def add(content, rule=None):
        nonlocal row
        if rule and row > FIRST_ROW:
            body.append({"row": row} | (rule | {"divider": rarity} if "divider" in rule else rule))
            row += 1
        for run in content["text"]:
            run[2] = title[0] if run[2] == "title" else run[2]
        body.append({"row": row} | content)
        row += 1

    while lines:
        line = lines.pop(0)
        if line.startswith("Special: ") and frame is None and lines and re.fullmatch(r"\d+ Energy", lines[0]):
            ability, energy, words = line.removeprefix("Special: "), lines.pop(0).split()[0], []
            while lines and look_up(lines[0], known) is None and not (words and words[-1][-1] in ".!" and STAT.match(lines[0])):
                words.append(lines.pop(0))
            words = wrapped(" ".join(words), WIDTH - 6)
            size, size_below = width(line), width(energy) + 4 + 33
            frame = {"row": row, "rows": len(words) + 4, "plate": size + 29, "color": rarity}
            left, below = (WIDTH - size + 5) // 2, (WIDTH - size_below + 5) // 2
            row += 1
            add({"text": [[left, "d", GRAY, "Special:"], [left + 41, "d", WHITE, " " + ability]]})
            add({"text": [[below, "d", "bbffff", energy], [below + width(energy) + 4, "d", "55ffff", " ᴇɴᴇʀɢʏ"]]})
            for text in words:
                add({"text": highlighted(2, text), "low": True})
            row = frame["row"] + frame["rows"]
            story, last = False, "box"
            continue
        found = look_up(line, known, previous)
        previous = line
        if found:
            content, rule = found
            story = story and content["text"][0][1] == "i"
            add(content, None if last == "box" else rule or ({"line": 0} if last == "unknown" and not story else None))
            last = "known"
            continue
        for number, text in enumerate(wrapped(line, WIDTH)):
            add({"text": [[0, "i", GRAY, text]] if story else highlighted(0, text)}, {"line": 0} if last == "known" and not story and not number else None)
        last = "story" if story else "unknown"

    result = {"rows": row + 1, "width": WIDTH, "rarity": rarity, "icon": 0, "title": title, "body": body}
    result |= {key: before[key] for key in ("thin", "shape") if key in before} if before else {}
    return result | ({"frame": frame} if frame else {})


def updated(entries, tooltips):
    """Tooltips for these items (slug -> the wiki's data), the slugs with new numbers, and those built from the words."""
    result, renumbered, rewritten, icons, known = {}, [], [], {}, known_lines(entries, tooltips)
    for slug, entry in entries.items():
        if slug in tooltips:
            icons.setdefault(entry["type"], tooltips[slug]["icon"])
    for slug, entry in sorted(entries.items()):
        before, lines = tooltips.get(slug), entry["tip"]["text"].split("\n")[1:]
        now = before
        if before is None or shown_styles(before["body"]) != styles(lines):
            now = None
        elif not says(lines, before["body"]):
            now = with_numbers(lines, before)
            if now:
                renumbered.append(slug)
        if now is None:
            now = written(entry, before, known) | {"icon": before["icon"] if before else icons.get(entry["type"], 0)}
            rewritten.append(slug)
        if now["rarity"] != entry["rarity"]:
            now = now | {"rarity": entry["rarity"]}
        result[slug] = now
    return result, renumbered, rewritten
