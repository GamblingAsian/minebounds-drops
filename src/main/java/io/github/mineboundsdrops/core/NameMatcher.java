package io.github.mineboundsdrops.core;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Finds the wiki item for the display name of a real item. Only an exact match on the cleaned name counts. */
public final class NameMatcher {
	private static final String COUNT = "[x×]\\s?[0-9][0-9,]*|[0-9][0-9,]*\\s?[x×]";
	private static final String ANY_COUNT = "(?:[(\\[]\\s?(?:" + COUNT + "|[0-9][0-9,]*)\\s?[)\\]]|" + COUNT + ")";

	private final Map<String, DropItem> byName = new HashMap<>();
	/** Names that more than one item has. They match nothing. */
	private final Set<String> ambiguous = new HashSet<>();

	public NameMatcher(Collection<DropItem> items) {
		for (DropItem item : items) {
			String name = clean(item.name());

			if (!name.isEmpty() && byName.putIfAbsent(name, item) != null) {
				ambiguous.add(name);
			}
		}

		ambiguous.forEach(byName::remove);
	}

	/**
	 * @param names versions of one item's display name, such as with and without text in custom fonts
	 * @return the item, or null if nothing matches or the versions point to different items
	 */
	public DropItem find(String... names) {
		DropItem found = null;

		for (String name : names) {
			String clean = clean(name);
			DropItem item = byName.get(clean);

			// The count is only removed when the full name is unknown.
			if (item == null) {
				item = byName.get(withoutCount(clean));
			}

			if (item != null && found != null && !item.equals(found)) {
				return null;
			}

			if (item != null) {
				found = item;
			}
		}

		return found;
	}

	/** Removes color codes, icon characters and extra spaces, and ignores upper case. */
	static String clean(String name) {
		StringBuilder out = new StringBuilder();
		String plain = name.replaceAll("§.", "");

		plain.codePoints().forEach(c -> {
			if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
				out.append(' ');
			} else if (c == '’' || c == '‘') {
				out.append('\'');
			} else {
				switch (Character.getType(c)) {
				case Character.PRIVATE_USE, Character.UNASSIGNED, Character.CONTROL, Character.FORMAT,
						Character.SURROGATE, Character.OTHER_SYMBOL -> { }
				default -> out.appendCodePoint(c);
				}
			}
		});

		return out.toString().replaceAll(" +", " ").strip().toLowerCase(Locale.ROOT);
	}

	private static String withoutCount(String clean) {
		return clean.replaceFirst("^" + ANY_COUNT + " ", "").replaceFirst(" " + ANY_COUNT + "$", "").strip();
	}
}
