#!/usr/bin/env python3
"""Collects MineBounds drops from the official wiki into the JSON file that the mod bundles.

    python3 scraper/scrape.py            read the wiki, reusing pages saved less than a day ago
    python3 scraper/scrape.py --fresh    download every page again

Needs Python 3.10 or newer and nothing else. It follows the links on the wiki's pages, waits between requests, obeys
robots.txt, and stops without writing anything if a page can't be read. It never fills in a drop that the wiki doesn't
state. The report is printed and saved as scraper/report.txt.
"""
import argparse
import datetime
import hashlib
import json
import pathlib
import re
import sys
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
        saved = CACHE / (hashlib.sha256(path.encode()).hexdigest()[:24] + ".html")
        if not self.fresh and saved.exists() and time.time() - saved.stat().st_mtime < CACHE_SECONDS:
            return saved.read_text(encoding="utf-8")
        for attempt in range(4):
            time.sleep(max(0.0, self.last + getattr(self, "wait", WAIT_SECONDS) - time.time()))
            self.last = time.time()
            try:
                request = urllib.request.Request(SITE + path, headers={"User-Agent": AGENT})
                with urllib.request.urlopen(request, timeout=30) as response:
                    text = response.read().decode("utf-8")
                saved.write_text(text, encoding="utf-8")
                return text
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
            "kind": "mob", "url": SITE + link, "places": mob_places(page, problems), "drops": drops}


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


# Vanilla items drawn when MineBounds' resource pack has no picture. First match wins.
ITEM_ICONS = [("bow string|sinew|thread", "string"), ("arrow", "arrow"), (r"\bbow", "bow"), ("mould", "brick"),
              ("ore bag|bag|purse|goods|trinkets", "bundle"), ("coin|treasure", "gold_nugget"), ("key", "tripwire_hook"),
              ("sword|blade|cutlass|dagger", "iron_sword"), ("club|mace|hammer", "mace"), ("axe", "iron_axe"),
              ("staff|wand|sceptre|twig|spellslinger", "blaze_rod"), ("trident|spear", "trident"),
              ("helmet|hood", "leather_helmet"), ("scraps", "iron_nugget"), ("weave|fabric|lace|cloth", "leather"),
              ("ash|dust|salt|powder|flakes", "gunpowder"), ("core", "heart_of_the_sea"),
              ("gem|shard|crystal|prism", "amethyst_shard"), ("metal|steel|ingot", "iron_ingot"),
              ("bottle", "glass_bottle"), ("potion|draught|elixir", "potion"),
              ("map|ticket|contract|page|scroll", "paper"), ("bone|fang|tooth|mandible", "bone"),
              ("hide|skin|pelt|husk|scale", "rabbit_hide"), ("gland|saliva|bile|venom", "slime_ball"),
              ("eye", "ender_eye"), ("heart", "nether_wart"), ("feather", "feather"), ("orb|sigil|charm", "ender_pearl"),
              ("cod", "cod"), ("salmon", "salmon"), ("chicken", "chicken"), ("sweet berries", "sweet_berries"), ("horn", "goat_horn"), ("coal", "charcoal")]
MOB_ICONS = [("zombie", "zombie_head"), ("skelet", "skeleton_skull"), ("spider|brood", "spider_eye"),
             ("creeper", "creeper_head"), ("piglin", "piglin_head"), ("bear", "bone"), ("slime|sludge", "slime_ball"),
             ("magma", "magma_cream"), ("pirate|aqua|drowned", "nautilus_shell"), ("beetle|scorpion", "spider_eye"),
             ("elemental", "blaze_powder"), ("butterfly|moth|bee", "honeycomb")]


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
                      "url": SITE + link, "places": boss_places(site, link), "drops": drops}

    order = list(RARITIES.values()) + ["not_listed"]
    dropped = {item for mob in mobs.values() for item in mob["drops"]}
    unused = sorted(items[i] for i in items if i not in dropped)
    result = {
        "source": SITE + "/wiki",
        "read": datetime.date.today().isoformat(),
        "items": sorted(({"slug": slug(i), "name": items[i], "url": SITE + i,
                          "fallback": fallback(items[i], ITEM_ICONS, "paper")} for i in dropped), key=lambda x: x["slug"]),
        "mobs": [dict(mob, fallback=fallback(mob["name"], MOB_ICONS, "name_tag"),
                      drops=[{"item": slug(i), "rarity": r, "odds": o}
                             for i, (r, o) in sorted(mob["drops"].items(), key=lambda d: (order.index(d[1][0]), slug(d[0])))])
                 for mob in sorted(mobs.values(), key=lambda m: m["slug"])],
        "bossesWithoutDrops": missing,
    }
    for kind in ("items", "mobs"):
        slugs = [x["slug"] for x in result[kind]]
        if len(slugs) != len(set(slugs)):
            raise SystemExit(f"Two {kind} have the same slug. Nothing was written.")

    normal = [m for m in mobs.values() if m["kind"] == "mob"]
    pairs = sum(len(m["drops"]) for m in mobs.values())
    lines = [
        f"MineBounds wiki, read {result['read']}",
        f"Mobs: {len(normal)} (expected {EXPECTED_MOBS})" + ("" if len(normal) == EXPECTED_MOBS else "  <-- DIFFERENT"),
        f"Bosses: {len(boss_info)} ({', '.join(name for name, _ in boss_info.values())})",
        f"Unique items: {len(dropped)}",
        f"Mob and item pairs: {pairs} ({sum(len(m['drops']) for m in normal)} from mobs, "
        f"{pairs - sum(len(m['drops']) for m in normal)} from bosses)",
        f"Rows in the drops page's table: {len(table)}; in the table but dropped by no mob or boss page: "
        f"{', '.join(sorted(items[i] for i in table - dropped)) or 'none'}; dropped by a mob but not in the table: "
        f"{', '.join(sorted({items[i] for m in normal for i in m['drops']} - {items[i] for i in table})) or 'none'}",
        f"Mobs with no drops on their page ({sum(not m['drops'] for m in normal)}): "
        + (", ".join(sorted(m["name"] for m in normal if not m["drops"])) or "none"),
        f"Bosses with no stated drops (missing data): {', '.join(missing) or 'none'}",
        f"Drops without a stated rarity or odds: {sum(r == 'not_listed' or not o for m in mobs.values() for r, o in m['drops'].values())}",
        f"Mobs and bosses without coordinates on the wiki: "
        + (", ".join(sorted(m["name"] for m in mobs.values() if not m["places"])) or "none"),
        f"Items left out because nothing drops them: {', '.join(unused) or 'none'}",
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
