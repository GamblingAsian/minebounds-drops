# MineBounds Drops

An add-on for [JEI](https://modrinth.com/mod/jei) that shows which mobs drop each item on MineBounds (play.minebounds.com), how items are made, and what every pet does. It is a fan project, not made by MineBounds. Minecraft 26.4.1, Fabric, client-side only: it sends nothing to the server.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) 0.20.1 or newer for Minecraft 26.4.1.
2. Put these in your `mods` folder:
   - [Fabric API](https://modrinth.com/mod/fabric-api) for 26.4.1
   - [JEI](https://modrinth.com/mod/jei) for Fabric 26.4.1, version 32.5.0 or newer, and the MezzConfig mod that its page lists as required
   - `minebounds-drops-<version>.jar` from this repository's [Releases](../../releases/latest)
3. Start the game and open your inventory.

## Use

- Type an item or mob name in JEI's search box. `@minebounds` lists everything from this mod.
- Click an item, or press **R** on it, to see every mob that drops it, best odds first. Scroll the list with the mouse wheel or the bar.
- Each mob shows its region and its coordinates. Point at it to see every place by name. If the wiki doesn't give coordinates, it says so.
- If an NPC sells the item, the NPC is at the top of that list, with the price, region and coordinates. Click the NPC to see everything in the shop. You can search for NPCs by name too.
- Click a mob to see its full drop list, also best odds first. Click an item there to go back to that item's mobs. The top right corner shows the mob's Defense against melee, ranged and magic attacks: a lower number is easier to hit, and Immune means that this style does nothing. A boss whose strength varies has a range.
- Click an item that can be made to see its recipe, with the place or NPC that makes it. An NPC has its coordinates next to its name. For an item that is also dropped, the recipe is on the second tab.
- Point at an item to see the tooltip that it has in your inventory on MineBounds, with the same text, colors and frame. Before you join, you see the same words as plain text.
- Right-click a material, or press **U** on it, to see everything it makes. A material that is neither dropped, sold nor made, such as raw meat, says where the wiki says to get it.
- Type a pet's name to find it, and click it to see what it does at every level, how long its energy lasts and how to get it. The pictures at the top right open its egg, the NPC that sells it, and the pet with the same ability and another look. Clicking an egg shows its pet on the second tab.
- Point at an item in your inventory or a chest and press **Y** to open its page. Change the key in Options > Controls > MineBounds Drops. If the name isn't in the mod's data, nothing happens.
- On MineBounds, press **U** on an item in your inventory or a chest to see everything it makes. If it makes nothing, U shows where to get it, and does nothing for an item that can only be made. This is JEI's own key for uses, so if you change that one in Controls, this changes too.
- While you are on MineBounds, JEI hides normal Minecraft items and recipes, because crafting grids, furnaces and the like make nothing there. They are back in other worlds and servers.
- The mod updates itself. When the game starts it checks this repository's releases, downloads a newer one, tells you in chat, and swaps it in when you close Minecraft. `/mbdrops update` checks right away. An update that needs another version of Minecraft, Fabric or JEI is not installed. Version 1.0.0 can't do this yet, so replace that one by hand.

Item pictures and the look of the tooltips come from the resource pack that MineBounds sends you when you join. Before you join, and for mobs, you see vanilla items instead.

## Data

The odds are the ones that the wiki gives, such as "1 in 16". For a range such as "1 in 40 to 100", the list is sorted by the better end. When the odds depend on the door, strength or Delve level, point at the row to see each one: a boss's doors have them next to their coordinates.

The recipes are all those in the wiki's table for the Runed Crafting Table, Boomer's mine bombs, cooked food, Bjorn's Masterwork platings, and the traps and utility items that NPCs make from materials and gems. MineBounds' recipes have no shape, so the materials are shown in a row.

The shops are the lists on the wiki's NPC pages, plus Hubert's boosters. Building blocks from Sawyer and looks from the Black Market aren't items on the wiki, so they are left out.

The pets are all those on the wiki's pets page, with the words and numbers of their own pages.

Everything comes from the [MineBounds wiki](https://minebounds.com/wiki), saved in `src/main/resources/mineboundsdrops/drops.json`. The mod never reads the wiki while you play. `scraper/report.txt` has the counts, what the wiki doesn't state, and where its pages disagree. When they do, the mob's page is used.

GitHub reads the wiki every morning (`.github/workflows/wiki.yml`). If nothing changed, nothing happens. If something did, it reads the wiki again to be sure, checks the data, raises the last number of the version and releases it, with a list of what changed. If the reading looks wrong, for example because many items are suddenly gone, the run fails and nothing is released. That is `scraper/update.py`.

A tooltip whose numbers changed gets the new ones. A new item, or a tooltip with other words, is built from the wiki's words and from the look of the same lines on other items. Its colors can differ a little from the game's until the tooltips are read again from their pictures, as below.

To refresh everything by hand, run this with Python 3.10 or newer, then raise `version` in `gradle.properties`. It takes about 20 minutes, because it waits between pages:

```
python3 scraper/scrape.py --fresh
```

The tooltips' text and colors are in `tooltips.json` next to it. The wiki shows them as pictures, so a second script reads those. It also takes about 20 minutes, and needs numpy, Pillow and a copy of MineBounds' resource pack for its fonts. No picture or font is saved in this repository:

```
python3 scraper/tooltips.py --fresh --pack pack.zip
```

## Build

`./gradlew build` (needs Java 25) makes the jar in `build/libs` and checks the data. `./gradlew runClientGameTest` opens Minecraft on your computer and tests the mod in it. GitHub Actions runs the first on every push, and publishes a release from the main branch when `version` is new.
