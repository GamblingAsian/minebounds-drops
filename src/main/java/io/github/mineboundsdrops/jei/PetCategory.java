package io.github.mineboundsdrops.jei;

import io.github.mineboundsdrops.MineboundsDropsClient;
import io.github.mineboundsdrops.core.Pet;
import java.util.List;
import java.util.Objects;
import mezz.jei.api.gui.builder.IIngredientAcceptor;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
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
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * What one pet does, at every level, and how to get it. On the right of the heading are its egg or the NPC that sells
 * it, and the pet with the same ability and another look.
 */
final class PetCategory implements IRecipeCategory<Pet> {
	/** Keeps the longest abilities to three lines. */
	static final int WIDTH = 290;
	/** The most that fits on JEI's smallest page. */
	static final int HEIGHT = 126;
	private static final int SLOT = 18;
	private static final int HEADING = 22;
	private static final int LINE = 9;
	private static final int COLUMNS = 10;
	private static final int DARK = 0xFF303030;
	private static final int GRAY = 0xFF5A5A5A;

	private final IDrawable icon;

	PetCategory(IGuiHelper gui) {
		icon = gui.createDrawableItemStack(new ItemStack(Items.BONE));
	}

	@Override
	public IRecipeType<Pet> getRecipeType() {
		return MineboundsJeiPlugin.PETS;
	}

	@Override
	public Component getTitle() {
		return Component.translatable("mineboundsdrops.category.pet");
	}

	@Override
	public int getWidth() {
		return WIDTH;
	}

	@Override
	public int getHeight() {
		return HEIGHT;
	}

	@Override
	public IDrawable getIcon() {
		return icon;
	}

	/** Starts with a slash because JEI uses that to mark pages that are not real recipes. */
	@Override
	public Identifier getIdentifier(Pet pet) {
		return MineboundsDropsClient.id("/pet/" + pet.slug());
	}

	private static List<Pet> twins(Pet pet) {
		return pet.same().stream().map(MineboundsJeiPlugin.DATA::pet).filter(Objects::nonNull).toList();
	}

	/** Where the slots on the right of the heading start. */
	static int slotsX(Pet pet) {
		return WIDTH - SLOT * (twins(pet).size() + (pet.egg() == null ? 0 : 1) + (pet.seller() == null ? 0 : 1));
	}

	@Override
	public void setRecipe(IRecipeLayoutBuilder builder, Pet pet, IFocusGroup focuses) {
		builder.addOutputSlot(2, 2).add(WikiIngredient.PET_TYPE, pet).setStandardSlotBackground();
		// Lets a click on the egg open this page too, and U and right-click on the pet do the same as R and left-click.
		IIngredientAcceptor<?> input = builder.addInvisibleIngredients(RecipeIngredientRole.INPUT).add(WikiIngredient.PET_TYPE, pet);
		int x = slotsX(pet) + 1;

		if (pet.egg() != null) {
			builder.addInvisibleIngredients(RecipeIngredientRole.OUTPUT).add(WikiIngredient.ITEM_TYPE, pet.egg());
			input.add(WikiIngredient.ITEM_TYPE, pet.egg());
			linked(builder, x, WikiIngredient.ITEM_TYPE, pet.egg(), "Hatches into " + pet.name());
			x += SLOT;
		}

		if (pet.seller() != null) {
			// Right-click on the NPC shows the pets next to the shop.
			input.add(WikiIngredient.MOB_TYPE, pet.seller());
			linked(builder, x, WikiIngredient.MOB_TYPE, pet.seller(), "Sells " + pet.name());
			x += SLOT;
		}

		for (Pet twin : twins(pet)) {
			linked(builder, x, WikiIngredient.PET_TYPE, twin, "Same ability, other look");
			x += SLOT;
		}
	}

	/** Display-only, so that a lookup of what it shows doesn't also find this page. */
	private static <T> void linked(IRecipeLayoutBuilder builder, int x, IIngredientType<T> type, T ingredient, String why) {
		builder.addSlot(RecipeIngredientRole.RENDER_ONLY, x, 2).add(type, ingredient).setStandardSlotBackground()
				.addRichTooltipCallback((slot, tooltip) -> tooltip.add(Component.literal(why)));
	}

	@Override
	public void draw(Pet pet, IRecipeSlotsView slots, GuiGraphicsExtractor graphics, double mouseX, double mouseY) {
		Font font = Minecraft.getInstance().font;
		graphics.text(font, pet.name(), HEADING, 2, DARK, false);
		graphics.text(font, pet.about(), HEADING, 12, GRAY, false);
		// The wiki's texts can grow with any update. Long ones are drawn smaller, so that nothing runs off the page.
		float scale = scale(font, pet);
		int width = (int) (WIDTH / scale);
		graphics.pose().pushMatrix();
		graphics.pose().translate(0, HEADING);
		graphics.pose().scale(scale, scale);
		int y = wrapped(graphics, font, pet.ability(), width, 0, DARK) + 2;
		graphics.text(font, pet.table(), 1, y, GRAY, false);
		y += LINE + 1;

		for (int i = 0; i < pet.values().size(); i++) {
			int top = y + i / COLUMNS * (2 * LINE + 1);
			int left = 1 + i % COLUMNS * (width - 2) / COLUMNS;

			if (i % COLUMNS == 0) {
				graphics.fill(1, top - 1, width - 1, top + LINE - 1, 0x18000000);
			}

			centered(graphics, font, Integer.toString(i + 1), width, left, top, GRAY);
			centered(graphics, font, pet.values().get(i), width, left, top + LINE, DARK);
		}

		y += (pet.values().size() + COLUMNS - 1) / COLUMNS * (2 * LINE + 1);
		y = wrapped(graphics, font, "Full energy lasts: " + pet.lasts(), width, y, GRAY);
		wrapped(graphics, font, pet.get(), width, y, GRAY);
		graphics.pose().popMatrix();
	}

	private static float scale(Font font, Pet pet) {
		float scale = 1;

		while (scale > 0.5F && textHeight(font, pet, scale) > HEIGHT) {
			scale -= 0.05F;
		}

		return scale;
	}

	/** Where the text of this pet's page ends. */
	static int textHeight(Font font, Pet pet) {
		return textHeight(font, pet, scale(font, pet));
	}

	/** Adds up the same steps as in {@link #draw}. */
	private static int textHeight(Font font, Pet pet, float scale) {
		int width = (int) (WIDTH / scale);
		int lines = lines(font, pet.ability(), width).size() + lines(font, "Full energy lasts: " + pet.lasts(), width).size()
				+ lines(font, pet.get(), width).size();
		return HEADING + (int) Math.ceil(scale * (lines * LINE + 2 + LINE + 1 + (pet.values().size() + COLUMNS - 1) / COLUMNS * (2 * LINE + 1)));
	}

	private static List<FormattedCharSequence> lines(Font font, String text, int width) {
		return font.split(Component.literal(text), width - 2);
	}

	/** @return where the next line starts */
	private static int wrapped(GuiGraphicsExtractor graphics, Font font, String text, int width, int y, int color) {
		for (FormattedCharSequence line : lines(font, text, width)) {
			graphics.text(font, line, 1, y, color, false);
			y += LINE;
		}

		return y;
	}

	private static void centered(GuiGraphicsExtractor graphics, Font font, String text, int width, int left, int y, int color) {
		graphics.text(font, text, left + ((width - 2) / COLUMNS - font.width(text) + 1) / 2, y, color, false);
	}
}
