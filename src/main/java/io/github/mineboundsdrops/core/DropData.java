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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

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

	/** By the slug of what they make. The wiki has one recipe for each item at most. */
	private final Map<String, Recipe> recipes = new LinkedHashMap<>();
	private final Set<String> materials = new HashSet<>();
	private final Map<String, Pet> pets = new LinkedHashMap<>();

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
			each(root, "npcs", warn, entry -> data.addMob(entry, warn));
			each(root, "recipes", warn, entry -> data.addRecipe(entry, warn));
			each(root, "pets", warn, entry -> data.addPet(entry, warn));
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
		DropItem item = new DropItem(slug(json, "slug"), text(json, "name"), optional(json, "fallback"), strings(json, "sources"));

		if (items.putIfAbsent(item.slug(), item) != null) {
			warn.accept("Skipped a second item with the slug " + item.slug());
		}
	}

	private void addMob(JsonObject json, Consumer<String> warn) {
		JsonElement level = json.get("level");
		Mob mob = new Mob(slug(json, "slug"), text(json, "name"),
				level == null || level.isJsonNull() ? 0 : level.getAsInt(), optional(json, "region"),
				kind(json), places(json, warn), defense(json), optional(json, "fallback"));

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

			List<Drop.At> by = new ArrayList<>();

			if (entry.has("by")) {
				each(entry, "by", warn, at -> by.add(new Drop.At(text(at, "name"), optional(at, "odds"))));
			}

			Drop drop = new Drop(mob, item, rarity, optional(entry, "odds"), List.copyOf(by));
			byItem.computeIfAbsent(item.slug(), slug -> new ArrayList<>()).add(drop);
			byMob.computeIfAbsent(mob.slug(), slug -> new ArrayList<>()).add(drop);
		});
	}

	/** A recipe with a material missing would mislead, so it is skipped as a whole. */
	private void addRecipe(JsonObject json, Consumer<String> warn) {
		List<Recipe.Material> needs = new ArrayList<>();

		for (JsonElement element : json.getAsJsonArray("from")) {
			JsonObject need = element.getAsJsonObject();
			needs.add(new Recipe.Material(known(need, "item"), count(need)));
		}

		if (needs.isEmpty()) {
			throw new IllegalArgumentException("no materials");
		}

		JsonElement level = json.get("level");
		Recipe recipe = new Recipe(known(json, "makes"), count(json), text(json, "station"),
				json.has("at") ? place(text(json, "station"), json) : null, optional(json, "kind"),
				level == null || level.isJsonNull() ? 0 : level.getAsInt(), optional(json, "note"), List.copyOf(needs));

		if (recipes.putIfAbsent(recipe.makes().slug(), recipe) != null) {
			warn.accept("Skipped a second recipe for " + recipe.makes().name());
			return;
		}

		needs.forEach(need -> materials.add(need.item().slug()));
	}

	private void addPet(JsonObject json, Consumer<String> warn) {
		List<String> values = strings(json, "values");

		if (values.isEmpty()) {
			throw new IllegalArgumentException("no values");
		}

		JsonElement hatch = json.get("hatch");
		Mob seller = json.has("seller") ? mobs.get(text(json, "seller")) : null;

		if (json.has("seller") && seller == null) {
			throw new IllegalArgumentException("unknown seller " + json.get("seller"));
		}

		Pet pet = new Pet(slug(json, "slug"), text(json, "name"), text(json, "rarity"), text(json, "ability"),
				text(json, "stat"), text(json, "unit"), values, text(json, "lasts"), text(json, "get"),
				hatch == null ? 0 : hatch.getAsInt(), json.has("egg") ? known(json, "egg") : null, seller,
				strings(json, "same"), optional(json, "fallback"));

		if (pets.putIfAbsent(pet.slug(), pet) != null) {
			warn.accept("Skipped a second pet with the slug " + pet.slug());
		}
	}

	/** Empty if there is no such list. */
	private static List<String> strings(JsonObject json, String key) {
		List<String> strings = new ArrayList<>();

		if (json.has(key)) {
			json.getAsJsonArray(key).forEach(element -> strings.add(element.getAsString()));
		}

		return List.copyOf(strings);
	}

	private DropItem known(JsonObject json, String key) {
		DropItem item = items.get(text(json, key));

		if (item == null) {
			throw new IllegalArgumentException("unknown item " + json.get(key));
		}

		return item;
	}

	private static int count(JsonObject json) {
		int count = json.get("count").getAsInt();

		if (count < 1) {
			throw new IllegalArgumentException("bad count " + count);
		}

		return count;
	}

	private static Mob.Kind kind(JsonObject json) {
		return switch (optional(json, "kind")) {
			case "boss" -> Mob.Kind.BOSS;
			case "npc" -> Mob.Kind.NPC;
			default -> Mob.Kind.MOB;
		};
	}

	private static List<Place> places(JsonObject json, Consumer<String> warn) {
		List<Place> places = new ArrayList<>();

		if (json.has("places")) {
			each(json, "places", warn, entry -> places.add(place(text(entry, "name"), entry)));
		}

		return List.copyOf(places);
	}

	private static Place place(String name, JsonObject json) {
		JsonArray at = json.getAsJsonArray("at");
		return new Place(name, at.get(0).getAsInt(), at.get(1).getAsInt(), at.get(2).getAsInt());
	}

	/** Null if the data has none. */
	private static @Nullable Defense defense(JsonObject json) {
		return json.get("defense") instanceof JsonObject defense
				? new Defense(text(defense, "melee"), text(defense, "ranged"), text(defense, "magic")) : null;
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

	/** Mobs, bosses and NPCs with a shop. */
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

	public Collection<Recipe> recipes() {
		return Collections.unmodifiableCollection(recipes.values());
	}

	public Collection<Pet> pets() {
		return Collections.unmodifiableCollection(pets.values());
	}

	/** Null if there is no such pet. */
	public Pet pet(String slug) {
		return pets.get(slug);
	}

	/** Null if the wiki has no recipe for this item. */
	public Recipe recipeFor(DropItem item) {
		return recipes.get(item.slug());
	}

	/** Whether a recipe needs this item. */
	public boolean isMaterial(DropItem item) {
		return materials.contains(item.slug());
	}

	/** Every way to get it but recipes. Shops first, then the best odds, then the lowest level. */
	public List<Drop> mobsThatDrop(DropItem item) {
		return Collections.unmodifiableList(byItem.getOrDefault(item.slug(), List.of()));
	}

	/** Best odds first, then by name. */
	public List<Drop> dropsOf(Mob mob) {
		return Collections.unmodifiableList(byMob.getOrDefault(mob.slug(), List.of()));
	}
}
