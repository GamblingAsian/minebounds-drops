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
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** The bundled wiki data. An entry that cannot be used is skipped with a warning; loading never throws. */
public final class DropData {
	public static final String FILE = "/mineboundsdrops/drops.json";

	private static final Comparator<Drop> MOB_ORDER = Comparator.comparingDouble(Drop::oneIn)
			.thenComparingInt(drop -> drop.mob().level() > 0 ? drop.mob().level() : Integer.MAX_VALUE)
			.thenComparing(drop -> drop.mob().name());
	private static final Comparator<Drop> ITEM_ORDER = Comparator.comparingDouble(Drop::oneIn)
			.thenComparing(drop -> drop.item().name());

	private final Map<String, DropItem> items = new LinkedHashMap<>();
	private final Map<String, Mob> mobs = new LinkedHashMap<>();
	private final Map<String, List<Drop>> byItem = new LinkedHashMap<>();
	private final Map<String, List<Drop>> byMob = new LinkedHashMap<>();

	private DropData() { }

	public static DropData loadBundled(Consumer<String> warn) {
		try (InputStream in = DropData.class.getResourceAsStream(FILE)) {
			if (in == null) {
				warn.accept("The drop data is missing from the mod's jar");
				return new DropData();
			}

			return load(new InputStreamReader(in, StandardCharsets.UTF_8), warn);
		} catch (Exception e) {
			warn.accept("Could not read the drop data: " + e);
			return new DropData();
		}
	}

	public static DropData load(Reader reader, Consumer<String> warn) {
		DropData data = new DropData();

		try {
			JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
			each(root, "items", warn, entry -> data.addItem(entry, warn));
			each(root, "mobs", warn, entry -> data.addMob(entry, warn));
		} catch (RuntimeException e) {
			warn.accept("Could not read the drop data: " + e);
		}

		data.byItem.values().forEach(drops -> drops.sort(MOB_ORDER));
		data.byMob.values().forEach(drops -> drops.sort(ITEM_ORDER));
		return data;
	}

	private static void each(JsonObject parent, String key, Consumer<String> warn, Consumer<JsonObject> action) {
		if (!(parent.get(key) instanceof JsonArray array)) {
			warn.accept("The drop data has no list called " + key);
			return;
		}

		for (JsonElement element : array) {
			try {
				action.accept(element.getAsJsonObject());
			} catch (RuntimeException e) {
				warn.accept("Skipped a bad entry in " + key + ": " + element + " (" + e.getMessage() + ")");
			}
		}
	}

	private void addItem(JsonObject json, Consumer<String> warn) {
		DropItem item = new DropItem(slug(json, "slug"), text(json, "name"), optional(json, "fallback"));

		if (items.putIfAbsent(item.slug(), item) != null) {
			warn.accept("Skipped a second item with the slug " + item.slug());
		}
	}

	private void addMob(JsonObject json, Consumer<String> warn) {
		JsonElement level = json.get("level");
		Mob mob = new Mob(slug(json, "slug"), text(json, "name"),
				level == null || level.isJsonNull() ? 0 : level.getAsInt(), optional(json, "region"),
				"boss".equals(optional(json, "kind")), places(json, warn), optional(json, "fallback"));

		if (mobs.putIfAbsent(mob.slug(), mob) != null) {
			warn.accept("Skipped a second mob with the slug " + mob.slug());
			return;
		}

		each(json, "drops", warn, entry -> {
			DropItem item = items.get(text(entry, "item"));
			Rarity rarity = Rarity.byId(text(entry, "rarity"));

			if (item == null || rarity == null) {
				warn.accept("Skipped a drop of " + mob.name() + " with an unknown item or rarity: " + entry);
				return;
			}

			Drop drop = new Drop(mob, item, rarity, optional(entry, "odds"));
			byItem.computeIfAbsent(item.slug(), slug -> new ArrayList<>()).add(drop);
			byMob.computeIfAbsent(mob.slug(), slug -> new ArrayList<>()).add(drop);
		});
	}

	private static List<Place> places(JsonObject json, Consumer<String> warn) {
		List<Place> places = new ArrayList<>();

		if (json.has("places")) {
			each(json, "places", warn, entry -> {
				JsonArray at = entry.getAsJsonArray("at");
				places.add(new Place(text(entry, "name"), at.get(0).getAsInt(), at.get(1).getAsInt(), at.get(2).getAsInt()));
			});
		}

		return List.copyOf(places);
	}

	/** Slugs become part of texture and page ids, which allow only these characters. */
	private static String slug(JsonObject json, String key) {
		String slug = text(json, key);

		if (!slug.matches("[a-z0-9_.-]+")) {
			throw new IllegalArgumentException("bad slug " + slug);
		}

		return slug;
	}

	private static String text(JsonObject json, String key) {
		String text = optional(json, key);

		if (text.isBlank()) {
			throw new IllegalArgumentException("no " + key);
		}

		return text;
	}

	private static String optional(JsonObject json, String key) {
		JsonElement value = json.get(key);
		return value == null || value.isJsonNull() ? "" : value.getAsString();
	}

	public Collection<DropItem> items() {
		return Collections.unmodifiableCollection(items.values());
	}

	public Collection<Mob> mobs() {
		return Collections.unmodifiableCollection(mobs.values());
	}

	/** Null if there is no such item. */
	public DropItem item(String slug) {
		return items.get(slug);
	}

	/** Null if there is no such mob. */
	public Mob mob(String slug) {
		return mobs.get(slug);
	}

	/** Best odds first, then lowest level. */
	public List<Drop> mobsThatDrop(DropItem item) {
		return Collections.unmodifiableList(byItem.getOrDefault(item.slug(), List.of()));
	}

	/** Best odds first, then by name. */
	public List<Drop> dropsOf(Mob mob) {
		return Collections.unmodifiableList(byMob.getOrDefault(mob.slug(), List.of()));
	}
}
