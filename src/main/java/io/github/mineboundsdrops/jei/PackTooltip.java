package io.github.mineboundsdrops.jei;

import com.mojang.datafixers.util.Either;
import io.github.mineboundsdrops.MineboundsDropsClient;
import io.github.mineboundsdrops.core.DropItem;
import io.github.mineboundsdrops.core.ItemTooltip;
import io.github.mineboundsdrops.core.ItemTooltip.Bar;
import io.github.mineboundsdrops.core.ItemTooltip.Row;
import io.github.mineboundsdrops.core.ItemTooltip.Rule;
import io.github.mineboundsdrops.core.ItemTooltip.TextFont;
import io.github.mineboundsdrops.core.PackGlyphs;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.tooltip.TooltipComponent;

/**
 * An item's tooltip as it looks in the inventory on the server, drawn with the fonts, icons and frames in the server's
 * resource pack. JEI has room for one component at the top of its own tooltip, and this covers that tooltip's
 * background too.
 */
final class PackTooltip implements ClientTooltipComponent, TooltipComponent {
	private static final int LINE = 10;
	/** Minecraft leaves two pixels free below the first line of a tooltip. */
	private static final int BELOW_FIRST = 2;
	/** From the text to the edge of a tooltip's background picture. */
	private static final int MARGIN = 12;
	/** Every tooltip ends with an empty line. Lines below move this far into it, because the rarest frames are thick. */
	private static final int UP = 6;
	private static final int HEADING = 25;
	private static final int WHITE = 0xFFFFFF;
	private static final String[] STYLES = {"common", "uncommon", "rare", "ur", "hr"};

	private static final Style ICONS = Style.EMPTY.withFont(font("nexo", "glyphs"));
	private static final Style DIGITS = Style.EMPTY.withFont(font("minebounds", "digits"));
	private static final Style TITLE = Style.EMPTY.withFont(font("minebounds", "item_name_raised"));
	private static final Style THIN_TITLE = Style.EMPTY.withFont(font("minebounds", "item_name_thin_raised"));
	private static final Style ULTRA_RARE = Style.EMPTY.withFont(font("nexo", "gifs/ur_pill_raised"));
	private static final Style HYPER_RARE = Style.EMPTY.withFont(font("nexo", "gifs/hr_pill_raised"));

	/** The characters below are those that {@link PackGlyphs} translates to the pack in use. */
	private static PackGlyphs glyphs = new PackGlyphs();

	private static final char TYPE_ICON = '\ua50f';
	private static final char RARITY = '\ua528';
	private static final char PILL = '\ue000';
	private static final int PILL_PICTURES = 10;
	/** The pack's shader shows the one of these pictures whose turn it is, if they have exactly this color. */
	private static final int ANIMATED = 0xFEFEFE;

	/** The pack's shader draws the boxes, lines and bars in place of these glyphs. Their color says how. */
	private static final char BOX_GLYPH = '\ua96a';
	private static final char BAR_GLYPH = '\ua96b';
	private static final char LINE_GLYPH = '\ua96c';
	private static final char WIDE_BAR_GLYPH = '\ua96d';
	private static final int DRAWN = 165;
	private static final int BAR_LEFT = 90;
	private static final int BAR_GREEN = 5;

	private final DropItem item;
	private final ItemTooltip tooltip;
	/** All of the tooltip, which JEI and the categories add lines to until it's drawn. */
	private final List<Either<FormattedText, TooltipComponent>> all;

	PackTooltip(DropItem item, ItemTooltip tooltip, List<Either<FormattedText, TooltipComponent>> all) {
		this.item = item;
		this.tooltip = tooltip;
		this.all = all;
	}

	private static FontDescription font(String pack, String name) {
		return new FontDescription.Resource(Identifier.fromNamespaceAndPath(pack, name));
	}

	/** Finds the icons in the resource pack in use. Returns whether it has everything that this draws with. */
	static boolean load() {
		var resources = Minecraft.getInstance().getResourceManager();
		glyphs = new PackGlyphs();

		for (String font : List.of(PackGlyphs.DEFAULT, PackGlyphs.ICONS)) {
			for (var file : resources.getResourceStack(Identifier.parse(font).withPath(name -> "font/" + name + ".json"))) {
				try (Reader reader = file.openAsReader()) {
					glyphs.read(font, reader);
				} catch (Exception e) {
					MineboundsDropsClient.LOGGER.warn("Could not read the font {} of {}", font, file.sourcePackId(), e);
				}
			}
		}

		return glyphs.complete()
				&& resources.getResource(Identifier.fromNamespaceAndPath("minebounds", "font/item_name_raised.json")).isPresent()
				&& resources.getResource(Identifier.fromNamespaceAndPath("minebounds", "font/digits.json")).isPresent()
				&& resources.getResource(Identifier.fromNamespaceAndPath("minebounds", "textures/gui/sprites/tooltip/common_frame.png")).isPresent();
	}

	/** The same words without the pack. */
	static List<Component> plain(DropItem item, ItemTooltip tooltip) {
		List<Component> lines = new ArrayList<>();
		lines.add(name(item.name(), tooltip, Style.EMPTY));

		for (Row row : tooltip.body()) {
			String text = row.plain();

			if (!text.isEmpty()) {
				lines.add(Component.literal(text).withColor(row.text().stream()
						.filter(run -> run.font() != TextFont.ICON).findFirst().orElseThrow().color()));
			}
		}

		return lines;
	}

	private static MutableComponent name(String name, ItemTooltip tooltip, Style style) {
		MutableComponent text = Component.empty();

		for (int i = 0; i < name.length(); i++) {
			text.append(Component.literal(name.substring(i, i + 1)).withStyle(style.withColor(tooltip.titleColor(i, name.length()))));
		}

		return text;
	}

	@Override
	public int getHeight(Font font) {
		return tooltip.rows() * LINE - UP;
	}

	@Override
	public int getWidth(Font font) {
		return tooltip.width();
	}

	/** Everything is drawn with the text, because pictures would come after the text of the lines below. */
	@Override
	public void extractText(GuiGraphicsExtractor graphics, Font font, int x, int y) {
		background(graphics, font, x, y);
		int top = y + BELOW_FIRST;
		glyph(graphics, font, (char) (TYPE_ICON + tooltip.icon()), Style.EMPTY, WHITE, x, top + LINE);
		graphics.text(font, name(item.name(), tooltip, tooltip.thin() ? THIN_TITLE : TITLE), x + HEADING, top + LINE, color(WHITE), true);

		rarity(graphics, font, x + HEADING, top + 2 * LINE);

		if (tooltip.shape() != null) {
			tooltip.shape().tiles().forEach(tile -> graphics.text(font, Component.literal(glyphs.translate(tile.glyph())), x + tile.x(), y + tile.y(),
					color(tooltip.shape().color()), false));
		}

		if (tooltip.frame() != null) {
			var frame = tooltip.frame();
			glyph(graphics, font, BOX_GLYPH, Style.EMPTY, drawn(frame.plate(), frame.rows(), frame.color()), x - 5, top + frame.row() * LINE);
		}

		for (Row row : tooltip.body()) {
			row(graphics, font, row, x, top + row.row() * LINE);
		}
	}

	private void background(GuiGraphicsExtractor graphics, Font font, int x, int y) {
		int width = 0;
		int height = UP;

		for (Either<FormattedText, TooltipComponent> line : all) {
			width = Math.max(width, line.map(font::width, part -> part instanceof ClientTooltipComponent c ? c.getWidth(font) : 0));
			height += line.map(text -> LINE, part -> part instanceof ClientTooltipComponent c ? c.getHeight(font) : 0);
		}

		for (String part : List.of("_background", "_frame")) {
			graphics.blitSprite(GuiPipeline.TEXTURED, Identifier.fromNamespaceAndPath("minebounds", "tooltip/" + STYLES[tooltip.rarity()] + part),
					x - MARGIN, y - MARGIN, width + 2 * MARGIN, height + 2 * MARGIN);
		}
	}

	private void rarity(GuiGraphicsExtractor graphics, Font font, int x, int y) {
		if (tooltip.rarity() < 3) {
			glyph(graphics, font, (char) (RARITY + tooltip.rarity()), Style.EMPTY, WHITE, x, y);
			return;
		}

		for (int i = 0; i < PILL_PICTURES; i++) {
			glyph(graphics, font, (char) (PILL + i), tooltip.rarity() == 3 ? ULTRA_RARE : HYPER_RARE, ANIMATED, x, y);
		}
	}

	private static void row(GuiGraphicsExtractor graphics, Font font, Row row, int x, int y) {
		if (row.rule() != Rule.NONE) {
			int kind = row.rule() == Rule.PLAIN ? 0 : row.rule() == Rule.DIAMOND ? 1 : 2 + row.gap();
			glyph(graphics, font, LINE_GLYPH, Style.EMPTY, drawn(128 + kind, 0, row.color()), x, y);
		}

		if (row.bar() != Bar.NONE) {
			boolean wide = row.bar() == Bar.WIDE_EMPTY || row.bar() == Bar.WIDE_FULL;
			boolean full = row.bar() == Bar.FULL || row.bar() == Bar.WIDE_FULL;
			glyph(graphics, font, wide ? WIDE_BAR_GLYPH : BAR_GLYPH, Style.EMPTY, drawn(full ? 255 : 0, 0, BAR_GREEN), wide ? x : x + BAR_LEFT, y);
		}

		row.text().forEach(run -> {
			Style style = switch (run.font()) {
				case DEFAULT -> Style.EMPTY;
				case ITALIC -> Style.EMPTY.withItalic(true);
				case DIGITS -> DIGITS;
				case ICON -> run.serverFont() ? ICONS : Style.EMPTY;
			};
			graphics.text(font, Component.literal(run.font() == TextFont.ICON ? glyphs.translate(run.text()) : run.text()).withStyle(style), x + run.x(), y + (row.lower() ? 2 : 0),
					color(run.color()), run.font() != TextFont.ICON);
		});
	}

	private static void glyph(GuiGraphicsExtractor graphics, Font font, char glyph, Style style, int color, int x, int y) {
		graphics.text(font, Component.literal(glyphs.translate(String.valueOf(glyph))).withStyle(style), x, y, color(color), false);
	}

	private static int drawn(int size, int rows, int accent) {
		return size << 16 | (128 + (rows << 3) + accent) << 8 | DRAWN;
	}

	private static int color(int rgb) {
		return 0xFF000000 | rgb;
	}
}
