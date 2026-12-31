#!/usr/bin/env python3
"""Collects MineBounds drops and recipes from the official wiki into the JSON file that the mod bundles.

    python3 scraper/scrape.py            read the wiki, reusing pages saved less than a day ago
    python3 scraper/scrape.py --fresh    download every page again

Needs Python 3.10 or newer and nothing else. It follows the links on the wiki's pages, waits between requests, obeys
robots.txt, and stops without writing anything if a page can't be read. It never fills in a drop or a recipe that the
wiki doesn't state. The report is printed and saved as scraper/report.txt.
"""
import argparse
import datetime
import hashlib
import json
import pathlib
import re
import sys
import textwrap
import time
import urllib.error
import urllib.parse
import urllib.request
import urllib.robotparser
from html.parser import HTMLParser

SITE = "https://minebounds.com"
AGENT = "minebounds-drops-scraper/1.0"
WAIT_SECONDS = 1.5
CACHE_SECONDS = 24 * 60 * 60
EXPECTED_MOBS = 117

HERE = pathlib.Path(__file__).resolve().parent
CACHE = HERE / ".cache"
OUTPUT = HERE.parent / "src/main/resources/mineboundsdrops/drops.json"
REPORT = HERE / "report.txt"

RARITIES = {"Common": "common", "Uncommon": "uncommon", "Rare": "rare", "Very Rare": "very_rare",
            "Extremely Rare": "extremely_rare"}
VOID = {"area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "source", "track", "wbr"}


class Node:
    def __init__(self, tag, attrs, parent):
        self.tag, self.attrs, self.parent, self.children = tag, dict(attrs), parent, []

    def walk(self):
        for child in self.children:
            if isinstance(child, Node):
                yield child
                yield from child.walk()

    def find(self, tag=None, cls=None):
        return [n for n in self.walk() if (tag is None or n.tag == tag) and (cls is None or cls in n.classes())]

    def classes(self):
        return (self.attrs.get("class") or "").split()

    def text(self):
        parts = [c if isinstance(c, str) else c.text() for c in self.children]
        return re.sub(r"\s+", " ", "".join(parts)).strip()


class Page(HTMLParser):
    """A small HTML tree. The page's data script is kept apart from the visible content."""

    def __init__(self, url, html):
        super().__init__(convert_charrefs=True)
        self.url = url
        self.root = self.at = Node("root", {}, None)
        self.feed(html)
        self.close()

    def handle_starttag(self, tag, attrs):
        node = Node(tag, attrs, self.at)
        self.at.children.append(node)
        if tag not in VOID:
            self.at = node

    def handle_startendtag(self, tag, attrs):
        self.at.children.append(Node(tag, attrs, self.at))

    def handle_endtag(self, tag):
        node = self.at
        while node is not self.root and node.tag != tag:
            node = node.parent
        if node is not self.root:
            self.at = node.parent

    def handle_data(self, data):
        self.at.children.append(data)

    def content(self):
        """The article, without the wiki's menu."""
        found = self.root.find("div", "wiki-page")
        if not found:
            raise SystemExit(f"{self.url}: the page has no wiki content. The wiki's layout may have changed.")
        return found[0]

    def title(self):
        return self.content().find("h1")[0].text()

    def data(self):
        """The page's own data, which holds the rows that the page hides behind "Show All"."""
        for script in self.root.find("script"):
            if script.attrs.get("id") == "__NUXT_DATA__":
                return json.loads("".join(script.children))
        return []


class Site:
    def __init__(self, fresh):
        self.fresh = fresh
        self.last = 0.0
        self.pages = {}
        CACHE.mkdir(exist_ok=True)
        rules = self.get("/robots.txt")
        self.robots = urllib.robotparser.RobotFileParser()
        self.robots.parse(rules.splitlines())
        self.wait = max(WAIT_SECONDS, float(self.robots.crawl_delay(AGENT) or 0))

    def get(self, path):
        return self.download(path, ".html").decode("utf-8")

    def picture(self, path):
        if not self.robots.can_fetch(AGENT, SITE + path):
            raise SystemExit(f"{SITE + path}: robots.txt doesn't allow this picture. Nothing was written.")
        return self.download(path, pathlib.PurePosixPath(path).suffix)

    def download(self, path, kind):
        saved = CACHE / (hashlib.sha256(path.encode()).hexdigest()[:24] + kind)
        if not self.fresh and saved.exists() and time.time() - saved.stat().st_mtime < CACHE_SECONDS:
            return saved.read_bytes()
        for attempt in range(4):
            time.sleep(max(0.0, self.last + getattr(self, "wait", WAIT_SECONDS) - time.time()))
            self.last = time.time()
            try:
                request = urllib.request.Request(SITE + path, headers={"User-Agent": AGENT})
                with urllib.request.urlopen(request, timeout=30) as response:
                    content = response.read()
                saved.write_bytes(content)
                return content
            except urllib.error.HTTPError as e:
                if e.code not in (429, 500, 502, 503, 504) or attempt == 3:
                    raise SystemExit(f"{SITE + path}: the wiki answered {e.code}. Nothing was written.")
            except (urllib.error.URLError, TimeoutError, ConnectionError) as e:
                if attempt == 3:
                    raise SystemExit(f"{SITE + path}: can't reach the wiki ({e}). Nothing was written.")
            time.sleep(5 * 2 ** attempt)

    def page(self, path):
        path = path.split("#")[0]
        if path not in self.pages:
            if not self.robots.can_fetch(AGENT, SITE + path):
                raise SystemExit(f"{SITE + path}: robots.txt doesn't allow this page. Nothing was written.")
            self.pages[path] = Page(SITE + path, self.get(path))
        return self.pages[path]


def slug(link):
    """The wiki's own id for a thing: the end of its link. An anchor names a second thing on one page."""
    name, _, anchor = link.removeprefix("/wiki/").removeprefix("mobs/").removeprefix("items/").partition("#")
    return re.sub(r"[^a-z0-9_.-]", "_", (name + ("." + anchor if anchor else "")).lower())


def links(node, prefix):
    """Links in page order, once each."""
    found = [n.attrs.get("href") or "" for n in node.find("a")]
    return list(dict.fromkeys(link for link in found if link.startswith(prefix)))


def rarity_colors(drops_page):
    """The wiki's legend: which color class stands for which rarity word."""
    colors = {}
    for tag in drops_page.content().find("span", "wiki-tag"):
        for name in tag.classes():
            if name.startswith("wiki-odds--") and tag.text() in RARITIES:
                colors[name] = RARITIES[tag.text()]
    if set(colors.values()) != set(RARITIES.values()):
        raise SystemExit("The drops page's list of rarities has changed. Nothing was written.")
    return colors


def color_rarity(node, colors):
    return next((colors[name] for name in node.classes() if name in colors), None)


ODDS = re.compile(r"1 in [\d.,]+( to [\d.,]+)?|Always|Almost Always")


def check_odds(odds, where):
    if not ODDS.fullmatch(odds):
        raise SystemExit(f"{where}: unknown odds {odds!r}. Nothing was written.")
    return odds


def mob_page(site, link, colors, problems):
    page = site.page(link)
    head = page.content().find("header", "wiki-head")[0]
    tags = [n.text() for n in head.find(cls="wiki-tag")]
    level = next((int(m.group(1)) for t in tags if (m := re.fullmatch(r"Level (\d+)", t))), None)
    regions = [n.text() for n in head.find("a") if (n.attrs.get("href") or "").startswith("/wiki/regions/")]
    drops = {}
    for group in page.content().find("div", "wiki-drops"):
        word = group.find("h3")[0].text()
        if word not in RARITIES:
            raise SystemExit(f"{page.url}: unknown rarity {word!r}. Nothing was written.")
        for a in group.find("a"):
            href = a.attrs.get("href") or ""
            if not href.startswith("/wiki/items/"):
                problems.append(f"{page.title()}: a drop links to {href}, not to an item")
                continue
            if color_rarity(a, colors) != RARITIES[word]:
                problems.append(f"{page.title()}: {href} is under {word} but has the color of another rarity")
            drop = (RARITIES[word], check_odds(a.find("b")[0].text(), page.url))
            if drops.setdefault(href, drop) != drop:
                problems.append(f"{page.title()}: {href} is listed twice, with different odds")
    if level is None:
        problems.append(f"{page.title()}: no level on its page")
    if not regions:
        problems.append(f"{page.title()}: no region on its page")
    return {"slug": slug(link), "name": page.title(), "level": level, "region": ", ".join(regions) or None,
            "kind": "mob", "url": SITE + link, "places": mob_places(page, problems), "defense": mob_defense(page, problems),
            "drops": drops}


AT = r"-?\d+, -?\d+, -?\d+"


def place(name, at):
    return {"name": name, "at": [int(n) for n in at.split(", ")]}


def mob_places(page, problems):
    """Camps with coordinates, from the data behind the page's map. The wiki keeps some mobs' places off the map."""
    data = page.data()
    entry = next((x for x in data if isinstance(x, dict) and {"name", "level", "health"} <= x.keys()), None)
    if entry is None or data[entry["name"]] != page.title():
        problems.append(f"{page.title()}: can't read its places")
        return []
    camps = [data[i] for i in data[entry["camps"]]] if "camps" in entry else []
    return [{"name": data[camp["name"]], "at": [data[n] for n in data[camp["at"]]]} for camp in camps if "at" in camp]


STYLES = ("melee", "ranged", "magic")


def mob_defense(page, problems):
    """Defense against each style of attack, as the page shows it: a number or "Immune". None if the page has none."""
    data = page.data()
    entry = next((x for x in data if isinstance(x, dict) and {"name", "level", "armour"} <= x.keys()), None)
    stated = {style: data[i] for style, i in data[entry["armour"]].items()} if entry and isinstance(data[entry["armour"]], dict) else {}
    shown = re.search(r"Defense ?melee ?(\d+|Immune) ?ranged ?(\d+|Immune) ?magic ?(\d+|Immune)", page.content().text())
    if shown is None:
        problems.append(f"{page.title()}: no Defense on its page")
        return None
    found = dict(zip(STYLES, shown.groups()))
    if any(value != "Immune" and value != str(stated.get(style)) for style, value in found.items()):
        raise SystemExit(f"{page.url}: its Defense {found} differs from the page's data {stated}. Nothing was written.")
    return found


def boss_defense(site, link, name, problems):
    """Defense from the facts on a boss's page, or from the row of a table with a column for each boss or door."""
    content = site.page(link).content()
    facts = {node.text(): node.parent.find("dd")[0].text() for node in content.find("dt") if node.parent.find("dd")}
    found = {}
    # Such as "172 melee, 155 ranged and magic" and "77 to 144, melee and magic".
    for value, styles in re.findall(r"(\d+(?: to \d+)?),? ((?:melee|ranged|magic)(?: and (?:melee|ranged|magic))?)", facts.get("Defense", "")):
        found.update(dict.fromkeys(styles.split(" and "), value))
    if facts.get("Immune To") == "Ranged weapons":
        found["ranged"] = "Immune"
    for table in content.find("table"):
        heads = [th.text() for th in table.find("th")]
        for row in table.find("tr"):
            cells = [td.text() for td in row.find("td")]
            if cells and cells[0] == "Defense, all three styles":
                value = cells[heads.index(name)] if name in heads else f"{cells[1]} to {cells[-1]}"
                found = dict.fromkeys(STYLES, value)
    if set(found) != set(STYLES):
        problems.append(f"{name}: can't read its Defense: {facts.get('Defense')}")
        return None
    return {style: found[style] for style in STYLES}


def boss_places(site, link):
    """Coordinates stated on a boss's page: "Go to the door at ...", a table's Place column or Door row, or its Where fact."""
    content, places = site.page(link).content(), []
    for node in content.find("li"):
        if m := re.match(rf"Go to (?:the )?(.+?) at ({AT})", node.text()):
            places.append(place(m[1][0].upper() + m[1][1:], m[2]))
    for table in content.find("table"):
        heads = [th.text() for th in table.find("th")]
        for row in table.find("tr"):
            cells = [td.text() for td in row.find("td")]
            if cells and "Place" in heads and re.fullmatch(AT, cells[heads.index("Place")]):
                places.append(place(f"{heads[0]} {cells[0]}", cells[heads.index("Place")]))
            elif cells and cells[0] == "Door":
                places += [place(f"{head} Door", cell) for head, cell in zip(heads[1:], cells[1:]) if re.fullmatch(AT, cell)]
    for node in content.find("dd"):
        if m := re.fullmatch(rf"({AT}), (.+)", node.text()):
            places.append(place(m[2], m[1]))
    return places


def one_in(odds):
    """The numbers in odds: [50, 100] for "1 in 50 to 100"."""
    return [float(n.replace(",", "")) for n in re.findall(r"[\d.,]+", odds.removeprefix("1 in "))]


def odds_by_place(site, link, mob, mismatches):
    """Odds that differ by door, strength or Delve level: item link -> [{"name", "odds"}], with no odds where it doesn't drop.

    A boss has a table with a column for each door or strength, a Delve mob one with a row for each level and a column for each drop.
    """
    page, found = site.page(link), {}
    doors = {p["name"] for p in mob["places"]}
    for table in page.content().find("table"):
        heads = [th.text() for th in table.find("th")]
        rows = [row.find("td") for row in table.find("tr") if row.find("td")]
        if heads[:1] == ["Drop"]:
            # Other tables have one column with the odds, or one for each boss on the page, which are the mob's odds anyway.
            names = {i: f"{head} Door" if f"{head} Door" in doors else head.replace("Odds at ", "Strength ")
                     for i, head in enumerate(heads) if f"{head} Door" in doors or head.startswith("Odds at ")}
            for cells in rows if names else []:
                for item in links(cells[0], ITEM):
                    found[item] = [(name, cells[i].text()) for i, name in names.items()]
        elif heads[:1] == ["Delve Level"]:
            for item in mob["drops"]:
                if (name := site.page(item).title()) in heads:
                    found[item] = [(f"Delve Level {cells[0].text()}", cells[heads.index(name)].text()) for cells in rows]
    result = {}
    for item, cells in found.items():
        if item not in mob["drops"]:
            continue
        # Such as "1 in 12, you get 1 to 4".
        stated = [(name, ODDS.match(text)) for name, text in cells]
        if any(text and not odds for (_, text), (_, odds) in zip(cells, stated)) or not any(odds for _, odds in stated):
            mismatches.append(f"{mob['name']}: can't read the odds of {site.page(item).title()} in its table")
            continue
        overall = mob["drops"][item][1]
        numbers = [n for _, odds in stated if odds for n in one_in(odds[0])]
        limits = one_in(overall)
        if numbers and limits and not limits[0] <= min(numbers) <= max(numbers) <= limits[-1]:
            mismatches.append(f"{mob['name']}: the odds of {site.page(item).title()} in its table aren't within {overall}")
            continue
        result[item] = [{"name": name, "odds": odds[0].rstrip(",") if odds else ""} for name, odds in stated]
    return result


def item_page(site, link, colors):
    """The item's name and everything its page says drops it: link -> (name, (rarity, odds))."""
    content = site.page(link).content()
    sources, reading = {}, False
    for node in content.walk():
        if node.tag == "h3":
            reading = node.text() in ("Dropped By", "Win It from a Boss")
        elif node.tag == "h2":
            reading = False
        elif reading and node.tag == "a" and "wiki-tile" in node.classes():
            name = node.find("b")[0].text()
            odds = node.text().removeprefix(name).split(" · ")[0].strip()
            sources[node.attrs["href"]] = (name, (color_rarity(node, colors), check_odds(odds, SITE + link)))
    # The page shows 12 mobs. The rest, behind "Show All", are only in its data, as mob id, odds and rarity number.
    data = site.page(link).data()
    entry = next((x for x in data if isinstance(x, dict) and {"name", "type", "drops"} <= x.keys()), None)
    for row in (data[entry["drops"]] if entry else None) or []:
        mob, odds, rarity = (data[i] for i in data[row])
        sources.setdefault(f"/wiki/mobs/{mob}", (mob, (list(RARITIES.values())[rarity], check_odds(odds, SITE + link))))
    return site.page(link).title(), sources


def bosses(site):
    """Bosses from the table on the bosses page: link -> (name, where)."""
    found = {}
    for table in site.page("/wiki/bosses").content().find("table"):
        heads = [th.text() for th in table.find("th")]
        if "Boss" not in heads or "Where" not in heads:
            continue
        for row in table.find("tr"):
            cells = row.find("td")
            if cells and (boss := links(cells[heads.index("Boss")], "/wiki/")):
                found[boss[0]] = (cells[heads.index("Boss")].text(), cells[heads.index("Where")].text())
    if not found:
        raise SystemExit("Found no bosses on the bosses page. Nothing was written.")
    return found


def rewards(site, link):
    """Items in the first column of the Rewards table on a boss's page."""
    items, reading = [], False
    for node in site.page(link).content().walk():
        if node.tag == "h2":
            reading = node.attrs.get("id") == "rewards"
        elif reading and node.tag == "tr" and (cells := node.find("td")):
            items += links(cells[0], "/wiki/items/")
    return list(dict.fromkeys(items))


def drop_table(site):
    """Item links in the full table of the drops page, including the rows behind "Show All"."""
    data = site.page("/wiki/drops").data()
    keys = next((x for x in data if isinstance(x, dict) and "wiki-table-mob-drops" in x), None)
    if keys is None:
        return set()
    found, seen, todo = [], set(), [keys["wiki-table-mob-drops"]]
    # The data is one flat list in which numbers inside lists and objects point to other entries.
    while todo:
        index = todo.pop()
        if not isinstance(index, int) or index in seen or not 0 <= index < len(data):
            continue
        seen.add(index)
        value = data[index]
        if isinstance(value, str):
            found += re.findall(r"/wiki/items/[^\s\"'()\]#]+", value)
        elif isinstance(value, dict):
            todo += value.values()
        elif isinstance(value, list):
            todo += value
    return set(found)


def unpack(data, index):
    """One entry of a page's data with its pointers followed."""
    value = data[index]
    if isinstance(value, dict):
        return {key: unpack(data, i) for key, i in value.items()}
    return [unpack(data, i) for i in value] if isinstance(value, list) else value


def item_entry(site, link):
    """What the wiki's data says about one item, under the wiki's own keys."""
    data = site.page(link).data()
    index = next((i for i, x in enumerate(data) if isinstance(x, dict) and {"name", "type", "rarity"} <= x.keys()), None)
    if index is None:
        raise SystemExit(f"{SITE + link}: no item data. The wiki's layout may have changed. Nothing was written.")
    return unpack(data, index)


ITEM = "/wiki/items/"
AMOUNT = re.compile(r"(\d+) \[[^\]]*\]\((/wiki/items/[^)#]+)\)")


def sources_of(site, entry):
    """How the wiki says to get a material that no mob drops, no NPC sells and no recipe makes, in lines short enough for the game."""
    ways = ["Caught with a trap: " + site.page("/wiki/mobs/" + mob).title() for mob in entry.get("trapped") or []]
    # The first sentence. A link without words stands for the item's name.
    ways += [re.sub(r"\[([^\]]*)\]\(([^)]*)\)", lambda m: m[1] or item_entry(site, m[2])["name"], entry["get"].split(". ")[0].rstrip("."))
             ] if entry.get("get") else []
    treasures = [item_entry(site, ITEM + found[0])["name"] for found in entry.get("treasure") or []]
    ways += [f"Can be in {'an' if name[0] in 'AEIOU' else 'a'} {name}" for name in treasures]
    return [line for way in ways for line in textwrap.wrap(way, 40)]


def recipe(station, makes, count, materials, kind="", level=None, note=""):
    return {"station": station, "makes": makes, "count": count, "kind": kind, "level": level, "note": note, "from": materials}


def table_recipes(site, problems, mismatches):
    """The table on the crafting page, checked against every result's own page."""
    data = site.page("/wiki/crafting").data()
    keys = next((x for x in data if isinstance(x, dict) and "wiki-table-recipes" in x), None)
    table = unpack(data, keys["wiki-table-recipes"]) if keys else {}
    if table.get("columns") != ["You Get", "Kind", "Level", "Materials"]:
        raise SystemExit("The table of recipes has changed. Nothing was written.")
    found = []
    for result, kind, level, materials in table["rows"]:
        link = re.fullmatch(r"\[[^\]]*\]\((/wiki/items/[^)#]+)\)", result)
        parts = [AMOUNT.fullmatch(part) for part in materials.split(", ")]
        if not link or not all(parts):
            problems.append(f"Can't read the recipe of {result}: {materials}")
            continue
        needs = [(m[2], int(m[1])) for m in parts]
        own = item_entry(site, link[1]).get("recipe")
        if own is None:
            mismatches.append(f"{result} is in the table of recipes, but its own page has no recipe")
        elif sorted((ITEM + i, n) for i, n in own["from"]) != sorted(needs):
            mismatches.append(f"{result}: the table and its own page name different materials")
        found.append(recipe("Runed Crafting Table", link[1], own["makes"] if own else 1, needs, kind, level or None))
    stated = re.search(r"There are (\d+) recipes", site.page("/wiki/crafting").content().text())
    if not stated or int(stated[1]) != len(found):
        mismatches.append(f"The crafting page says {stated[1] if stated else 'nothing about how many'} recipes, its table has {len(found)}")
    return found


def bomb_recipes(site, problems):
    """Boomer's bombs, from each bomb's page. Also the bombs that he can't build."""
    found, without = [], []
    for link in links(site.page("/wiki/mine-bombs").content(), ITEM + "bomb_"):
        entry = item_entry(site, link)
        text = entry.get("get", "")
        made = re.search(r"builds it in (.+?) from (.+?)\.(?: |$)", text)
        if made:
            needs = [(m[2], int(m[1])) for m in AMOUNT.finditer(made[2])]
            if len(needs) != made[2].count("]("):
                problems.append(f"{entry['name']}: can't read its materials")
                continue
            found.append(recipe("Boomer, Wardenfall", link, 1, needs, "Mine Bomb", None, made[1]))
        else:
            without.append(entry["name"] + (" (Boomer can't build it)" if "can't build" in text else " (no recipe on its page)"))
    return found, without


def cooking_recipes(site, problems, mismatches):
    """Raw food to cooked food, from each raw food's page. Also the food that isn't cooked."""
    foods = {}
    table = next(t for t in site.page("/wiki/food").content().find("table") if [h.text() for h in t.find("th")][:2] == ["Food", "Heals"])
    for row in table.find("tr"):
        if row.find("td"):
            link = links(row.find("td")[0], ITEM)[0]
            foods[item_entry(site, link)["name"]] = link
    raw = {}
    for link in links(site.page("/wiki/hunting").content(), ITEM + "raw_"):
        cooked = re.search(r"Runed Campfire.* it becomes (.+?) \(heals ", item_entry(site, link).get("does", ""))
        if cooked and cooked[1] in foods:
            raw[foods[cooked[1]]] = link
        else:
            problems.append(f"{item_entry(site, link)['name']}: can't read what it becomes")
    for name, link in foods.items():
        stated = re.match(r"Cook \[[^\]]*\]\((/wiki/items/[^)#]+)\)", item_entry(site, link).get("get", ""))
        if stated and stated[1] != raw.get(link):
            mismatches.append(f"{name}: its page and the raw food's page disagree")
    return ([recipe("Runed Campfire or Pocket Flame", link, 1, [(uncooked, 1)], "Food") for link, uncooked in raw.items()],
            [name for name, link in foods.items() if link not in raw])


def seller_recipes(site, problems):
    """What NPCs make from materials and gems: the rows of their shops with something under Needs."""
    found = []
    # Needs is plain text. These pages link to the same materials.
    guides = [link for page in ("/wiki/hunting", "/wiki/utility-locker") for link in links(site.page(page).content(), ITEM)]
    names = {item_entry(site, link)["name"]: link for link in guides}
    for npc in links(site.page("/wiki/npcs").content(), "/wiki/npcs/"):
        for table in site.page(npc).content().find("table"):
            if [h.text() for h in table.find("th")] != ["Item", "Price", "Amount", "Needs"]:
                continue
            for row in table.find("tr"):
                cells = row.find("td")
                if not cells or cells[3].text() == "–":
                    continue
                needs = [re.fullmatch(r"(\d+) (.+)", part) for part in cells[3].text().split(", ")]
                made = links(cells[0], ITEM)
                if not made or not all(m and m[2] in names for m in needs):
                    problems.append(f"{site.page(npc).title()}: can't read what {cells[0].text()} needs")
                    continue
                found.append(recipe(f"{site.page(npc).title()}, Wardenfall", made[0], int(cells[2].text()),
                                    [(names[m[2]], int(m[1])) for m in needs], "", None, cells[1].text()))
    return found


def offer(price, amount="1", needs="–"):
    return (f"{amount} for " if amount != "1" else "") + price + (" + materials" if needs != "–" else "")


def npc_entry(site, link):
    """What the wiki's data says about one NPC, with every place where it stands."""
    data = site.page(link).data()
    return unpack(data, next(i for i, x in enumerate(data) if isinstance(x, dict) and {"name", "quote"} <= x.keys()))


def add_npc_places(site, recipes, problems):
    """Coordinates for the recipes whose station is an NPC, such as "Boomer, Wardenfall"."""
    pages = {site.page(link).title(): link for link in links(site.page("/wiki/npcs").content(), "/wiki/npcs/")}
    for station in dict.fromkeys(r["station"] for r in recipes if ", " in r["station"]):
        name, region = station.split(", ")
        at = [x["at"] for x in npc_entry(site, pages[name])["at"] if x["region"] == region] if name in pages else []
        if len(at) != 1:
            problems.append(f"{station}: {len(at)} places on the wiki, so its recipes have no coordinates")
            continue
        for made in recipes:
            if made["station"] == station:
                made["at"] = at[0]


def shops(site, problems):
    """NPCs with a shop: who and where they are, and what they sell as (item link, price)."""
    found = []
    for link in links(site.page("/wiki/npcs").content(), "/wiki/npcs/"):
        page, sells = site.page(link), []
        for table in page.content().find("table"):
            if [h.text() for h in table.find("th")][:3] != ["Item", "Price", "Amount"]:
                continue
            for cells in filter(None, (row.find("td") for row in table.find("tr"))):
                item = links(cells[0], ITEM)
                if item:
                    sells.append((item[0], offer(*(cell.text() for cell in cells[1:]))))
                else:
                    problems.append(f"{page.title()}: {cells[0].text()} doesn't link to an item")
        # Boosters have no table. Their own pages say who sells them.
        for item in links(site.page("/wiki/boosters").content(), ITEM):
            own = re.match(r"\[[^\]]*\]\((/wiki/npcs/[^)]+)\) in \w+ sells it for \[(\w+)\]\([^)]*\): (.+?)\.(?: |$)", item_entry(site, item).get("get", ""))
            if own and own[1] == link:
                sells += [(item, f"{price} {own[2]} ({time})") for price, time in re.findall(r"([\d,]+) for (\d+ \w+)", own[3])]
        if not sells:
            continue
        for item in dict.fromkeys(item for item, _ in sells):
            stated = [offer(f"{s['price']:,} {s['currency']}", str(s["amount"]), s.get("needs", "–"))
                      for s in item_entry(site, item).get("shops") or [] if s["npc"] == link.split("/")[-1]]
            if stated and sorted(stated) != sorted(price for i, price in sells if i == item):
                problems.append(f"{page.title()} and the page of {item} give different prices")
        npc = npc_entry(site, link)
        regions = list(dict.fromkeys(at["region"] for at in npc["at"]))
        where = " and ".join(regions) if len(regions) < 3 else f"{len(npc['at'])} places"
        found.append({"slug": link.split("/")[-1], "name": page.title(), "level": None,
                      "region": " · ".join(filter(None, [npc.get("title"), where])), "kind": "npc", "url": SITE + link,
                      "places": [{"name": at["region"], "at": at["at"]} for at in npc["at"]], "fallback": "minecraft:emerald",
                      "drops": sells})
    return found


def masterwork_recipes(site, crafted, problems):
    """Platings that Bjorn improves for gems. A plating's page links to the others of its kind."""
    platings = [r["makes"] for r in crafted if r["kind"] == "Plating"]
    names = {item_entry(site, link)["name"]: link for link in platings}
    found = []
    for link in links(site.page(platings[0]).content(), ITEM) if platings else []:
        entry = item_entry(site, link)
        if not entry["name"].startswith("Masterwork "):
            continue
        made = re.match(r"The Blacksmith makes it from one (.+?) for ([\d,]+) gems\b.*You need Combat Level (\d+)", entry.get("get", ""))
        if made and made[1] in names:
            found.append(recipe("Bjorn, Wardenfall", link, 1, [(names[made[1]], 1)], "Plating", int(made[3]), made[2] + " Gems"))
        else:
            problems.append(f"{entry['name']}: can't read how it is made")
    return found


def pets(site, npcs, problems, mismatches):
    """Every pet from its own page's data, checked against what that page shows and against the pets page."""
    content, found = site.page("/wiki/pets").content(), []
    tables = [[[cell.text() for cell in row.find("td")] for row in table.find("tr") if row.find("td")] for table in content.find("table")]
    hatching = {egg: int(hours.split()[0]) for table in tables for _, eggs, hours in (row for row in table if re.fullmatch(r"\d+ hours", row[-1]))
                for egg in eggs.split(", ")}
    for link in links(content, "/wiki/pets/"):
        page = site.page(link)
        data = page.data()
        index = next((i for i, x in enumerate(data) if isinstance(x, dict) and {"name", "ability", "values", "lasts", "get"} <= x.keys()), None)
        if index is None:
            raise SystemExit(f"{page.url}: no pet data. The wiki's layout may have changed. Nothing was written.")
        entry, shown = unpack(data, index), page.content().text()
        rarity = next((tag.text() for tag in page.content().find("span", "wiki-rarity")), "")
        values = [f"{value:g}" for value in entry["values"]]
        percent = "%" if entry["unit"] == "%" else ""
        for text in (entry["ability"], entry["lasts"], entry["get"],
                     entry["what"] + " by Level" + "".join(f"{value}{percent}Level {level}" for level, value in enumerate(values, 1))):
            if text not in shown:
                mismatches.append(f"{entry['name']}: its page doesn't show {text!r}")
        if not rarity or entry["name"] != page.title():
            problems.append(f"{entry['name']}: can't read its rarity or name")
        egg = ITEM + entry["egg"] if entry.get("egg") else None
        if hatching.get(item_entry(site, egg)["name"] if egg else None) != entry.get("hatch"):
            mismatches.append(f"{entry['name']}: its page and the pets page give different hatching times")
        seller = [npc["slug"] for npc in npcs if f"shop ({npc['name']})" in entry["get"]]
        if not egg and not seller and "Battle Pass" not in entry["get"]:
            problems.append(f"{entry['name']}: an unknown way to get it: {entry['get']}")
        found.append({"slug": link.split("/")[-1], "name": entry["name"], "url": SITE + link, "rarity": rarity, "ability": entry["ability"],
                      "stat": entry["what"], "unit": entry["unit"], "values": values, "lasts": entry["lasts"], "get": entry["get"],
                      **({"hatch": entry["hatch"], "egg": egg} if egg else {}), **({"seller": seller[0]} if seller else {}),
                      "same": entry.get("same") or [], "fallback": fallback(entry["name"], PET_ICONS, "bone")})
    stated = re.search(r"All (\d+) pets", content.text())
    if not stated or int(stated[1]) != len(found):
        mismatches.append(f"The pets page says {stated[1] if stated else 'nothing about how many'} pets, but links to {len(found)}")
    known = {pet["slug"]: pet for pet in found}
    for pet in found:
        for twin in pet["same"]:
            if twin not in known or any(pet[key] != known[twin][key] for key in ("ability", "values", "lasts")):
                mismatches.append(f"{pet['name']} and {twin} should have the same ability, but differ")
    return found


# Vanilla items drawn when MineBounds' resource pack has no picture. First match wins.
ITEM_ICONS = [(r"\begg$", "egg"), ("wooden sword", "wooden_sword"), ("stone sword", "stone_sword"), ("gilded sword", "golden_sword"),
              ("diamond sword", "diamond_sword"), ("netherite sword", "netherite_sword"), ("booster", "potion"),
              ("accelerator", "clock"), ("bomb", "tnt"), ("fuse cord", "string"), ("plating", "iron_ingot"), ("bow string|sinew|thread", "string"), ("arrow", "arrow"), (r"\bbow", "bow"), ("mould", "brick"),
              ("ore bag|bag|purse|goods|trinkets", "bundle"), ("coin|treasure", "gold_nugget"), ("key", "tripwire_hook"),
              ("sword|blade|cutlass|dagger", "iron_sword"), ("club|mace|hammer", "mace"), ("axe", "iron_axe"),
              ("staff|wand|sceptre|twig|spellslinger", "blaze_rod"), ("trident|spear", "trident"),
              ("helmet|hood", "leather_helmet"), ("scraps", "iron_nugget"), ("weave|fabric|lace|cloth", "leather"),
              ("ash|dust|salt|powder|flakes", "gunpowder"), ("core", "heart_of_the_sea"),
              ("gem|shard|crystal|prism", "amethyst_shard"), ("metal|steel|ingot", "iron_ingot"),
              ("bottle", "glass_bottle"), (r"potion|draught|elixir|flask|\bbrew\b", "potion"),
              ("map|ticket|contract|page|scroll", "paper"), ("bone|fang|tooth|mandible", "bone"),
              ("hide|skin|pelt|husk|scale", "rabbit_hide"), ("gland|saliva|bile|venom", "slime_ball"),
              ("eye", "ender_eye"), ("heart", "nether_wart"), ("feather", "feather"), ("orb|sigil|charm", "ender_pearl"),
              ("cod", "cod"), ("salmon", "salmon"), ("chicken", "chicken"), ("sweet berries", "sweet_berries"), ("horn", "goat_horn"), ("coal", "charcoal"),
              ("crossbow|ballista|cannon", "crossbow"), ("saber|sickle|claws|volatility", "iron_sword"), ("hatchet", "iron_axe"),
              ("leather", "leather"), ("pufferfish", "pufferfish"), ("tropical fish", "tropical_fish"), ("branch|antler", "stick"),
              ("meat|flank|steak|chop|loin|rib|cutlet|fillet|brisket|thigh|shrimp", "cooked_beef"), ("pie", "pumpkin_pie"),
              ("shroom", "brown_mushroom"), ("trap|net|plate|pit fall", "iron_trapdoor"), ("strongbox|feeder", "chest"),
              ("mirror", "glass_pane"), ("stone", "stone")]
MOB_ICONS = [("zombie", "zombie_head"), ("skelet", "skeleton_skull"), ("spider|brood", "spider_eye"),
             ("creeper", "creeper_head"), ("piglin", "piglin_head"), ("bear", "bone"), ("slime|sludge", "slime_ball"),
             ("magma", "magma_cream"), ("pirate|aqua|drowned", "nautilus_shell"), ("beetle|scorpion", "spider_eye"),
             ("elemental", "blaze_powder"), ("butterfly|moth|bee", "honeycomb")]

PET_ICONS = [("armadillo", "armadillo_scute"), ("hedgehog", "sweet_berries"), ("tortoise", "turtle_scute"), ("dragon", "dragon_head"),
             ("construct", "iron_ingot"), ("wisp", "snowball"), ("golem", "magma_cream"), ("moth", "feather"), ("wizard", "blaze_rod"),
             ("rex", "bone"), ("dumbo", "nautilus_shell")]


def fallback(name, table, default):
    lower = name.lower()
    return "minecraft:" + next((icon for words, icon in table if re.search(words, lower)), default)


def main():
    arguments = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    arguments.add_argument("--fresh", action="store_true", help="ignore saved pages")
    site = Site(arguments.parse_args().fresh)

    problems, mismatches = [], []
    colors = rarity_colors(site.page("/wiki/drops"))

    # Mobs: every mob linked from the mobs page, then any that only another page links to.
    queue = links(site.page("/wiki/mobs").content(), "/wiki/mobs/")
    queue += sorted(set(re.findall(r"/wiki/mobs/[a-z0-9_-]+", json.dumps(site.page("/wiki/mobs").data()))) - set(queue))
    listed = set(queue)
    queue += [x for x in links(site.page("/wiki/mini-bosses").content(), "/wiki/mobs/") if x not in listed]
    boss_info = bosses(site)
    boss_items = {link: rewards(site, link) for link in boss_info}

    mobs, items = {}, {}
    done = 0
    while done < len(queue):
        link = queue[done]
        done += 1
        mobs[link] = mob_page(site, link, colors, problems)
        for item in mobs[link]["drops"]:
            items.setdefault(item, None)
        if done % 20 == 0:
            print(f"  {done} mob pages read", file=sys.stderr)

    # The drops page and the boss pages can name items that no mob page has.
    table = drop_table(site)
    for item in sorted(table) + [i for found in boss_items.values() for i in found]:
        items.setdefault(item, None)

    sources = {}
    for count, item in enumerate(items, 1):
        items[item], sources[item] = item_page(site, item, colors)
        if count % 40 == 0:
            print(f"  {count} of {len(items)} item pages read", file=sys.stderr)

    # Mob pages against item pages, both ways. The mob page is used.
    for link, mob in mobs.items():
        for item, drop in mob["drops"].items():
            other = sources[item].get(link)
            if other is None:
                mismatches.append(f"{mob['name']} lists {items[item]}, but the item page doesn't list the mob")
            elif other[1] != drop:
                mismatches.append(f"{items[item]} from {mob['name']}: {', '.join(drop)} on the mob page, "
                                  f"{', '.join(map(str, other[1]))} on the item page")
    for item, found in sources.items():
        for link, (name, _) in found.items():
            if link in mobs and item not in mobs[link]["drops"]:
                mismatches.append(f"{items[item]} says {name} drops it, but the mob page doesn't list it")
            elif link not in mobs and link not in boss_info:
                mismatches.append(f"{items[item]} is dropped by {name} ({link}), which is on neither the mobs nor the bosses page")

    # Bosses: the item page gives the rarity word and the odds, and must name the boss. The boss page's table is the cross-check.
    missing = []
    for link, (name, where) in boss_info.items():
        drops = {item: (found[link][1][0] or "not_listed", found[link][1][1]) for item, found in sources.items() if link in found}
        page_items = boss_items[link]
        for item in page_items:
            if item not in drops:
                shared = [n for other, (n, _) in boss_info.items() if other != link and other.split("#")[0] == link.split("#")[0]
                          and other in sources[item]]
                if not shared:
                    drops[item] = ("not_listed", "")
                    mismatches.append(f"{name}'s page lists {items[item]}, but the item page doesn't list the boss")
        mismatches += [f"{items[item]} says {name} drops it, but the boss page doesn't list it"
                       for item in drops if item not in page_items]
        if not drops:
            missing.append(name)
        mobs[link] = {"slug": slug(link), "name": name, "level": None, "region": where, "kind": "boss",
                      "url": SITE + link, "places": boss_places(site, link),
                      "defense": boss_defense(site, link, name, problems), "drops": drops}

    for link, mob in mobs.items():
        mob["by"] = odds_by_place(site, link, mob, mismatches)

    recipes = table_recipes(site, problems, mismatches)
    bombs, no_bomb = bomb_recipes(site, problems)
    cooked, not_cooked = cooking_recipes(site, problems, mismatches)
    recipes += bombs + cooked + masterwork_recipes(site, recipes, problems) + seller_recipes(site, problems)
    add_npc_places(site, recipes, problems)
    used = list(dict.fromkeys(i for r in recipes for i in [r["makes"], *(m for m, _ in r["from"])]))
    npcs = shops(site, problems)
    sold = {item for npc in npcs for item, _ in npc["drops"]}
    animals = pets(site, npcs, problems, mismatches)
    eggs = [pet["egg"] for pet in animals if "egg" in pet]
    entries = {link: item_entry(site, link) for link in dict.fromkeys([*used, *items, *sorted(sold), *eggs])}
    results = {r["makes"] for r in recipes}
    # Pages name what an item is used for, so a recipe that is missing above shows up here.
    for link, entry in entries.items():
        if entry.get("recipe") and link not in results:
            mismatches.append(f"{entry['name']} has a recipe on its page, but the crafting page's table doesn't have it")
        table_uses = {r["makes"] for r in recipes if r["station"] == "Runed Crafting Table" and link in dict(r["from"])}
        if {ITEM + x for x in entry.get("makes") or []} != table_uses:
            mismatches.append(f"{entry['name']}: its page's list of what it makes differs from the table of recipes")

    order = list(RARITIES.values()) + ["not_listed"]
    dropped = {item for mob in mobs.values() for item in mob["drops"]}
    items.update({link: entries[link]["name"] for link in [*used, *sold, *eggs]})
    shown = dropped | set(used) | sold | set(eggs)
    unused = sorted(items[i] for i in items if i not in shown)
    result = {
        "source": SITE + "/wiki",
        "read": datetime.date.today().isoformat(),
        "items": sorted(({"slug": slug(i), "name": items[i], "url": SITE + i,
                          "fallback": fallback(items[i], ITEM_ICONS, "paper"),
                          **({} if i in dropped | results | sold else {"sources": sources_of(site, entries[i])})} for i in shown), key=lambda x: x["slug"]),
        "mobs": [dict({name: value for name, value in mob.items() if name != "by"}, fallback=fallback(mob["name"], MOB_ICONS, "name_tag"),
                      drops=[{"item": slug(i), "rarity": r, "odds": o, **({"by": mob["by"][i]} if i in mob["by"] else {})}
                             for i, (r, o) in sorted(mob["drops"].items(), key=lambda d: (order.index(d[1][0]), slug(d[0])))])
                 for mob in sorted(mobs.values(), key=lambda m: m["slug"])],
        "npcs": [dict(npc, drops=[{"item": slug(i), "rarity": "sold", "odds": price} for i, price in npc["drops"]]) for npc in npcs],
        "bossesWithoutDrops": missing,
        "recipes": [dict(r, makes=slug(r["makes"]), **{"from": [{"item": slug(i), "count": n} for i, n in r["from"]]})
                    for r in recipes],
        "pets": [dict(pet, **({"egg": slug(pet["egg"])} if "egg" in pet else {})) for pet in animals],
    }
    for kind, listed in (("items", result["items"]), ("mobs", result["mobs"] + result["npcs"]), ("pets", result["pets"])):
        slugs = [x["slug"] for x in listed]
        if len(slugs) != len(set(slugs)):
            raise SystemExit(f"Two {kind} have the same slug. Nothing was written.")

    if len(results) != len(recipes):
        raise SystemExit("Two recipes make the same item. Nothing was written.")

    loose = sorted(((items[i], sources_of(site, entries[i])) for i in {*used, *eggs} - dropped - results - sold))
    stations = list(dict.fromkeys(r["station"] for r in recipes))
    normal = [m for m in mobs.values() if m["kind"] == "mob"]
    pairs = sum(len(m["drops"]) for m in mobs.values())
    lines = [
        f"MineBounds wiki, read {result['read']}",
        f"Mobs: {len(normal)} (expected {EXPECTED_MOBS})" + ("" if len(normal) == EXPECTED_MOBS else "  <-- DIFFERENT"),
        f"Bosses: {len(boss_info)} ({', '.join(name for name, _ in boss_info.values())})",
        f"Unique items: {len(shown)} ({len(dropped)} dropped, {len(shown - dropped)} only made, sold or hatched)",
        f"Mob and item pairs: {pairs} ({sum(len(m['drops']) for m in normal)} from mobs, "
        f"{pairs - sum(len(m['drops']) for m in normal)} from bosses)",
        f"Rows in the drops page's table: {len(table)}; in the table but dropped by no mob or boss page: "
        f"{', '.join(sorted(items[i] for i in table - dropped)) or 'none'}; dropped by a mob but not in the table: "
        f"{', '.join(sorted({items[i] for m in normal for i in m['drops']} - {items[i] for i in table})) or 'none'}",
        f"Mobs with no drops on their page ({sum(not m['drops'] for m in normal)}): "
        + (", ".join(sorted(m["name"] for m in normal if not m["drops"])) or "none"),
        f"Bosses with no stated drops (missing data): {', '.join(missing) or 'none'}",
        f"Drops without a stated rarity or odds: {sum(r == 'not_listed' or not o for m in mobs.values() for r, o in m['drops'].values())}",
        f"Drops with their odds by door, strength or Delve level: {sum(len(m['by']) for m in mobs.values())}; with a range of odds and no such list: "
        + (", ".join(sorted(f"{items[i]} from {m['name']}" for m in mobs.values() for i, (_, o) in m["drops"].items()
                            if " to " in o and i not in m["by"])) or "none"),
        f"Mobs and bosses without coordinates on the wiki: "
        + (", ".join(sorted(m["name"] for m in mobs.values() if not m["places"])) or "none"),
        f"Mobs and bosses without Defense on the wiki: "
        + (", ".join(sorted(m["name"] for m in mobs.values() if not m["defense"])) or "none"),
        f"Recipes: {len(recipes)} (" + ", ".join(f"{sum(r['station'] == s for r in recipes)} {s}" for s in stations) + ")",
        f"NPC shops: {len(npcs)} (" + ", ".join(f"{npc['name']} {len({i for i, _ in npc['drops']})}" for npc in npcs)
        + f"), {len(sold)} items",
        f"Pets: {len(animals)} ({len(eggs)} from eggs, {sum('seller' in pet for pet in animals)} sold by an NPC, "
        f"{sum('egg' not in pet and 'seller' not in pet for pet in animals)} from the Battle Pass)",
        f"Bombs without a recipe: {', '.join(no_bomb) or 'none'}",
        f"Food that isn't cooked from raw food: {', '.join(not_cooked) or 'none'}",
        f"Materials and eggs that no mob drops, no NPC sells and no recipe makes: {len(loose)}",
        *(f"  {name}: {' '.join(how) or 'THE WIKI DOES NOT SAY'}" for name, how in loose),
        f"Items left out because nothing drops them and no recipe has them: {', '.join(unused) or 'none'}",
        f"Mismatches between mob or boss pages and item pages: {len(mismatches)}",
        *("  " + m for m in mismatches),
        f"Other problems: {len(problems)}",
        *("  " + p for p in problems),
    ]
    report = "\n".join(lines)
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_text(json.dumps(result, indent=1, ensure_ascii=False) + "\n", encoding="utf-8")
    REPORT.write_text(report + "\n", encoding="utf-8")
    print(report)


if __name__ == "__main__":
    main()
