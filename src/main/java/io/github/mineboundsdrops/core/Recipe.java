package io.github.mineboundsdrops.core;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * How one item is made. MineBounds' recipes have no shape, only materials.
 *
 * @param station where or by whom it is made
 * @param place where the NPC that makes it stands, or null for a station that players use themselves
 * @param kind the wiki's word for what it makes, such as "Potion". Can be empty
 * @param level level needed to use the result, or 0
 * @param note price or time. Can be empty
 */
public record Recipe(DropItem makes, int count, String station, @Nullable Place place, String kind, int level, String note, List<Material> materials) {
	public record Material(DropItem item, int count) {
	}

	/** Such as "Melee Weapon · Level 80 to use" or "Mine Bomb · 45 minutes". */
	public String about() {
		String use = level > 0 ? "Level " + level + " to use" : "";
		return join(join(kind, use), note);
	}

	/** Such as "Boomer, Wardenfall · -42, 118, 333". */
	public String where() {
		return join(station, place == null ? "" : place.coordinates());
	}

	private static String join(String a, String b) {
		return a.isEmpty() || b.isEmpty() ? a + b : a + " · " + b;
	}
}
