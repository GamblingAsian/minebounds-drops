package io.github.mineboundsdrops.core;

import java.util.ArrayList;
import java.util.List;

/**
 * A MineBounds mob or boss, identified by its wiki slug.
 *
 * @param level 0 when the wiki does not state one
 * @param region empty when the wiki does not state one
 * @param places empty when the wiki gives no coordinates
 * @param fallbackIcon id of the vanilla item drawn when there is no picture
 */
public record Mob(String slug, String name, int level, String region, boolean boss, List<Place> places,
		String fallbackIcon) {
	/** For example "Level 3 · Amethyst Forest". */
	public String place() {
		List<String> parts = new ArrayList<>();

		if (boss) {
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
