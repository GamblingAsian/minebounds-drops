package io.github.mineboundsdrops.jei;

import io.github.mineboundsdrops.core.Defense;
import io.github.mineboundsdrops.core.Drop;
import io.github.mineboundsdrops.core.DropItem;
import io.github.mineboundsdrops.core.Mob;
import io.github.mineboundsdrops.core.Place;
import io.github.mineboundsdrops.core.Rarity;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.types.IRecipeType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/**
 * A heading with one item or mob, and a scrolling list with a row for each drop. {@code S} is what the page is about
 * and {@code R} is what its rows link to.
 *
 * <p>Only the heading is registered for lookups. The rows are display-only, so a click on one opens that entry's own
 * page and not every page it appears on.
 */
final class DropCategory<S, R> implements IRecipeCategory<DropPage<S>> {
	/** Fits the longest mob name with its level and odds. */
	private static final int WIDTH = 276;
	private static final int TEXT_RIGHT = WIDTH - DropList.BAR - 2;
	private static final int TEXT_X = 22;
	private static final int DARK = 0xFF303030;
	private static final int GRAY = 0xFF5A5A5A;

	private final IRecipeType<DropPage<S>> recipeType;
	private final Component title;
	private final IDrawable icon;
	private final WikiIngredient<S> subject;
	private final WikiIngredient<R> linked;
	private final Function<Drop, R> link;
	private final Function<DropPage<S>, String> summary;
	/** What follows the name on a row's first line, and the left end of its second. */
	private final Function<Drop, String> level;
	private final Function<Drop, String> region;
	/** Room for the lines about a mob: its place, coordinates and, in the heading, Defense. */
	final int headerHeight;
	final int rowHeight;

	private DropCategory(IRecipeType<DropPage<S>> recipeType, String title, IDrawable icon, WikiIngredient<S> subject,
			WikiIngredient<R> linked, Function<Drop, R> link, Function<DropPage<S>, String> summary,
			Function<Drop, String> level, Function<Drop, String> region, int headerHeight, int rowHeight) {
		this.recipeType = recipeType;
		this.title = Component.translatable(title);
		this.icon = icon;
		this.subject = subject;
		this.linked = linked;
		this.link = link;
		this.summary = summary;
		this.level = level;
		this.region = region;
		this.headerHeight = headerHeight;
		this.rowHeight = rowHeight;
	}

	/** "Where to Get It": every mob that drops one item, and before them every NPC that sells it. */
	static DropCategory<DropItem, Mob> ofItem(IGuiHelper gui) {
		return new DropCategory<>(MineboundsJeiPlugin.ITEM_PAGES, "mineboundsdrops.category.item",
				gui.createDrawableItemStack(new ItemStack(Items.COMPASS)), WikiIngredient.ITEM, WikiIngredient.MOB, Drop::mob,
				DropCategory::sources,
				drop -> drop.mob().level() > 0 ? "Lv " + drop.mob().level() : "",
				drop -> drop.mob().region().isEmpty() && drop.mob().kind() == Mob.Kind.BOSS ? "Boss" : drop.mob().region(), 24, 30);
	}

	/** Everything that one mob drops or one NPC sells. */
	static DropCategory<Mob, DropItem> ofMob(IGuiHelper gui) {
		return new DropCategory<>(MineboundsJeiPlugin.MOB_PAGES, "mineboundsdrops.category.mob",
				gui.createDrawableItemStack(new ItemStack(Items.CHEST)), WikiIngredient.MOB, WikiIngredient.ITEM, Drop::item,
				page -> page.subject().place(), drop -> "", drop -> split(drop)[1], 44, 20);
	}

	/** Such as "Sold by Hela · Dropped by 8 mobs". */
	private static String sources(DropPage<DropItem> page) {
		List<String> sellers = page.rows().stream().filter(drop -> drop.rarity() == Rarity.SOLD)
				.map(drop -> drop.mob().name()).distinct().toList();
		long mobs = page.rows().stream().filter(drop -> drop.rarity() != Rarity.SOLD).count();
		String sold = sellers.isEmpty() ? "" : "Sold by " + String.join(" and ", sellers);
		String dropped = mobs == 0 ? "" : "Dropped by " + mobs + (mobs == 1 ? " mob" : " mobs");
		return sold.isEmpty() && dropped.isEmpty() ? "No mob drops it" : sold + (sold.isEmpty() || dropped.isEmpty() ? "" : " · ") + dropped;
	}

	@Override
	public IRecipeType<DropPage<S>> getRecipeType() {
		return recipeType;
	}

	@Override
	public Component getTitle() {
		return title;
	}

	@Override
	public int getWidth() {
		return WIDTH;
	}

	@Override
	public int getHeight() {
		return headerHeight + visibleRows() * rowHeight;
	}

	/**
	 * As many rows as fit in JEI's window, which is 76 pixels less than the screen and between 175 and 350 high. JEI uses
	 * 48 of those for its buttons and borders.
	 */
	int visibleRows() {
		int window = Math.clamp(Minecraft.getInstance().getWindow().getGuiScaledHeight() - 76, 175, 350);
		return (window - 48 - headerHeight) / rowHeight;
	}

	@Override
	public IDrawable getIcon() {
		return icon;
	}

	/** Starts with a slash because JEI uses that to mark pages that are not real recipes. */
	@Override
	public Identifier getIdentifier(DropPage<S> page) {
		return subject.getIdentifier(page.subject()).withPrefix("/");
	}

	@Override
	public void setRecipe(IRecipeLayoutBuilder builder, DropPage<S> page, IFocusGroup focuses) {
		IIngredientType<S> subjectType = subject.getIngredientType();
		builder.addOutputSlot(2, 2).add(subjectType, page.subject()).setStandardSlotBackground();

		// Lets U and right-click open the same page as R and left-click, unless they have recipes to show.
		if (!(page.subject() instanceof DropItem item && MineboundsJeiPlugin.DATA.isMaterial(item))) {
			builder.addInvisibleIngredients(RecipeIngredientRole.INPUT).add(subjectType, page.subject());
		}

		for (Drop drop : page.rows()) {
			int above = DropList.iconOffset(rowHeight);
			// DropList puts the slots in place.
			var row = builder.addSlot(RecipeIngredientRole.RENDER_ONLY, 0, 0)
					.add(linked.getIngredientType(), link.apply(drop))
					// The whole row can be clicked, not only the icon.
					.setHoverPadding(above - 1, above, 1, WIDTH - DropList.BAR - 20)
					.addRichTooltipCallback((slot, tooltip) -> rarityLines(drop).forEach(line -> tooltip.add(Component.literal(line))));

			if (link.apply(drop) instanceof Mob) {
				row.setCustomRenderer(WikiIngredient.MOB_TYPE, WikiIngredient.mobOf(drop));
			}
		}
	}

	/** The end of a row's tooltip. A mob's own part of it already has the odds of each door. */
	List<String> rarityLines(Drop drop) {
		if (drop.rarity() == Rarity.SOLD) {
			return List.of("Price: " + drop.odds());
		}

		List<String> lines = new ArrayList<>();
		lines.add("Drop rarity: " + drop.rarity().label()
				+ (drop.odds().isEmpty() || drop.oddsAreByPlace() ? "" : " (" + drop.odds() + ")"));

		if (!(link.apply(drop) instanceof Mob && drop.oddsAreByPlace())) {
			lines.addAll(drop.oddsLines());
		}

		return lines;
	}

	@Override
	public void createRecipeExtras(IRecipeExtrasBuilder builder, DropPage<S> page, IFocusGroup focuses) {
		List<IRecipeSlotDrawable> slots = builder.getRecipeSlots().getSlots(RecipeIngredientRole.RENDER_ONLY);
		DropList list = new DropList(slots, (graphics, index, y) -> drawRow(graphics, page.rows().get(index), y),
				headerHeight, rowHeight, WIDTH, visibleRows());
		builder.addSlottedWidget(list, slots);
		builder.addInputHandler(list);
	}

	@Override
	public void draw(DropPage<S> page, IRecipeSlotsView slots, GuiGraphicsExtractor graphics, double mouseX, double mouseY) {
		Font font = Minecraft.getInstance().font;
		int corner = page.subject() instanceof Mob mob && mob.kind() != Mob.Kind.NPC ? drawDefense(graphics, font, mob.defense()) : 0;
		left(graphics, font, subject.getDisplayName(page.subject()), 2, DARK, corner);
		left(graphics, font, summary.apply(page), 12, GRAY, corner);

		if (page.subject() instanceof Mob mob) {
			List<String> lines = coordinates(font, mob, corner, 2);

			for (int i = 0; i < lines.size(); i++) {
				left(graphics, font, lines.get(i), 22 + i * 10, GRAY, corner);
			}
		}

		if (page.rows().isEmpty()) {
			List<String> lines = page.subject() instanceof DropItem item && !item.sources().isEmpty() ? item.sources()
					: List.of("The wiki lists no drops");

			for (int i = 0; i < lines.size(); i++) {
				left(graphics, font, lines.get(i), headerHeight + 6 + i * 10, GRAY, 0);
			}
		}
	}

	/**
	 * The mob's Defense in the top right corner, with the numbers under each other.
	 *
	 * @return how wide it is
	 */
	private static int drawDefense(GuiGraphicsExtractor graphics, Font font, @Nullable Defense defense) {
		List<String> styles = defense == null ? List.of("Not on the wiki") : List.of("Melee", "Ranged", "Magic");
		List<String> values = defense == null ? List.of("") : List.of(defense.melee(), defense.ranged(), defense.magic());
		int gap = defense == null ? 0 : 6;
		int width = styles.stream().mapToInt(font::width).max().orElseThrow() + gap + values.stream().mapToInt(font::width).max().orElseThrow();
		graphics.text(font, "Defense", TEXT_RIGHT - width, 2, DARK, false);

		for (int i = 0; i < styles.size(); i++) {
			graphics.text(font, styles.get(i), TEXT_RIGHT - width, 12 + i * 10, GRAY, false);
			right(graphics, font, values.get(i), 12 + i * 10, DARK);
		}

		return width;
	}

	/** The odds or price, and what stands in brackets after it: "400 MineBucks (30 minutes)" is a price and a time. */
	private static String[] split(Drop drop) {
		int bracket = drop.odds().indexOf(" (");
		return bracket < 0 ? new String[] {drop.odds(), ""}
				: new String[] {drop.odds().substring(0, bracket), drop.odds().substring(bracket + 2, drop.odds().length() - 1)};
	}

	/** First line: name, level and odds. Second line: region and rarity. Third line, for mobs: coordinates. */
	private void drawRow(GuiGraphicsExtractor graphics, Drop drop, int y) {
		Font font = Minecraft.getInstance().font;
		String levelText = level.apply(drop);
		// A shop's rows have an empty second line, so long item names keep more room.
		String odds = link.apply(drop) instanceof DropItem ? split(drop)[0] : drop.odds();
		int levelWidth = levelText.isEmpty() ? 0 : font.width(levelText) + 4;
		int nameEnd = left(graphics, font, linked.getDisplayName(link.apply(drop)), y + 2, DARK, levelWidth + font.width(odds));
		graphics.text(font, levelText, nameEnd + 4, y + 2, GRAY, false);
		right(graphics, font, odds, y + 2, DARK);

		String rarity = drop.rarity().label();
		left(graphics, font, region.apply(drop), y + 11, GRAY, font.width(rarity));
		right(graphics, font, rarity, y + 11, drop.rarity().color());

		if (link.apply(drop) instanceof Mob mob) {
			left(graphics, font, coordinates(font, mob, 0, 1).getFirst(), y + 20, GRAY, 0);
		}
	}

	/** As many places as fit on the lines. The tooltip has all of them, with their names. */
	static List<String> coordinates(Font font, Mob mob, int reserved, int lines) {
		List<String> places = mob.places().stream().map(Place::coordinates).toList();

		for (int shown = places.size(); shown > 0; shown--) {
			List<String> parts = new ArrayList<>(places.subList(0, shown));

			if (shown < places.size()) {
				parts.add("+" + (places.size() - shown) + " more");
			}

			List<String> wrapped = wrap(font, parts, room(reserved));

			if (wrapped.size() <= lines || shown == 1) {
				return wrapped;
			}
		}

		return List.of("Coordinates not on the wiki");
	}

	private static List<String> wrap(Font font, List<String> parts, int room) {
		List<String> lines = new ArrayList<>();

		for (String part : parts) {
			String longer = lines.isEmpty() ? part : lines.getLast() + " · " + part;

			if (lines.isEmpty() || font.width(longer) > room) {
				lines.add(part);
			} else {
				lines.set(lines.size() - 1, longer);
			}
		}

		return lines;
	}

	/** Pixels for text on the left when something {@code reserved} pixels wide is on the right. */
	private static int room(int reserved) {
		return TEXT_RIGHT - TEXT_X - (reserved > 0 ? reserved + 4 : 0);
	}

	/**
	 * Shortens text that would run into {@code reserved} pixels on the right. The tooltip has the full name.
	 *
	 * @return where the text ends
	 */
	private static int left(GuiGraphicsExtractor graphics, Font font, String text, int y, int color, int reserved) {
		int room = room(reserved);

		if (font.width(text) > room) {
			text = font.plainSubstrByWidth(text, room - font.width("...")) + "...";
		}

		graphics.text(font, text, TEXT_X, y, color, false);
		return TEXT_X + font.width(text);
	}

	private static void right(GuiGraphicsExtractor graphics, Font font, String text, int y, int color) {
		graphics.text(font, text, TEXT_RIGHT - font.width(text), y, color, false);
	}
}
