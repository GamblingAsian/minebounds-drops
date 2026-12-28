package io.github.mineboundsdrops.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the icons of the tooltips in the server's resource pack. The pack numbers its icons automatically, so any update
 * of it can give them other characters. The mod and its data name them by the characters they had on 2026-12-28, when the
 * data was made, and this translates those to the pack in use.
 */
public final class PackGlyphs {
	public static final String DEFAULT = "minecraft:default";
	public static final String ICONS = "nexo:glyphs";

	/**
	 * A picture with one or more icons.
	 *
	 * @param ascent how high it's drawn. The pack has some pictures more than once, at different heights
	 * @param first the first icon's character in the mod
	 */
	private record Sheet(String font, String file, int ascent, char first, int count) { }

	private static final List<Sheet> SHEETS = List.of(
			new Sheet(DEFAULT, "minebounds:icons/purpleexcla.png", 7, '\ua453', 1),
			new Sheet(DEFAULT, "minebounds:icons/redexcla.png", 7, '\ua454', 1),
			new Sheet(DEFAULT, "minebounds:icons/yellowexcla.png", 7, '\ua456', 1),
			new Sheet(DEFAULT, "minebounds:tooltip/item_type_icons.png", 18, '\ua50f', 25),
			new Sheet(DEFAULT, "minebounds:tooltip/rarity_tag_raised.png", 16, '\ua528', 3),
			new Sheet(DEFAULT, "minebounds:tooltip/v2/frame.png", 7, '\ua96a', 1),
			new Sheet(DEFAULT, "minebounds:tooltip/v2/bar.png", 5, '\ua96b', 1),
			new Sheet(DEFAULT, "minebounds:tooltip/v2/line.png", 5, '\ua96c', 1),
			new Sheet(DEFAULT, "minebounds:tooltip/v2/bar_wide.png", 5, '\ua96d', 1),
			new Sheet(DEFAULT, "minebounds:tooltip/utility_shape.png", 17, '\ua9c6', 32),
			new Sheet(ICONS, "minebounds:icons/scoreboard-gems.png", 6, '\ua45b', 1),
			new Sheet(ICONS, "minebounds:icons/scoreboard-level.png", 6, '\ua45f', 1),
			new Sheet(ICONS, "minebounds:mobs/mode_ranged.png", 7, '\ua738', 1),
			new Sheet(ICONS, "minebounds:mobs/mode_melee.png", 7, '\ua739', 1),
			new Sheet(ICONS, "minebounds:mobs/mode_magic.png", 7, '\ua73a', 1),
			new Sheet(ICONS, "minebounds:ranks/prison_ranks.png", 7, '\ua8f2', 26));

	private final Map<Character, Character> current = new HashMap<>();

	/** Reads one file of a font, such as {@link #DEFAULT}. Files read later win, like packs do. */
	public void read(String font, Reader file) {
		for (JsonElement element : JsonParser.parseReader(file).getAsJsonObject().getAsJsonArray("providers")) {
			JsonObject provider = element.getAsJsonObject();

			if (!provider.has("file") || !provider.has("chars") || !provider.has("ascent")) {
				continue;
			}

			for (Sheet sheet : SHEETS) {
				if (!sheet.font.equals(font) || !sheet.file.equals(provider.get("file").getAsString())
						|| sheet.ascent != provider.get("ascent").getAsInt()) {
					continue;
				}

				StringBuilder icons = new StringBuilder();
				provider.getAsJsonArray("chars").forEach(row -> icons.append(row.getAsString()));

				for (int i = 0; icons.length() == sheet.count && i < sheet.count; i++) {
					current.put((char) (sheet.first + i), icons.charAt(i));
				}
			}
		}
	}

	/** Whether every icon was found. */
	public boolean complete() {
		return current.size() == SHEETS.stream().mapToInt(Sheet::count).sum();
	}

	/** The same text with the characters that its icons have in the pack. */
	public String translate(String text) {
		StringBuilder result = new StringBuilder(text.length());
		text.chars().forEach(c -> result.append((char) current.getOrDefault((char) c, (char) c)));
		return result.toString();
	}
}
