"""Compares the tooltips in tooltips.json with the words on the wiki, and updates them from those words alone.

tooltips.py reads a tooltip's exact look from its picture, but needs MineBounds' resource pack for that. The daily check
has no pack. When only numbers changed it puts the new ones into the look that is already known. Otherwise it writes the
page's words in one color, so that a tooltip can look plain but never says something old.
"""
import copy
import re
import textwrap
import unicodedata

SMALL_CAPS = dict(zip("ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫꞯʀᴛᴜᴠᴡʏᴢ", "abcdefghijklmnopqqrtuvwyz"))
# The colors of the rarities, from Common to Hyper Rare.
ACCENTS = [(168, 168, 168), (75, 210, 75), (56, 168, 240), (199, 125, 255), (95, 208, 255)]
STYLE_ICONS = {"\ua739": "melee", "\ua738": "ranged", "\ua73a": "magic"}
NUMBER = re.compile(r"\d[\d,.]*\d|\d")
GRAY = "a8a8a8"
DIGIT = {"d": 6, "i": 6, "n": 5}
COLLECTOR = "coʟʟᴇcᴛoʀ:"
FIRST_ROW, WIDTH, LETTERS = 4, 225, 36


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


def written(entry, before):
    """A tooltip with the page's words in one color, and what is known of the item's look."""
    lines = [part for line in entry["tip"]["text"].split("\n")[1:] for part in textwrap.wrap(line, LETTERS)]
    title = before["title"] if before and len(before["title"]) < 3 else ["%02x%02x%02x" % ACCENTS[entry["rarity"]]]
    result = {"rows": FIRST_ROW + len(lines) + 1, "width": WIDTH, "rarity": entry["rarity"], "icon": 0, "title": title,
              "body": [{"row": FIRST_ROW - 1, "divider": entry["rarity"]}]
              + [{"row": FIRST_ROW + i, "text": [[0, "d", GRAY, line]]} for i, line in enumerate(lines)]}
    if before and "shape" in before:
        result["shape"] = before["shape"]
    return result


def updated(entries, tooltips):
    """Tooltips for these items (slug -> the wiki's data), the slugs with new numbers, and those with plain words."""
    result, renumbered, rewritten, icons = {}, [], [], {}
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
            now = written(entry, before) | {"icon": before["icon"] if before else icons.get(entry["type"], 0)}
            rewritten.append(slug)
        if now["rarity"] != entry["rarity"]:
            now = now | {"rarity": entry["rarity"]}
        result[slug] = now
    return result, renumbered, rewritten
