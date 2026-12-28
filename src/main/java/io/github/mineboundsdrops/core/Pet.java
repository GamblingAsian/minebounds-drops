package io.github.mineboundsdrops.core;

import java.util.List;

/**
 * A MineBounds pet, identified by its wiki slug.
 *
 * @param rarity the wiki's word, such as "Ultra Rare"
 * @param ability what it does, in the wiki's words
 * @param stat what grows with its level, such as "Shard Find Amount"
 * @param unit such as "%" or "HP"
 * @param values the stat at level 1, 2 and so on, without the unit
 * @param lasts how long its energy lasts when full, such as "100 shard finds"
 * @param get how to get it, in the wiki's words
 * @param hatchHours 0 for a pet that has no egg
 * @param egg null for a pet that has no egg
 * @param seller the NPC that sells it, or null
 * @param same slugs of the pets with the same ability and another look
 * @param fallbackIcon id of the vanilla item drawn when there is no picture
 */
public record Pet(String slug, String name, String rarity, String ability, String stat, String unit, List<String> values,
		String lasts, String get, int hatchHours, DropItem egg, Mob seller, List<String> same, String fallbackIcon) {
	/** Such as "Ultra Rare pet · Egg hatches in 36 hours". */
	public String about() {
		return rarity + " pet" + (hatchHours > 0 ? " · Egg hatches in " + hatchHours + " hours" : "");
	}

	/** Such as "Shard Find Amount by level (%)". A longer unit only repeats the name of the stat. */
	public String table() {
		return stat + " by level" + (unit.length() > 2 ? "" : " (" + unit + ")");
	}

	/** The ability in lines that are short enough for a tooltip. */
	public List<String> shortLines() {
		return List.of(ability.replaceAll("(.{1,45})(?: |$)", "$1\n").split("\n"));
	}
}
