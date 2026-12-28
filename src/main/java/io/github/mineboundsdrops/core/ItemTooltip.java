package io.github.mineboundsdrops.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * An item's tooltip on the server, as text, colors and places. The fonts, icons and boxes come from the server's
 * resource pack.
 *
 * @param rows its height in lines of 10 pixels
 * @param width its width in pixels, without the frame
 * @param rarity 0 for Common to 4 for Hyper Rare
 * @param icon which of the pack's item type icons it has
 * @param title one color for each character of the item's name
 * @param thin whether the name is written in the narrow font
 * @param shape the room that a utility takes in its locker
 */
public record ItemTooltip(int rows, int width, int rarity, int icon, List<Integer> title, boolean thin,
		List<Row> body, @Nullable Frame frame, @Nullable Shape shape) {
	public static final String FILE = "/mineboundsdrops/tooltips.json";
	private static final int RARITIES = 5;
	/** What the icons between words stand for. Other icons only decorate. */
	private static final Map<String, String> ICON_WORDS = Map.of("\ua739", " Melee ", "\ua738", " Ranged ", "\ua73a", " Magic ",
			"\ua45f", " Combat ", "\ua45b", " ", "\ua8f2", " A", "\ua90b", "Z ");

	/** The box around a special ability. Its first line is a plate with the ability's name. */
	public record Frame(int row, int rows, int plate, int color) { }

	/** Pieces that the pack has glyphs for. */
	public record Shape(int color, List<Tile> tiles) { }

	public record Tile(int x, int y, String glyph) { }

	/**
	 * @param lower whether the text sits two pixels lower
	 * @param rule a line across the tooltip, if there is one
	 * @param bar whether there's an empty or a full bar, for charges and durability
	 */
	public record Row(int row, boolean lower, List<Run> text, Rule rule, int color, int gap, Bar bar) {
		/** Without the pack's fonts. Icons are written as words. */
		public String plain() {
			StringBuilder line = new StringBuilder();
			text.forEach(run -> line.append(run.spaced() ? " " : "")
					.append(run.font() == TextFont.ICON ? ICON_WORDS.getOrDefault(run.text(), "") : run.text()));
			return line.toString().strip().replaceAll(" {2,}", " ");
		}
	}

	public enum Rule { NONE, PLAIN, DIAMOND, GAP }

	public enum Bar { NONE, EMPTY, FULL, WIDE_EMPTY, WIDE_FULL }

	/** The letters used in {@link #FILE}. */
	public enum TextFont {
		DEFAULT, ITALIC, DIGITS, ICON;

		private static TextFont of(String letter) {
			return switch (letter) {
				case "d" -> DEFAULT;
				case "i" -> ITALIC;
				case "n" -> DIGITS;
				case "g", "m" -> ICON;
				default -> throw new IllegalArgumentException("unknown font " + letter);
			};
		}
	}

	/**
	 * Words in one color.
	 *
	 * @param x where it starts, from the left
	 * @param serverFont for an icon, whether it's in the pack's own font for icons
	 * @param spaced whether there's room between it and what is before it
	 */
	public record Run(int x, TextFont font, boolean serverFont, int color, String text, boolean spaced) { }

	/** Every tooltip by the item's slug. One that can't be used is skipped with a warning. */
	public static Map<String, ItemTooltip> loadBundled(Consumer<String> warn) {
		try (InputStream in = ItemTooltip.class.getResourceAsStream(FILE)) {
			if (in != null) {
				return load(new InputStreamReader(in, StandardCharsets.UTF_8), warn);
			}

			warn.accept("The tooltips are missing from the mod's jar");
		} catch (Exception e) {
			warn.accept("Could not read the tooltips: " + e);
		}

		return Map.of();
	}

	public static Map<String, ItemTooltip> load(Reader reader, Consumer<String> warn) {
		Map<String, ItemTooltip> tooltips = new HashMap<>();

		try {
			JsonParser.parseReader(reader).getAsJsonObject().entrySet().forEach(entry -> {
				try {
					tooltips.put(entry.getKey(), read(entry.getValue().getAsJsonObject()));
				} catch (RuntimeException e) {
					warn.accept("Skipped the tooltip of " + entry.getKey() + " (" + e.getMessage() + ")");
				}
			});
		} catch (RuntimeException e) {
			warn.accept("Could not read the tooltips: " + e);
		}

		return tooltips;
	}

	private static ItemTooltip read(JsonObject json) {
		int rarity = json.get("rarity").getAsInt();

		if (rarity < 0 || rarity >= RARITIES) {
			throw new IllegalArgumentException("unknown rarity " + rarity);
		}

		List<Integer> title = new ArrayList<>();
		json.getAsJsonArray("title").forEach(color -> title.add(color(color)));

		if (title.isEmpty()) {
			throw new IllegalArgumentException("no color for the name");
		}

		List<Row> body = new ArrayList<>();
		json.getAsJsonArray("body").forEach(row -> body.add(row(row.getAsJsonObject())));
		return new ItemTooltip(json.get("rows").getAsInt(), json.get("width").getAsInt(), rarity,
				json.get("icon").getAsInt(), List.copyOf(title), json.has("thin"), List.copyOf(body),
				json.has("frame") ? frame(json.getAsJsonObject("frame")) : null,
				json.has("shape") ? shape(json.getAsJsonObject("shape")) : null);
	}

	private static Frame frame(JsonObject json) {
		return new Frame(json.get("row").getAsInt(), json.get("rows").getAsInt(), json.get("plate").getAsInt(), json.get("color").getAsInt());
	}

	private static Shape shape(JsonObject json) {
		List<Tile> tiles = new ArrayList<>();
		json.getAsJsonArray("tiles").forEach(element -> {
			JsonArray tile = element.getAsJsonArray();
			tiles.add(new Tile(tile.get(0).getAsInt(), tile.get(1).getAsInt(), tile.get(2).getAsString()));
		});
		return new Shape(color(json.get("color")), List.copyOf(tiles));
	}

	private static Row row(JsonObject json) {
		List<Run> text = new ArrayList<>();

		if (json.has("text")) {
			json.getAsJsonArray("text").forEach(element -> {
				JsonArray run = element.getAsJsonArray();
				String font = run.get(1).getAsString();
				String color = run.get(2).getAsString();
				String words = run.get(3).getAsString();
				text.add(new Run(run.get(0).getAsInt(), TextFont.of(font), font.equals("g"),
						color.isEmpty() ? 0xFFFFFF : color(run.get(2)), words.stripLeading(), words.startsWith(" ")));
			});
		}

		int gap = json.has("gap") ? json.get("gap").getAsInt() : 0;
		Rule rule = json.has("line") ? Rule.PLAIN : !json.has("divider") ? Rule.NONE : json.has("gap") ? Rule.GAP : Rule.DIAMOND;
		Bar bar = json.has("bar") ? json.get("bar").getAsBoolean() ? Bar.FULL : Bar.EMPTY
				: json.has("wide") ? json.get("wide").getAsBoolean() ? Bar.WIDE_FULL : Bar.WIDE_EMPTY : Bar.NONE;
		return new Row(json.get("row").getAsInt(), json.has("low"), List.copyOf(text), rule,
				json.has("divider") ? json.get("divider").getAsInt() : 0, gap, bar);
	}

	private static int color(JsonElement hex) {
		return Integer.parseInt(hex.getAsString(), 16);
	}

	/** The color of one character of a name with this many characters. */
	public int titleColor(int at, int length) {
		if (title.size() == length) {
			return title.get(at);
		}

		int first = title.getFirst();
		int last = title.getLast();
		int color = 0;

		for (int shift = 16; shift >= 0; shift -= 8) {
			int from = first >> shift & 0xFF;
			int to = last >> shift & 0xFF;
			color |= from + Math.round((to - from) * (float) at / Math.max(1, length - 1)) << shift;
		}

		return color;
	}
}
