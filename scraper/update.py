#!/usr/bin/env python3
"""The daily check: reads the wiki, and prepares a new version of the mod only if something on it changed.

    python3 scraper/update.py            read the wiki now
    python3 scraper/update.py --saved    use pages saved less than a day ago, and skip the second reading

If nothing changed, all files stay as they were. If something did, it reads the wiki a second time, and stops unless both
readings are the same. It also stops when a lot is suddenly gone or when a page can't be understood, because then the
reading is probably wrong and not the wiki's news. Otherwise it writes drops.json, tooltips.json and the report, and
raises the last number of the version. The summary for the release is saved as scraper/.cache/summary.md.
"""
import argparse
import json
import os
import re
import subprocess
import sys

import scrape
import tooltip_text

TOOLTIPS = scrape.OUTPUT.with_name("tooltips.json")
VERSION = scrape.HERE.parent / "gradle.properties"
SUMMARY = scrape.CACHE / "summary.md"
KINDS = {"items": "item", "mobs": "mob", "npcs": "NPC shop", "recipes": "recipe", "pets": "pet"}
# What the wiki leaves out for some mobs. The mod shows them without it.
HARMLESS = re.compile(r": no (region|level|Defense) on its page$")
MOST_NAMES = 15


class Hold(SystemExit):
    def __init__(self, reason):
        super().__init__(f"HELD BACK: {reason} Nothing was changed.")


def key(entry):
    return entry.get("slug") or entry["makes"]


def without_date(data):
    return {name: value for name, value in data.items() if name != "read"}


def dump_tooltips(tooltips):
    return "{\n" + ",\n".join(f"{json.dumps(slug)}: {json.dumps(tooltip, ensure_ascii=False, separators=(',', ':'))}"
                              for slug, tooltip in sorted(tooltips.items())) + "\n}\n"


def read_wiki(fresh, tooltips):
    """Runs scrape.py. Returns the drops, the report, and what tooltip_text says about the tooltips."""
    subprocess.run([sys.executable, str(scrape.HERE / "scrape.py")] + ["--fresh"] * fresh, check=True, stdout=subprocess.DEVNULL)
    data = json.loads(scrape.OUTPUT.read_text(encoding="utf-8"))
    site = scrape.Site(False)
    entries = {item["slug"]: scrape.item_entry(site, item["url"].removeprefix(scrape.SITE)) for item in data["items"]}
    without = [slug for slug, entry in entries.items() if not (entry.get("tip") or {}).get("text") or entry["rarity"] not in range(5)]
    if without:
        raise Hold(f"no tooltip or an unknown rarity on the pages of {', '.join(without[:MOST_NAMES])}.")
    return data, scrape.REPORT.read_text(encoding="utf-8"), tooltip_text.updated(entries, tooltips)


def troubles(report):
    """The report's mismatches and problems, one for each line."""
    return re.sub(r"(?s)^.*?\nMismatches between", "", report).splitlines()[1:]


def guard(old, new, old_report, new_report, rewritten, known):
    """Stops if the difference looks like a failed reading."""
    counts = {name: ({key(x) for x in old[name]}, {key(x) for x in new[name]}) for name in KINDS}
    for what in ("drops", "places", "defense"):
        counts[f"mobs' {what}"] = tuple({(mob["slug"], drop["item"]) if what == "drops" else mob["slug"]
                                        for mob in data["mobs"] for drop in (mob["drops"] if what == "drops" else [mob[what]]) if drop}
                                       for data in (old, new))
    for name, (before, after) in counts.items():
        gone = before - after
        if len(gone) > max(3, len(before) // 20):
            raise Hold(f"{len(gone)} of {len(before)} {name} are suddenly gone.")
    seen = set(troubles(old_report))
    fresh = [line.strip() for line in troubles(new_report)
             if line.startswith("  ") and line not in seen and not HARMLESS.search(line)]
    if fresh:
        raise Hold("the wiki has something this can't read, or its pages disagree: " + "; ".join(fresh[:MOST_NAMES]) + ".")
    reworded = [slug for slug in rewritten if slug in known]
    if len(reworded) > len(known) // 2:
        raise Hold(f"{len(reworded)} of {len(known)} tooltips suddenly have other words.")


def listed(names):
    names = sorted(names)
    return ", ".join(names[:MOST_NAMES]) + (f" and {len(names) - MOST_NAMES} more" if len(names) > MOST_NAMES else "")


def summary(old, new, tooltips, renumbered, rewritten):
    lines = []
    names = {item["slug"]: item["name"] for data in (old, new) for item in data["items"]}
    for kind, word in KINDS.items():
        before, after = ({key(x): x for x in data[kind]} for data in (old, new))
        name = lambda k: names[k] if kind == "recipes" else (after.get(k) or before[k])["name"]
        for verb, keys in (("New", after.keys() - before.keys()), ("Removed", before.keys() - after.keys()),
                           ("Changed", {k for k in after.keys() & before.keys() if after[k] != before[k]})):
            if keys:
                lines.append(f"- {verb} {word}{'s' if len(keys) > 1 else ''}: {listed(map(name, keys))}")
    if words := [names[slug] for slug in (*renumbered, *rewritten) if slug in tooltips]:
        lines.append(f"- Changed tooltip{'s' if len(words) > 1 else ''}: {listed(words)}")
    if rewritten:
        lines.append(f"- Tooltips that may differ a little from the game's: {listed(names[slug] for slug in rewritten)}")
    return "\n".join(lines or ["- Small corrections"])


def raise_version():
    text = VERSION.read_text(encoding="utf-8")
    now = re.search(r"(?m)^version=(\d+\.\d+\.)(\d+)$", text)
    version = now[1] + str(int(now[2]) + 1)
    VERSION.write_text(text.replace(now[0], "version=" + version), encoding="utf-8")
    return version


def main():
    arguments = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    arguments.add_argument("--saved", action="store_true", help="use saved pages, and read them once")
    saved = arguments.parse_args().saved

    files = {path: path.read_text(encoding="utf-8") for path in (scrape.OUTPUT, scrape.REPORT, TOOLTIPS, VERSION)}
    old, tooltips = json.loads(files[scrape.OUTPUT]), json.loads(files[TOOLTIPS])
    changed = False
    try:
        new, report, looks = read_wiki(not saved, tooltips)
        if without_date(new) != without_date(old) or looks[0] != tooltips:
            print("The wiki is different:\n" + summary(old, new, tooltips, *looks[1:]), flush=True)
            guard(old, new, files[scrape.REPORT], report, looks[2], tooltips)
            if not saved:
                again, _, looks_again = read_wiki(True, tooltips)
                if without_date(again) != without_date(new) or looks_again != looks:
                    raise Hold("two readings in a row were different, so the wiki may be in the middle of a change.")
            changed = True
    finally:
        if not changed:
            for path, text in files.items():
                path.write_text(text, encoding="utf-8")

    if changed:
        TOOLTIPS.write_text(dump_tooltips(looks[0]), encoding="utf-8")
        version = raise_version()
        SUMMARY.write_text(summary(old, new, tooltips, *looks[1:]) + "\n", encoding="utf-8")
        print(f"Ready to release {version}")
    else:
        print("Nothing on the wiki changed")
    if "GITHUB_OUTPUT" in os.environ:
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
            out.write(f"changed={str(changed).lower()}\n")


if __name__ == "__main__":
    main()
