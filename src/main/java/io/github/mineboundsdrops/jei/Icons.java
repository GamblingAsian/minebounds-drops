package io.github.mineboundsdrops.jei;

import io.github.mineboundsdrops.MineboundsDropsClient;
import io.github.mineboundsdrops.core.DropItem;
import io.github.mineboundsdrops.core.Mob;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Draws a 16x16 icon: the picture for the slug if the mod or a resource pack has one, or else a vanilla item. */
final class Icons {
	private static final Map<Identifier, Boolean> PICTURES = new HashMap<>();
	private static final Map<String, ItemStack> FALLBACKS = new HashMap<>();

	private Icons() { }

	/** Resource packs can add or remove pictures. */
	static void reload() {
		PICTURES.clear();
	}

	static void draw(GuiGraphicsExtractor graphics, DropItem item, int x, int y) {
		draw(graphics, "item", item.slug(), item.fallbackIcon(), x, y);
	}

	static void draw(GuiGraphicsExtractor graphics, Mob mob, int x, int y) {
		draw(graphics, "mob", mob.slug(), mob.fallbackIcon(), x, y);
	}

	private static void draw(GuiGraphicsExtractor graphics, String kind, String slug, String fallback, int x, int y) {
		Identifier picture = MineboundsDropsClient.id("textures/gui/" + kind + "/" + slug + ".png");

		if (PICTURES.computeIfAbsent(picture,
				id -> Minecraft.getInstance().getResourceManager().getResource(id).isPresent())) {
			// Giving 16x16 as the texture size scales a picture of any size to fit.
			graphics.blit(GuiPipeline.TEXTURED, picture, x, y, 0, 0, 16, 16, 16, 16);
		} else {
			graphics.fakeItem(FALLBACKS.computeIfAbsent(fallback, Icons::vanilla), x, y);
		}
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
