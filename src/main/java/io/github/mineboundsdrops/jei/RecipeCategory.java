package io.github.mineboundsdrops.jei;

import io.github.mineboundsdrops.MineboundsDropsClient;
import io.github.mineboundsdrops.core.Recipe;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.IRecipeSlotBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.types.IRecipeType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Three lines of text, then the materials in a row with their amounts below them, an arrow and the result. */
final class RecipeCategory implements IRecipeCategory<Recipe> {
	/** Fits the longest potion name. */
	static final int WIDTH = 240;
	private static final int SLOT = 18;
	private static final int SLOTS_Y = 34;
	private static final int ARROW_GAP = 5;
	private static final int ARROW_WIDTH = 22;
	private static final int DARK = 0xFF303030;
	private static final int GRAY = 0xFF5A5A5A;

	private final IDrawable icon;

	RecipeCategory(IGuiHelper gui) {
		icon = gui.createDrawableItemStack(new ItemStack(Items.CRAFTING_TABLE));
	}

	@Override
	public IRecipeType<Recipe> getRecipeType() {
		return MineboundsJeiPlugin.RECIPES;
	}

	@Override
	public Component getTitle() {
		return Component.translatable("mineboundsdrops.category.recipe");
	}

	@Override
	public int getWidth() {
		return WIDTH;
	}

	@Override
	public int getHeight() {
		return SLOTS_Y + SLOT + 11;
	}

	@Override
	public IDrawable getIcon() {
		return icon;
	}

	/** Starts with a slash because JEI uses that to mark pages that are not real recipes. */
	@Override
	public Identifier getIdentifier(Recipe recipe) {
		return MineboundsDropsClient.id("/recipe/" + recipe.makes().slug());
	}

	private static int arrowX(Recipe recipe) {
		return 1 + recipe.materials().size() * SLOT + ARROW_GAP;
	}

	private static int resultX(Recipe recipe) {
		return arrowX(recipe) + ARROW_WIDTH + ARROW_GAP + 1;
	}

	@Override
	public void setRecipe(IRecipeLayoutBuilder builder, Recipe recipe, IFocusGroup focuses) {
		for (int i = 0; i < recipe.materials().size(); i++) {
			Recipe.Material material = recipe.materials().get(i);
			amount(builder.addInputSlot(2 + i * SLOT, SLOTS_Y).add(WikiIngredient.ITEM_TYPE, material.item())
					.setStandardSlotBackground(), material.count());
		}

		amount(builder.addOutputSlot(resultX(recipe), SLOTS_Y)
				.add(WikiIngredient.ITEM_TYPE, recipe.makes()).setStandardSlotBackground(), recipe.count());
	}

	private static void amount(IRecipeSlotBuilder slot, int count) {
		if (count > 1) {
			slot.addRichTooltipCallback((view, tooltip) -> tooltip.add(Component.literal("Amount: " + count)));
		}
	}

	@Override
	public void createRecipeExtras(IRecipeExtrasBuilder builder, Recipe recipe, IFocusGroup focuses) {
		builder.addRecipeArrowWidget().setPosition(arrowX(recipe), SLOTS_Y);
	}

	@Override
	public void draw(Recipe recipe, IRecipeSlotsView slots, GuiGraphicsExtractor graphics, double mouseX, double mouseY) {
		Font font = Minecraft.getInstance().font;
		graphics.text(font, recipe.makes().name(), 1, 2, DARK, false);
		graphics.text(font, recipe.about(), 1, 12, GRAY, false);
		graphics.text(font, recipe.where(), 1, 22, GRAY, false);

		for (int i = 0; i < recipe.materials().size(); i++) {
			drawAmount(graphics, font, recipe.materials().get(i).count(), 2 + i * SLOT);
		}

		drawAmount(graphics, font, recipe.count(), resultX(recipe));
	}

	/** Under the slot, because white numbers on top of pale icons can't be read. */
	private static void drawAmount(GuiGraphicsExtractor graphics, Font font, int count, int slotX) {
		String text = Integer.toString(count);
		graphics.text(font, text, slotX + 8 - (font.width(text) - 1) / 2, SLOTS_Y + SLOT + 1, DARK, false);
	}
}
