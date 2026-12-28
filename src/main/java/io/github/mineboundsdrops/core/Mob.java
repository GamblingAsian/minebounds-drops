package io.github.mineboundsdrops.core;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Someone that items come from: a MineBounds mob, boss or shopkeeper, identified by its wiki slug.
 *
 * @param level 0 when the wiki does not state one
 * @param region empty when the wiki does not state one. For an NPC also what it is, such as "Tailor · Wardenfall"
 * @param places empty when the wiki gives no coordinates
 * @param defense null when the wiki does not state it, and for NPCs
 * @param fallbackIcon id of the vanilla item drawn when there is no picture
 */
public record Mob(String slug, String name, int level, String region, Kind kind, List<Place> places,
		@Nullable Defense defense, String fallbackIcon) {
	public enum Kind {
		MOB, BOSS, NPC
	}

	/** For example "Level 3 · Amethyst Forest". */
	public String place() {
		List<String> parts = new ArrayList<>();

		if (kind == Kind.BOSS) {
			parts.add("Boss");
		}

		if (level > 0) {
			parts.add("Level " + level);
		}

		if (!region.isEmpty()) {
			parts.add(region);
		}

		return String.join(" · ", parts);
	}
}
