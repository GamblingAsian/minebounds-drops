package io.github.mineboundsdrops.jei;

import io.github.mineboundsdrops.MineboundsDropsClient;
import io.github.mineboundsdrops.core.DropItem;
import io.github.mineboundsdrops.core.Mob;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/**
 * Draws items with the models in MineBounds' own resource pack, which the server sends to every player. The pack names
 * its item models after the same ids as the wiki, so nothing from the pack is copied into this mod. Without the pack,
 * and for mobs, which have no picture in it, a vanilla item is drawn.
 */
final class Icons {
	/** Vanilla models, and the parts of animated mobs. */
	private static final Set<String> NOT_ITEMS = Set.of("minecraft", "modelengine");
	private static final List<String> WIKI_ONLY_PREFIXES = List.of("bomb_", "reinforcement_");
	private static final String FOLDER = "items/";
	private static final String JSON = ".json";

	/** Item id in the pack, without its folders, to the model's full id. */
	private static final Map<String, Identifier> MODELS = new HashMap<>();
	private static final Map<String, ItemStack> ICONS = new HashMap<>();

	private Icons() { }

	/** Called when JEI starts and after resource packs change. */
	static void reload() {
		MODELS.clear();
		ICONS.clear();

		for (Identifier file : Minecraft.getInstance().getResourceManager()
				.listResources("items", id -> id.getPath().endsWith(JSON) && !NOT_ITEMS.contains(id.getNamespace())).keySet()) {
			String path = file.getPath().substring(FOLDER.length(), file.getPath().length() - JSON.length());

			// See-through versions of items, drawn where one is missing.
			if (path.contains("ghost/")) {
				continue;
			}

			Identifier model = Identifier.fromNamespaceAndPath(file.getNamespace(), path);
			// The same id can exist in more than one folder. The least nested one is the item itself.
			MODELS.merge(path.substring(path.lastIndexOf('/') + 1), model, Icons::simpler);
		}
	}

	private static Identifier simpler(Identifier a, Identifier b) {
		int nesting = Long.compare(a.getPath().chars().filter(c -> c == '/').count(),
				b.getPath().chars().filter(c -> c == '/').count());
		return nesting < 0 || nesting == 0 && a.compareTo(b) <= 0 ? a : b;
	}

	/** Whether the resource pack has a picture for this item. */
	static boolean inPack(DropItem item) {
		return model(item) != null;
	}

	private static @Nullable Identifier model(DropItem item) {
		Identifier model = MODELS.get(item.slug());

		// The wiki puts a kind in front of a few ids that the pack doesn't have, such as bomb_shard_bomb.
		for (String kind : WIKI_ONLY_PREFIXES) {
			if (model == null && item.slug().startsWith(kind)) {
				model = MODELS.get(item.slug().substring(kind.length()));
			}
		}

		return model;
	}

	static void draw(GuiGraphicsExtractor graphics, DropItem item, int x, int y) {
		graphics.fakeItem(ICONS.computeIfAbsent("item/" + item.slug(), key -> {
			ItemStack stack = vanilla(item.fallbackIcon());
			Identifier model = model(item);

			if (model != null) {
				stack.set(DataComponents.ITEM_MODEL, model);
			}

			return stack;
		}), x, y);
	}

	static void draw(GuiGraphicsExtractor graphics, Mob mob, int x, int y) {
		graphics.fakeItem(ICONS.computeIfAbsent("mob/" + mob.slug(), key -> vanilla(mob.fallbackIcon())), x, y);
	}

	private static ItemStack vanilla(String id) {
		Identifier parsed = Identifier.tryParse(id);
		Item item = parsed == null ? Items.AIR : BuiltInRegistries.ITEM.getOptional(parsed).orElse(Items.AIR);

		if (item == Items.AIR) {
			MineboundsDropsClient.LOGGER.warn("No vanilla item called '{}' to use as an icon", id);
			item = Items.PAPER;
		}

		return new ItemStack(item);
	}
}
