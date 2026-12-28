package io.github.mineboundsdrops;

import io.github.mineboundsdrops.core.Drop;
import io.github.mineboundsdrops.core.DropData;
import io.github.mineboundsdrops.core.DropItem;
import io.github.mineboundsdrops.core.Mob;
import io.github.mineboundsdrops.core.NameMatcher;
import io.github.mineboundsdrops.core.Place;
import io.github.mineboundsdrops.core.Rarity;
import io.github.mineboundsdrops.core.Versions;
import java.io.StringReader;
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
		names(data);
		odds();
		badData();
		check("versions", Versions.isNewer("1.10.0", "1.9.2") && !Versions.isNewer("1.0.0", "1.0.0")
				&& !Versions.isNewer("junk", "1.0.0"));
	}

	private static void bundled(DropData data) {
		// 117 mobs on the wiki when this was written, plus bosses.
		check("mobs: " + data.mobs().size(), data.mobs().size() >= 117);

		DropItem ash = data.items().stream().filter(item -> item.name().equals("Mystic Ash")).findFirst().orElseThrow();
		check("Mystic Ash Common", mobs(data, ash, Rarity.COMMON).equals(
				List.of("Illusioner", "Skeletal Acolyte", "Skeletal Magus", "Skeletal Sorcerer", "Vex")));
		check("Mystic Ash Uncommon", mobs(data, ash, Rarity.UNCOMMON).equals(List.of("Evoker", "Lich", "Witch")));
		check("Mystic Ash has no other mobs", data.mobsThatDrop(ash).size() == 8);
		check("Mystic Ash is best from Vex", data.mobsThatDrop(ash).getFirst().mob().name().equals("Vex"));

		Mob miner = data.mobs().stream().filter(mob -> mob.name().equals("Zombie Miner")).findFirst().orElseThrow();
		check("Zombie Miner is " + miner.place(), miner.level() == 3 && miner.region().equals("Amethyst Forest"));
		check("Zombie Miner's first place", miner.places().getFirst().equals(new Place("Forest Camp", 394, 88, 335)));
		check("Zombie Miner drops", has(data, miner, "Tattered Ore Bag", Rarity.COMMON)
				&& has(data, miner, "Sewer Key", Rarity.VERY_RARE));

		for (DropItem item : data.items()) {
			List<Drop> drops = data.mobsThatDrop(item);
			check("someone drops " + item.name(), !drops.isEmpty());
			check(item.name() + " has odds for every mob", drops.stream().allMatch(drop -> Double.isFinite(drop.oneIn())));

			for (int i = 1; i < drops.size(); i++) {
				Drop a = drops.get(i - 1);
				Drop b = drops.get(i);
				check(item.name() + " is sorted", a.oneIn() < b.oneIn() || a.oneIn() == b.oneIn()
						&& (b.mob().level() == 0 || a.mob().level() > 0 && a.mob().level() <= b.mob().level()));
			}
		}
	}

	private static List<String> mobs(DropData data, DropItem item, Rarity rarity) {
		return data.mobsThatDrop(item).stream().filter(drop -> drop.rarity() == rarity)
				.map(drop -> drop.mob().name()).sorted().collect(Collectors.toList());
	}

	private static boolean has(DropData data, Mob mob, String item, Rarity rarity) {
		return data.dropsOf(mob).stream().anyMatch(drop -> drop.item().name().equals(item) && drop.rarity() == rarity);
	}

	private static void odds() {
		double before = 0;

		for (String odds : List.of("Always", "Almost Always", "1 in 1.2", "1 in 12", "1 in 40 to 100", "1 in 1,218", "", "often")) {
			double oneIn = new Drop(null, null, Rarity.COMMON, odds).oneIn();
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

		NameMatcher twins = new NameMatcher(List.of(new DropItem("a", "Twin", ""), new DropItem("b", "§cTwin", ""),
				new DropItem("c", "Other", "")));
		check("two items with one name match nothing", twins.find("Twin") == null);
		check("names that disagree match nothing", new NameMatcher(List.of(new DropItem("a", "One", ""),
				new DropItem("b", "Two", ""))).find("One", "Two") == null);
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
				   {"item":"ok","rarity":"rare"},{"item":"gone","rarity":"rare"},{"item":"ok","rarity":"mythic"}]}]}
				"""), warnings::add);
		check("good entries survive bad ones: " + warnings, warnings.size() == 5 && data.items().size() == 1
				&& data.mobs().size() == 1 && data.mobsThatDrop(data.item("ok")).size() == 1
				&& data.mob("m").places().equals(List.of(new Place("Q", 1, -2, 3))));
	}

	private static void check(String what, boolean ok) {
		if (!ok) {
			throw new AssertionError(what);
		}
	}
}
