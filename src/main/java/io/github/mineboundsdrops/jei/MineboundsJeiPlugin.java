package io.github.mineboundsdrops.jei;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.mineboundsdrops.MineboundsDropsClient;
import io.github.mineboundsdrops.core.DropData;
import io.github.mineboundsdrops.core.DropItem;
import io.github.mineboundsdrops.core.ItemTooltip;
import io.github.mineboundsdrops.core.Mob;
import io.github.mineboundsdrops.core.NameMatcher;
import io.github.mineboundsdrops.core.Pet;
import io.github.mineboundsdrops.core.Recipe;
import io.github.mineboundsdrops.core.ServerAddress;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.types.IRecipeType;
import mezz.jei.api.registration.IModIngredientRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** Adds the wiki's items, mobs and pets to JEI, with drops, NPC shops and recipes. */
@JeiPlugin
public final class MineboundsJeiPlugin implements IModPlugin {
	static final IRecipeType<DropPage<DropItem>> ITEM_PAGES = pages("item_drops");
	static final IRecipeType<DropPage<Mob>> MOB_PAGES = pages("mob_drops");

	static final IRecipeType<Recipe> RECIPES = IRecipeType.create(MineboundsDropsClient.id("recipes"), Recipe.class);
	static final IRecipeType<Pet> PETS = IRecipeType.create(MineboundsDropsClient.id("pets"), Pet.class);

	static final DropData DATA = DropData.loadBundled(MineboundsDropsClient.LOGGER::warn);
	static final Map<String, ItemTooltip> TOOLTIPS = ItemTooltip.loadBundled(MineboundsDropsClient.LOGGER::warn);
	private static final NameMatcher MATCHER = new NameMatcher(DATA.items());

	/** Null while the player is not in a world. */
	static @Nullable IJeiRuntime runtime;
	/** Whether the current runtime has its Minecraft items and recipes hidden. */
	static boolean minecraftHidden;

	@SuppressWarnings("unchecked")
	private static <T> IRecipeType<DropPage<T>> pages(String path) {
		return IRecipeType.create(MineboundsDropsClient.id(path), (Class<DropPage<T>>) (Class<?>) DropPage.class);
	}

	@Override
	public Identifier getPluginUid() {
		return MineboundsDropsClient.id("drops");
	}

	@Override
	public void registerIngredients(IModIngredientRegistration registration) {
		Icons.reload();
		registration.register(WikiIngredient.ITEM_TYPE, List.copyOf(DATA.items()), WikiIngredient.ITEM, WikiIngredient.ITEM,
				WikiIngredient.ITEM.codec(DATA::item));
		registration.register(WikiIngredient.MOB_TYPE, List.copyOf(DATA.mobs()), WikiIngredient.MOB, WikiIngredient.MOB,
				WikiIngredient.MOB.codec(DATA::mob));
		registration.register(WikiIngredient.PET_TYPE, List.copyOf(DATA.pets()), WikiIngredient.PET, WikiIngredient.PET,
				WikiIngredient.PET.codec(DATA::pet));
	}

	@Override
	public void registerCategories(IRecipeCategoryRegistration registration) {
		var gui = registration.getJeiHelpers().getGuiHelper();
		registration.addRecipeCategories(DropCategory.ofItem(gui), new RecipeCategory(gui), DropCategory.ofMob(gui), new PetCategory(gui));
	}

	@Override
	public void registerRecipes(IRecipeRegistration registration) {
		registration.addRecipes(ITEM_PAGES, DATA.items().stream()
				// An item that is only made has no drops to show. One that is neither has a page that says how to get it.
				.filter(item -> !DATA.mobsThatDrop(item).isEmpty() || DATA.recipeFor(item) == null)
				.map(item -> new DropPage<>(item, DATA.mobsThatDrop(item))).toList());
		registration.addRecipes(RECIPES, List.copyOf(DATA.recipes()));
		registration.addRecipes(MOB_PAGES, DATA.mobs().stream()
				.map(mob -> new DropPage<>(mob, DATA.dropsOf(mob))).toList());
		registration.addRecipes(PETS, List.copyOf(DATA.pets()));
		MineboundsDropsClient.LOGGER.info("Added {} items, {} mobs and NPCs, {} recipes and {} pets to JEI", DATA.items().size(), DATA.mobs().size(),
				DATA.recipes().size(), DATA.pets().size());
	}

	@Override
	public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
		runtime = jeiRuntime;
		// JEI starts anew for every world and server, so hiding never carries over to another one.
		minecraftHidden = false;
		hideMinecraftOnMineBounds();
	}

	/** The pack also tells, for players who join through another address. It can arrive after JEI has started. */
	private static void hideMinecraftOnMineBounds() {
		ServerData server = Minecraft.getInstance().getCurrentServer();

		if (runtime != null && !minecraftHidden
				&& (server != null && ServerAddress.isMineBounds(server.ip) || Icons.isMineBoundsPack())) {
			hideMinecraft(runtime);
		}
	}

	static void hideMinecraft(IJeiRuntime jei) {
		minecraftHidden = true;
		hideMinecraftRecipes(jei);
		jei.getIngredientManager().getRegisteredIngredientTypes().forEach(type -> hideMinecraftIngredients(jei, type));
	}

	/** Takes items, fluids and the like out of JEI's list. MineBounds has its own items, which this mod adds. */
	private static <T> void hideMinecraftIngredients(IJeiRuntime jei, IIngredientType<T> type) {
		List<T> normal = minecraftIngredients(jei, type);

		if (!normal.isEmpty()) {
			jei.getJeiHelpers().getIngredientVisibility().hideIngredients(type, normal, Set.of(UidContext.Ingredient));
			MineboundsDropsClient.LOGGER.info("Hid {} normal Minecraft entries of the kind {}", normal.size(), type.getUid());
		}
	}

	static <T> List<T> minecraftIngredients(IJeiRuntime jei, IIngredientType<T> type) {
		IIngredientHelper<T> helper = jei.getIngredientManager().getIngredientHelper(type);
		return jei.getIngredientManager().getAllIngredients(type).stream()
				.filter(ingredient -> helper.getIdentifier(ingredient).getNamespace().equals(Identifier.DEFAULT_NAMESPACE))
				.toList();
	}

	/** Crafting grids, furnaces, brewing stands and the like make nothing on MineBounds. */
	private static void hideMinecraftRecipes(IJeiRuntime jei) {
		IRecipeManager recipes = jei.getRecipeManager();
		var types = recipes.createRecipeCategoryLookup().get()
				.map(IRecipeCategory::getRecipeType)
				.filter(type -> type.getUid().getNamespace().equals(Identifier.DEFAULT_NAMESPACE))
				.toList();
		types.forEach(recipes::hideRecipeCategory);
		MineboundsDropsClient.LOGGER.info("Hid {} kinds of normal Minecraft recipes, which don't work on MineBounds", types.size());
	}

	@Override
	public void onRuntimeRefreshed() {
		Icons.reload();
		hideMinecraftOnMineBounds();
	}

	@Override
	public void onRuntimeUnavailable() {
		runtime = null;
	}

	/** Opens the drops and the recipe of the real item under the mouse. False if there is none that the wiki knows. */
	public static boolean showHovered(Screen screen) {
		return showHovered(screen, RecipeIngredientRole.OUTPUT);
	}

	/**
	 * Opens what the real item under the mouse makes, if the key is JEI's own for uses. JEI only knows the Minecraft item
	 * that the server's item is based on. Elsewhere than on MineBounds, a normal item with the same name is left to JEI.
	 *
	 * @return false if JEI should handle the key
	 */
	public static boolean showHoveredUses(Screen screen, KeyEvent event) {
		return runtime != null && minecraftHidden
				&& runtime.getKeyMappings().getShowUses().isActiveAndMatches(InputConstants.getKey(event))
				&& showHovered(screen, RecipeIngredientRole.INPUT);
	}

	private static boolean showHovered(Screen screen, RecipeIngredientRole role) {
		IJeiRuntime jei = runtime;

		if (jei == null || jei.getGuiRuntime().getIngredientListOverlay().hasKeyboardFocus()) {
			return false;
		}

		Minecraft client = Minecraft.getInstance();
		double mouseX = client.mouseHandler.getScaledXPos(client.getWindow());
		double mouseY = client.mouseHandler.getScaledYPos(client.getWindow());
		DropItem item = jei.getScreenHelper().getClickableIngredientUnderMouse(screen, mouseX, mouseY)
				.map(clickable -> clickable.getTypedIngredient().getItemStack())
				.flatMap(Optional::stream)
				.findFirst()
				.map(MineboundsJeiPlugin::match)
				.orElse(null);

		if (item == null) {
			return false;
		}

		jei.getGuiRuntime().getRecipesGui().show(jei.getJeiHelpers().getFocusFactory()
				.createFocus(role, WikiIngredient.ITEM_TYPE, item));
		return true;
	}

	/** The wiki item with this item's display name, or null. */
	static @Nullable DropItem match(ItemStack stack) {
		Component name = stack.getHoverName();
		StringBuilder normalFont = new StringBuilder();
		// Servers draw icons and badges as text in their own fonts.
		name.visitWithoutResult((style, text) -> {
			if (style.getFont().equals(Style.EMPTY.getFont())) {
				normalFont.append(text);
			}

			return Optional.empty();
		}, Style.EMPTY);
		return MATCHER.find(name.getString(), normalFont.toString());
	}
}
