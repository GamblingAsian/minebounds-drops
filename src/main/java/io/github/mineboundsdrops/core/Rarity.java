package io.github.mineboundsdrops.core;

/** The wiki's drop rarities, most common first. */
public enum Rarity {
	COMMON("common", "Common", 0xFF4A4A4A),
	UNCOMMON("uncommon", "Uncommon", 0xFF1F6F1F),
	RARE("rare", "Rare", 0xFF1F4FAF),
	VERY_RARE("very_rare", "Very Rare", 0xFF7A1FA2),
	EXTREMELY_RARE("extremely_rare", "Extremely Rare", 0xFFA84300),
	/** Not a drop: an NPC sells it, and the odds are its price. */
	SOLD("sold", "Sold here", 0xFF8A6A00),
	/** The wiki names the drop but not how rare it is, as on some boss pages. */
	NOT_LISTED("not_listed", "Rarity not listed", 0xFF6A6A6A);

	private final String id;
	private final String label;
	private final int color;

	Rarity(String id, String label, int color) {
		this.id = id;
		this.label = label;
		this.color = color;
	}

	public String label() {
		return label;
	}

	/** ARGB, readable on JEI's light background. */
	public int color() {
		return color;
	}

	/** Null for a word that is not a rarity. */
	public static Rarity byId(String id) {
		for (Rarity rarity : values()) {
			if (rarity.id.equals(id)) {
				return rarity;
			}
		}

		return null;
	}
}
