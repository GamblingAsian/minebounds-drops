package io.github.mineboundsdrops.jei;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import io.github.mineboundsdrops.MineboundsDropsClient;
import io.github.mineboundsdrops.core.Drop;
import io.github.mineboundsdrops.core.DropItem;
import io.github.mineboundsdrops.core.ItemTooltip;
import io.github.mineboundsdrops.core.Mob;
import io.github.mineboundsdrops.core.Pet;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.rendering.IIngredientRenderContext;
import mezz.jei.api.ingredients.subtypes.UidContext;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.TooltipFlag;
import org.jspecify.annotations.Nullable;

/**
 * Tells JEI how to name, compare, draw and save one kind of wiki entry. Entries are told apart by wiki slug, so they
 * never merge with vanilla items or with each other.
 */
final class WikiIngredient<T> implements IIngredientHelper<T>, IIngredientRenderer<T> {
	static final IIngredientType<DropItem> ITEM_TYPE = type("item", DropItem.class);
	static final IIngredientType<Mob> MOB_TYPE = type("mob", Mob.class);
	static final IIngredientType<Pet> PET_TYPE = type("pet", Pet.class);

	static final WikiIngredient<DropItem> ITEM = new WikiIngredient<>(ITEM_TYPE, "item", DropItem::slug, DropItem::name,
			WikiIngredient::origin, Icons::draw);
	static final WikiIngredient<Mob> MOB = new WikiIngredient<>(MOB_TYPE, "mob", Mob::slug, Mob::name,
			WikiIngredient::whereabouts, Icons::draw);
	static final WikiIngredient<Pet> PET = new WikiIngredient<>(PET_TYPE, "pet", Pet::slug, Pet::name,
			WikiIngredient::ability, Icons::draw);

	@FunctionalInterface
	private interface Painter<T> {
		void draw(GuiGraphicsExtractor graphics, T ingredient, int x, int y);
	}

	private final IIngredientType<T> type;
	private final String kind;
	private final Function<T, String> slug;
	private final Function<T, String> name;
	private final Function<T, List<String>> details;
	private final Painter<T> painter;

	private WikiIngredient(IIngredientType<T> type, String kind, Function<T, String> slug, Function<T, String> name,
			Function<T, List<String>> details, Painter<T> painter) {
		this.type = type;
		this.kind = kind;
		this.slug = slug;
		this.name = name;
		this.details = details;
		this.painter = painter;
	}

	private static <T> IIngredientType<T> type(String kind, Class<T> type) {
		return new IIngredientType<>() {
			@Override
			public String getUid() {
				return MineboundsDropsClient.MOD_ID + ":" + kind;
			}

			@Override
			public Class<? extends T> getIngredientClass() {
				return type;
			}
		};
	}

	private static List<String> origin(DropItem item) {
		List<String> lines = new ArrayList<>(List.of("MineBounds item"));
		lines.addAll(item.sources());
		return lines;
	}

	/** Level and region, then every place with its coordinates. */
	private static List<String> whereabouts(Mob mob) {
		List<String> lines = new ArrayList<>();
		lines.add(mob.place());
		mob.places().forEach(place -> lines.add(place.name() + ": " + place.coordinates()));
		return lines;
	}

	/** A mob in the list of one item: its places have that item's odds next to them. */
	static IIngredientRenderer<Mob> mobOf(Drop drop) {
		return new WikiIngredient<>(MOB_TYPE, "mob", Mob::slug, Mob::name, mob -> {
			List<String> lines = new ArrayList<>(List.of(mob.place()));
			lines.addAll(drop.placeLines());
			return lines;
		}, Icons::draw);
	}

	private static List<String> ability(Pet pet) {
		List<String> lines = new ArrayList<>(List.of("MineBounds pet"));
		lines.addAll(pet.shortLines());
		return lines;
	}

	/** Saves bookmarks by slug. A slug that a later version no longer has is dropped by JEI. */
	Codec<T> codec(Function<String, @Nullable T> bySlug) {
		return Codec.STRING.comapFlatMap(saved -> {
			T found = bySlug.apply(saved);
			return found == null ? DataResult.error(() -> "Unknown MineBounds " + kind + " " + saved) : DataResult.success(found);
		}, slug);
	}

	@Override
	public IIngredientType<T> getIngredientType() {
		return type;
	}

	@Override
	public String getDisplayName(T ingredient) {
		return name.apply(ingredient);
	}

	/** With the kind, because JEI's list keeps one entry for each id, and Chicken is both an item and a mob. */
	@Override
	public Object getUid(T ingredient, UidContext context) {
		return kind + "/" + slug.apply(ingredient);
	}

	@Override
	public Identifier getIdentifier(T ingredient) {
		return MineboundsDropsClient.id(kind + "/" + slug.apply(ingredient));
	}

	@Override
	public T copyIngredient(T ingredient) {
		return ingredient;
	}

	@Override
	public String getErrorInfo(@Nullable T ingredient) {
		return "MineBounds " + kind + " " + (ingredient == null ? "null" : slug.apply(ingredient));
	}

	@Override
	@SuppressWarnings("removal")
	public void render(GuiGraphicsExtractor graphics, T ingredient) {
		painter.draw(graphics, ingredient, 0, 0);
	}

	@Override
	public void render(GuiGraphicsExtractor graphics, T ingredient, int x, int y, IIngredientRenderContext context) {
		painter.draw(graphics, ingredient, x, y);
	}

	/** On the server an item looks as it does in the inventory. JEI searches the plain one below. */
	@Override
	public void getTooltip(ITooltipBuilder tooltip, T ingredient, Item.TooltipContext context, @Nullable Player player, TooltipFlag flag) {
		if (ingredient instanceof DropItem item && MineboundsJeiPlugin.TOOLTIPS.get(item.slug()) instanceof ItemTooltip look && Icons.hasTooltips()) {
			tooltip.add(new PackTooltip(item, look, tooltip.getLines()));
			item.sources().forEach(line -> tooltip.add(Component.literal(line).withStyle(ChatFormatting.GRAY)));
			return;
		}

		tooltip.addAll(getTooltip(ingredient, context, player, flag));
	}

	@Override
	public List<Component> getTooltip(T ingredient, Item.TooltipContext context, @Nullable Player player, TooltipFlag flag) {
		List<Component> lines = new ArrayList<>();

		if (ingredient instanceof DropItem item && MineboundsJeiPlugin.TOOLTIPS.get(item.slug()) instanceof ItemTooltip look) {
			lines.addAll(PackTooltip.plain(item, look));
		} else {
			lines.add(Component.literal(name.apply(ingredient)));
		}

		for (String line : details.apply(ingredient)) {
			lines.add(Component.literal(line).withStyle(ChatFormatting.GRAY));
		}

		return lines;
	}
}
