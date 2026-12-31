package io.github.mineboundsdrops.core;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One way to get an item: from a mob, or for a price from an NPC. Rarity and odds belong to the pair: one item can be Common from one mob and Uncommon from another.
 *
 * @param odds the wiki's own words, such as "1 in 1.4", "1 in 40 to 100" or "Always". Empty when the wiki gives none. For {@link Rarity#SOLD}
 *             it is the price, such as "4 for 2,000 Gems"
 * @param by the odds for each door, strength or Delve level. Empty when they are the same everywhere
 */
public record Drop(Mob mob, DropItem item, Rarity rarity, String odds, List<At> by) {
	/**
	 * @param name such as "D3 Door", which is then also the name of one of the mob's places, or "Strength 5" or "Delve Level 3"
	 * @param odds empty when it doesn't drop there
	 */
	public record At(String name, String odds) {
		public String text() {
			return odds.isEmpty() ? "doesn't drop" : odds;
		}
	}

	private static final Pattern ONE_IN = Pattern.compile("1 in ([\\d,]+(?:\\.\\d+)?)(?: to [\\d,.]+)?");

	/** Whether {@link #placeLines} already says all of the odds. */
	public boolean oddsAreByPlace() {
		return !by.isEmpty() && by.stream().allMatch(at -> mob.places().stream().anyMatch(place -> place.name().equals(at.name())));
	}

	/** The mob's places, with the odds next to each door: "D3 Door: -70, 25, -680 (1 in 100)". */
	public List<String> placeLines() {
		return mob.places().stream().map(place -> place.name() + ": " + place.coordinates() + by.stream()
				.filter(at -> at.name().equals(place.name())).findFirst().map(at -> " (" + at.text() + ")").orElse("")).toList();
	}

	/** Such as "Strength 5: 1 in 150". */
	public List<String> oddsLines() {
		return by.stream().map(at -> at.name() + ": " + at.text()).toList();
	}

	/** For sorting: 0 for a sale, 4 for "1 in 4", and the better end of a range. Infinite when the odds are missing or unreadable. */
	public double oneIn() {
		if (rarity == Rarity.SOLD) {
			return 0;
		}

		if (odds.equals("Always")) {
			return 1;
		}

		if (odds.equals("Almost Always")) {
			return Math.nextUp(1.0);
		}

		Matcher matcher = ONE_IN.matcher(odds);
		return matcher.matches() ? Double.parseDouble(matcher.group(1).replace(",", "")) : Double.POSITIVE_INFINITY;
	}
}
