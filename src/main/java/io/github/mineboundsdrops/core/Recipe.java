package io.github.mineboundsdrops.core;

import java.util.List;

/**
 * How one item is made. MineBounds' recipes have no shape, only materials.
 *
 * @param station where or by whom it is made
 * @param kind the wiki's word for what it makes, such as "Potion". Can be empty
 * @param level level needed to use the result, or 0
 * @param note price or time. Can be empty
 */
public record Recipe(DropItem makes, int count, String station, String kind, int level, String note, List<Material> materials) {
	public record Material(DropItem item, int count) {
	}

	/** Such as "Melee Weapon · Level 80 to use". */
	public String about() {
		String use = level > 0 ? "Level " + level + " to use" : "";
		return join(kind, use);
	}

	/** Such as "Boomer, Wardenfall · 45 minutes". */
	public String where() {
		return join(station, note);
	}

	private static String join(String a, String b) {
		return a.isEmpty() || b.isEmpty() ? a + b : a + " · " + b;
	}
}
