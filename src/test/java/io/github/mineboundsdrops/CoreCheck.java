package io.github.mineboundsdrops;

import io.github.mineboundsdrops.core.Defense;
import io.github.mineboundsdrops.core.Drop;
import io.github.mineboundsdrops.core.DropData;
import io.github.mineboundsdrops.core.DropItem;
import io.github.mineboundsdrops.core.ItemTooltip;
import io.github.mineboundsdrops.core.Mob;
import io.github.mineboundsdrops.core.NameMatcher;
import io.github.mineboundsdrops.core.PackGlyphs;
import io.github.mineboundsdrops.core.Pet;
import io.github.mineboundsdrops.core.Place;
import io.github.mineboundsdrops.core.Rarity;
import io.github.mineboundsdrops.core.Recipe;
import io.github.mineboundsdrops.core.ServerAddress;
import io.github.mineboundsdrops.core.Versions;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Checks the bundled data and the logic that needs no game. */
public final class CoreCheck {
	public static void main(String[] args) {
		List<String> warnings = new ArrayList<>();
		DropData data = DropData.loadBundled(warnings::add);
		check("the bundled data loads without warnings: " + warnings, warnings.isEmpty());
		bundled(data);
		// The daily check changes the bundled data, so known facts are checked in a small part of it from one day.
		DropData known = DropData.load(sample("drops"), warnings::add);
		check("the sample loads without warnings: " + warnings, warnings.isEmpty());
		knownDrops(known);
		recipes(known);
		pets(known);
		tooltips(data);
		packGlyphs();
		names(known);
		odds();
		oddsByPlace();
		badData();

		for (String address : List.of("play.minebounds.com", "minebounds.com", "PLAY.MineBounds.com:25565", " play.minebounds.com. ")) {
			check(address + " is MineBounds", ServerAddress.isMineBounds(address));
		}

		for (String address : List.of("", "localhost:25565", "notminebounds.com", "minebounds.com.example.org")) {
			check("'" + address + "' is not MineBounds", !ServerAddress.isMineBounds(address));
		}

		check("versions", Versions.isNewer("1.10.0", "1.9.2") && !Versions.isNewer("1.0.0", "1.0.0")
				&& !Versions.isNewer("junk", "1.0.0"));
	}

	private static Reader sample(String name) {
		return new InputStreamReader(CoreCheck.class.getResourceAsStream("/" + name + "-2026-12-28.json"), StandardCharsets.UTF_8);
	}

	/** What must be true of any reading of the wiki. */
	private static void bundled(DropData data) {
		// 117 mobs, 246 recipes and 19 pets on the wiki when this was written. Far fewer means that a page wasn't read.
		check("mobs: " + data.mobs().size(), data.mobs().stream().filter(mob -> mob.kind() == Mob.Kind.MOB).count() >= 100);
		check("mobs with Defense", data.mobs().stream().filter(mob -> mob.defense() != null).count() >= 100
				&& data.mobs().stream().allMatch(mob -> mob.kind() != Mob.Kind.NPC || mob.defense() == null));
		check("recipes: " + data.recipes().size(), data.recipes().size() >= 200);
		check("every recipe's materials fit on its page", data.recipes().stream().allMatch(recipe -> recipe.materials().size() <= 9));
		check("every NPC that makes something has a place, and no other station has one", data.recipes().stream()
				.allMatch(recipe -> (recipe.place() != null) == recipe.station().contains(", ")));
		check("every shop has a place and sells something", data.mobs().stream().filter(mob -> mob.kind() == Mob.Kind.NPC)
				.allMatch(npc -> !npc.places().isEmpty() && !data.dropsOf(npc).isEmpty()));
		check("pets: " + data.pets().size(), data.pets().size() >= 15);
		List<Drop> varying = data.items().stream().flatMap(item -> data.mobsThatDrop(item).stream()).filter(drop -> !drop.by().isEmpty()).toList();
		check("drops with their odds by door, strength or level: " + varying.size(), varying.size() >= 10);
		check("every one of those drops somewhere", varying.stream().allMatch(drop -> drop.by().stream().anyMatch(at -> !at.odds().isEmpty())));

		for (Pet pet : data.pets()) {
			check(pet.name() + " links to pets that exist", pet.same().stream().allMatch(slug -> data.pet(slug) != null));
			check(pet.name() + " has the whole ability in its tooltip", String.join(" ", pet.shortLines()).equals(pet.ability()));
		}

		for (DropItem item : data.items()) {
			List<Drop> drops = data.mobsThatDrop(item);
			check("there is a way to get " + item.name(), !drops.isEmpty() || data.recipeFor(item) != null || !item.sources().isEmpty());
			check(item.name() + " has odds for every mob", drops.stream().allMatch(drop -> Double.isFinite(drop.oneIn())));

			for (int i = 1; i < drops.size(); i++) {
				Drop a = drops.get(i - 1);
				Drop b = drops.get(i);
				check(item.name() + " is sorted", a.oneIn() < b.oneIn() || a.oneIn() == b.oneIn()
						&& (b.mob().level() == 0 || a.mob().level() > 0 && a.mob().level() <= b.mob().level()));
			}
		}
	}

	private static void knownDrops(DropData data) {
		DropItem ash = data.items().stream().filter(item -> item.name().equals("Mystic Ash")).findFirst().orElseThrow();
		check("Mystic Ash Common", mobs(data, ash, Rarity.COMMON).equals(
				List.of("Illusioner", "Skeletal Acolyte", "Skeletal Magus", "Skeletal Sorcerer", "Vex")));
		check("Mystic Ash Uncommon", mobs(data, ash, Rarity.UNCOMMON).equals(List.of("Evoker", "Lich", "Witch")));
		check("Mystic Ash has no other mobs", data.mobsThatDrop(ash).size() == 8);
		check("Mystic Ash is best from Vex", data.mobsThatDrop(ash).getFirst().mob().name().equals("Vex"));

		Mob miner = data.mobs().stream().filter(mob -> mob.name().equals("Zombie Miner")).findFirst().orElseThrow();
		check("Zombie Miner is " + miner.place(), miner.level() == 3 && miner.region().equals("Amethyst Forest"));
		check("Zombie Miner's first place", miner.places().getFirst().equals(new Place("Forest Camp", 394, 88, 335)));
		check("Hoglin's Defense", data.mob("hoglin").defense().equals(new Defense("50", "64", "50")));
		check("only magic hurts a Giant Amethyst Beetle",
				data.mob("giant_amethyst_beetle").defense().equals(new Defense("Immune", "Immune", "105")));
		check("Zombie Miner drops", has(data, miner, "Tattered Ore Bag", Rarity.COMMON)
				&& has(data, miner, "Sewer Key", Rarity.VERY_RARE));
	}

	private static void tooltips(DropData data) {
		List<String> warnings = new ArrayList<>();
		var tooltips = ItemTooltip.loadBundled(warnings::add);
		check("the tooltips load without warnings: " + warnings, warnings.isEmpty());
		List<String> without = data.items().stream().map(DropItem::slug).filter(slug -> !tooltips.containsKey(slug)).toList();
		check("every item has a tooltip, except " + without, without.isEmpty());

		var known = ItemTooltip.load(sample("tooltips"), warnings::add);
		ItemTooltip flakes = known.get("faint_crystalline_flakes");
		List<String> lines = flakes.body().stream().map(ItemTooltip.Row::plain).filter(line -> !line.isEmpty()).toList();
		check("Faint Crystalline Flakes: " + lines, lines.equals(List.of("Finding shards while mining has a 15%",
				"chance to grant 1.1x shards.", "coɴsᴜᴍᴇᴅ ᴡʜᴇɴ ɪᴛ ᴛʀɪɢɢᴇʀs", "coʟʟᴇcᴛoʀ: 5")));
		check("its name's colors", flakes.titleColor(0, 24) != flakes.titleColor(23, 24));
		ItemTooltip sword = known.get("alchemists_sword");
		check("Alchemist's Sword has a box: " + sword.frame(), sword.rarity() == 2 && sword.frame().equals(new ItemTooltip.Frame(6, 7, 153, 2)));
		check("an icon becomes a word", sword.body().stream().anyMatch(row -> row.plain().equals("40 Melee ʙᴀsᴇ sᴛʀᴇɴɢᴛʜ")));

		warnings.clear();
		check("bad tooltips are skipped", ItemTooltip.load(new StringReader("{\"a\": {\"rarity\": 9}, \"b\": 3}"), warnings::add).isEmpty()
				&& ItemTooltip.load(new StringReader("nonsense"), warnings::add).isEmpty() && warnings.size() == 3);
	}

	/** The server's pack of 2026-12-28 moved most icons to the next character. */
	private static void packGlyphs() {
		PackGlyphs glyphs = new PackGlyphs();
		glyphs.read(PackGlyphs.ICONS, new StringReader("{\"providers\":[{\"type\":\"reference\",\"id\":\"nexo:shift\"},"
				+ "{\"type\":\"bitmap\",\"file\":\"minebounds:mobs/mode_melee.png\",\"ascent\":8,\"height\":16,\"chars\":[\"\ua737\"]},"
				+ "{\"type\":\"bitmap\",\"file\":\"minebounds:mobs/mode_melee.png\",\"ascent\":7,\"chars\":[\"\ua73a\"]}]}"));
		check("a moved icon is found at the right height", glyphs.translate("\ua739 x").equals("\ua73a x"));
		check("a pack without all icons isn't used", !glyphs.complete());
	}

	private static void recipes(DropData data) {
		Recipe sword = recipe(data, "Alchemist's Sword");
		check("Alchemist's Sword: " + sword, needs(sword).equals("2 Advanced Forging Steel, 1 Witch's Compound")
				&& sword.about().equals("Melee Weapon · Level 80 to use") && sword.where().equals("Runed Crafting Table"));
		Recipe bomb = recipe(data, "Shard Bomb");
		check("Shard Bomb: " + bomb, needs(bomb).equals("1 Fuse Cord, 2 Saltpeter, 2 Charcoal")
				&& bomb.about().equals("Mine Bomb · 30 minutes") && bomb.where().equals("Boomer, Wardenfall · -42, 118, 333"));
		check("Bjorn, who has no shop, has a place", recipe(data, "Masterwork Copper Plating").where().equals("Bjorn, Wardenfall · 76, 117, 252"));
		check("a cooked food", needs(recipe(data, "Salmon")).equals("1 Raw Salmon"));
		check("a Masterwork plating", needs(recipe(data, "Masterwork Copper Plating")).equals("1 Copper Plating"));
		check("a trap", needs(recipe(data, "Bug Net")).equals("2 Coarse Hair, 1 Trampled Branch"));
		check("bought, not made", data.recipeFor(data.item("basic_thread")) == null);
		Drop thread = data.mobsThatDrop(data.item("basic_thread")).getFirst();
		check("Basic Thread is sold: " + thread, thread.mob().name().equals("Hela") && thread.rarity() == Rarity.SOLD
				&& thread.odds().equals("1,000 Gems") && thread.mob().region().equals("Tailor · Wardenfall")
				&& thread.mob().places().getFirst().coordinates().equals("-46, 117, 287"));
		check("no recipe for a drop", data.recipeFor(data.item("mystic_ash")) == null);
	}

	private static void pets(DropData data) {
		Pet dragon = data.pet("fire_dragon");
		check("Fire Dragon: " + dragon, dragon.values().size() == 20 && dragon.values().getFirst().equals("0.75")
				&& dragon.values().getLast().equals("15") && dragon.egg().name().equals("Fire Dragon Egg")
				&& dragon.about().equals("Ultra Rare pet · Egg hatches in 48 hours")
				&& dragon.table().equals("Enchant Proc Boost by level (%)") && dragon.same().equals(List.of("purple_fire_dragon")));
		check("Jasper sells seven pets", data.pets().stream().filter(pet -> pet.seller() != null
				&& pet.seller().name().equals("Jasper")).count() == 7);
		check("Lava Golem", data.pet("lava_golem").about().startsWith("Hyper Rare pet")
				&& data.pet("lava_golem").table().equals("Mines Opened Above Your Rank by level"));
	}

	private static Recipe recipe(DropData data, String makes) {
		return data.recipes().stream().filter(recipe -> recipe.makes().name().equals(makes)).findFirst().orElseThrow();
	}

	private static String needs(Recipe recipe) {
		return recipe.materials().stream().map(need -> need.count() + " " + need.item().name()).collect(Collectors.joining(", "));
	}

	private static List<String> mobs(DropData data, DropItem item, Rarity rarity) {
		return data.mobsThatDrop(item).stream().filter(drop -> drop.rarity() == rarity)
				.map(drop -> drop.mob().name()).sorted().collect(Collectors.toList());
	}

	private static boolean has(DropData data, Mob mob, String item, Rarity rarity) {
		return data.dropsOf(mob).stream().anyMatch(drop -> drop.item().name().equals(item) && drop.rarity() == rarity);
	}

	private static void oddsByPlace() {
		Mob boss = new Mob("boss", "Boss", 0, "", Mob.Kind.BOSS, List.of(new Place("D1 Door", 39, 52, -651), new Place("D3 Door", -70, 25, -680)), null, "");
		Drop doors = new Drop(boss, null, Rarity.RARE, "1 in 100", List.of(new Drop.At("D1 Door", ""), new Drop.At("D3 Door", "1 in 100")));
		check("each door has its odds: " + doors.placeLines(), doors.oddsAreByPlace() && doors.placeLines().equals(
				List.of("D1 Door: 39, 52, -651 (doesn't drop)", "D3 Door: -70, 25, -680 (1 in 100)")));
		Drop strengths = new Drop(boss, null, Rarity.RARE, "1 in 50 to 150", List.of(new Drop.At("Strength 5", "1 in 150")));
		check("odds that aren't by door get their own lines", !strengths.oddsAreByPlace()
				&& strengths.oddsLines().equals(List.of("Strength 5: 1 in 150"))
				&& strengths.placeLines().getFirst().equals("D1 Door: 39, 52, -651"));
	}

	private static void odds() {
		double before = 0;

		for (String odds : List.of("Always", "Almost Always", "1 in 1.2", "1 in 12", "1 in 40 to 100", "1 in 1,218", "", "often")) {
			double oneIn = new Drop(null, null, Rarity.COMMON, odds, List.of()).oneIn();
			check("'" + odds + "' sorts in its place", oneIn > before || odds.equals("often") && oneIn == before);
			before = oneIn;
		}
	}

	private static void names(DropData data) {
		NameMatcher matcher = new NameMatcher(data.items());

		for (String name : List.of("Mystic Ash", "§a§lMystic Ash§r", "\uE012 Mystic Ash", "mystic  ash x16", "16x Mystic Ash",
				"Mystic Ash (32)", "✦ Mystic Ash ✦")) {
			DropItem found = matcher.find(name);
			check("matches " + name, found != null && found.name().equals("Mystic Ash"));
		}

		for (String name : List.of("", "\uE012", "Mystic Ashes", "Mystic", "Greater Mystic Ash", "x16")) {
			check("does not match '" + name + "'", matcher.find(name) == null);
		}

		NameMatcher twins = new NameMatcher(List.of(new DropItem("a", "Twin", "", List.of()), new DropItem("b", "§cTwin", "", List.of()),
				new DropItem("c", "Other", "", List.of())));
		check("two items with one name match nothing", twins.find("Twin") == null);
		check("names that disagree match nothing", new NameMatcher(List.of(new DropItem("a", "One", "", List.of()),
				new DropItem("b", "Two", "", List.of()))).find("One", "Two") == null);
	}

	private static void badData() {
		for (String json : List.of("", "not json", "[]", "{}", "{\"items\":5,\"mobs\":null}")) {
			List<String> warnings = new ArrayList<>();
			DropData data = DropData.load(new StringReader(json), warnings::add);
			check("bad data only warns: " + json, !warnings.isEmpty() && data.items().isEmpty());
		}

		List<String> warnings = new ArrayList<>();
		DropData data = DropData.load(new StringReader("""
				{"items":[{"slug":"ok","name":"Ok"},{"slug":"Bad Slug","name":"x"},7],
				 "mobs":[{"slug":"m","name":"M","level":null,"region":null,"places":[{"name":"P","at":[1,2]},{"name":"Q","at":[1,-2,3]}],"drops":[
				   {"item":"ok","rarity":"rare"},{"item":"gone","rarity":"rare"},{"item":"ok","rarity":"mythic"}]}],
				 "npcs":[],"recipes":[{"makes":"ok","count":1,"station":"S","from":[{"item":"gone","count":1}]},
				   {"makes":"ok","count":1,"station":"S","from":[]},{"makes":"ok","count":1,"station":"S","from":[{"item":"ok","count":0}]},
				   {"makes":"ok","count":2,"station":"S","from":[{"item":"ok","count":3}]}],
				 "pets":[{"slug":"p","name":"P"}]}
				"""), warnings::add);
		check("good entries survive bad ones: " + warnings, warnings.size() == 9 && data.pets().isEmpty() && data.recipes().size() == 1
				&& data.items().size() == 1
				&& data.mobs().size() == 1 && data.mobsThatDrop(data.item("ok")).size() == 1
				&& data.mob("m").places().equals(List.of(new Place("Q", 1, -2, 3))));
	}

	private static void check(String what, boolean ok) {
		if (!ok) {
			throw new AssertionError(what);
		}
	}
}
