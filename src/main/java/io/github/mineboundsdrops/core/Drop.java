package io.github.mineboundsdrops.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rarity and odds belong to the pair: one item can be Common from one mob and Uncommon from another.
 *
 * @param odds the wiki's own words, such as "1 in 1.4", "1 in 40 to 100" or "Always". Empty when the wiki gives none
 */
public record Drop(Mob mob, DropItem item, Rarity rarity, String odds) {
	private static final Pattern ONE_IN = Pattern.compile("1 in ([\\d,]+(?:\\.\\d+)?)(?: to [\\d,.]+)?");

	/** For sorting: 4 for "1 in 4", and the better end of a range. Infinite when the odds are missing or unreadable. */
	public double oneIn() {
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
