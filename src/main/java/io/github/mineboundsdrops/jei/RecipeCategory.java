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

/** Three lines of text, then the materials in a row, an arrow and the result. */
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
		return SLOTS_Y + SLOT + 2;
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

	@Override
	public void setRecipe(IRecipeLayoutBuilder builder, Recipe recipe, IFocusGroup focuses) {
		for (int i = 0; i < recipe.materials().size(); i++) {
			Recipe.Material material = recipe.materials().get(i);
			amount(builder.addInputSlot(2 + i * SLOT, SLOTS_Y).add(WikiIngredient.ITEM_TYPE, material.item())
					.setStandardSlotBackground(), material.count());
		}

		amount(builder.addOutputSlot(arrowX(recipe) + ARROW_WIDTH + ARROW_GAP + 1, SLOTS_Y)
				.add(WikiIngredient.ITEM_TYPE, recipe.makes()).setStandardSlotBackground(), recipe.count());
	}

	private static void amount(IRecipeSlotBuilder slot, int count) {
		if (count > 1) {
			slot.setOverlay(new Amount(count), 0, 0)
					.addRichTooltipCallback((view, tooltip) -> tooltip.add(Component.literal("Amount: " + count)));
		}
	}

	@Override
	public void createRecipeExtras(IRecipeExtrasBuilder builder, Recipe recipe, IFocusGroup focuses) {
		builder.addRecipeArrow().setPosition(arrowX(recipe), SLOTS_Y);
	}

	@Override
	public void draw(Recipe recipe, IRecipeSlotsView slots, GuiGraphicsExtractor graphics, double mouseX, double mouseY) {
		Font font = Minecraft.getInstance().font;
		graphics.text(font, recipe.makes().name(), 1, 2, DARK, false);
		graphics.text(font, recipe.about(), 1, 12, GRAY, false);
		graphics.text(font, recipe.where(), 1, 22, GRAY, false);
	}

	/** A number in the corner of a slot, like the one on a stack of items. */
	private record Amount(int count) implements IDrawable {
		@Override
		public int getWidth() {
			return 16;
		}

		@Override
		public int getHeight() {
			return 16;
		}

		@Override
		public void draw(GuiGraphicsExtractor graphics, int x, int y) {
			Font font = Minecraft.getInstance().font;
			String text = Integer.toString(count);
			graphics.text(font, text, x + 17 - font.width(text), y + 9, 0xFFFFFFFF, true);
		}
	}
}
