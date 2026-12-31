package io.github.mineboundsdrops.jei;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.mineboundsdrops.MineboundsDropsClient;
import io.github.mineboundsdrops.core.Drop;
import io.github.mineboundsdrops.core.DropItem;
import io.github.mineboundsdrops.core.Mob;
import io.github.mineboundsdrops.core.Pet;
import io.github.mineboundsdrops.core.Rarity;
import io.github.mineboundsdrops.core.Recipe;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.types.IRecipeType;
import mezz.jei.api.runtime.IJeiRuntime;
import mezz.jei.api.runtime.IRecipesGui;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Uses the mod in the real game with the real JEI, by mouse and keyboard. */
public final class MineboundsDropsGameTest implements FabricClientGameTest {
	private final List<String> failures = new ArrayList<>();
	private ClientGameTestContext context;

	@Override
	public void runTest(ClientGameTestContext context) {
		this.context = context;
		scale(2);
		context.getInput().resizeWindow(1400, 900);

		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			until("JEI starts with the plugin", 30_000, () -> on(jei -> true) != null);
			part("free key", this::keyIsFree);
			part("complete pages", this::everyPageIsComplete);
			part("coordinates", this::coordinates);
			part("defense", this::defense);
			part("odds by door", this::oddsByDoor);
			part("clicking", this::clicking);
			part("long lists", this::longLists);
			part("recipes", this::recipes);
			part("pets", this::pets);
			part("normal recipes", this::normalRecipes);
			part("lookup key", () -> lookupKey(world));
			part("update command", this::updateCommand);
			part("pack icons", this::packIcons);
		}

		if (!failures.isEmpty()) {
			throw new AssertionError("Failed: " + failures);
		}
	}

	/** Goes on to the next part after a failure, so that one run finds every problem. */
	private void part(String name, Runnable test) {
		try {
			test.run();
		} catch (RuntimeException | AssertionError e) {
			failures.add(name + ": " + e.getMessage());
			MineboundsDropsClient.LOGGER.error("[test] {} FAILED", name, e);
			context.takeScreenshot("failed-" + name.replace(' ', '-'));
			closeAll();
		}
	}

	private void scale(int size) {
		context.runOnClient(client -> {
			client.options.guiScale().set(size);
			client.resizeGui();
		});
	}

	private void coordinates() {
		var font = context.computeOnClient(client -> client.font);
		String miner = context.computeOnClient(client -> DropCategory.coordinates(font, mob("Zombie Miner"), 0, 1).getFirst());
		check("Zombie Miner's coordinates: " + miner, miner.startsWith("394, 88, 335 · "));
		String most = context.computeOnClient(client -> DropCategory.coordinates(font, MineboundsJeiPlugin.DATA.mobs().stream()
				.max(java.util.Comparator.comparingInt(mob -> mob.places().size())).orElseThrow(), 0, 1).getFirst());
		check("a mob in many places: " + most, most.endsWith(" more"));
		check("a mob without coordinates says so", context.computeOnClient(client ->
				DropCategory.coordinates(font, mob("Lich"), 0, 1)).equals(List.of("Coordinates not on the wiki")));
		check("every mob's coordinates fit beside its Defense", context.computeOnClient(client -> MineboundsJeiPlugin.DATA.mobs().stream()
				.allMatch(mob -> DropCategory.coordinates(font, mob, 100, 2).size() <= 2)));
	}

	/** Pictures of the corner with Defense: numbers, ranges, Immune, none on the wiki, and a shop, which has none. */
	private void defense() {
		for (String name : List.of("Hoglin", "Viper Eel", "Giant Amethyst Beetle", "Heavy Armored Skeletal Warrior", "Gemstone Scorpion",
				"The Infested One", "The Ascended Basilisk", "Fennec", "Hela")) {
			openInventory();
			show(WikiIngredient.MOB_TYPE, mob(name));
			context.waitTicks(3);
			context.takeScreenshot("defense-" + name.toLowerCase(java.util.Locale.ROOT).replace(' ', '-'));
			closeAll();
		}
	}

	/** Pictures of the tooltips whose odds depend on the door, strength or Delve level, from the item's side and the mob's. */
	private void oddsByDoor() {
		for (String name : List.of("Lucky Heart", "Arc of Crysterium", "Delve Treasure")) {
			DropItem item = item(name);
			Drop drop = MineboundsJeiPlugin.DATA.mobsThatDrop(item).stream().filter(any -> !any.by().isEmpty()).findFirst().orElseThrow();
			openInventory();
			show(WikiIngredient.ITEM_TYPE, item);
			context.waitTicks(3);
			moveToRow(rows().indexOf(drop), 90);
			context.waitTicks(5);
			context.takeScreenshot("odds-" + item.slug() + "-from-mob");
			check(name + "'s row is " + drop.mob().name(), drop.mob().equals(on(jei -> gui(jei).getIngredientUnderMouse(WikiIngredient.MOB_TYPE)).orElse(null)));
			click();
			expectPage("that row can still be clicked", drop.mob());
			context.waitTicks(3);
			moveToRow(rows().indexOf(drop), 90);
			context.waitTicks(5);
			context.takeScreenshot("odds-" + item.slug() + "-on-mob-page");
			closeAll();
		}
	}

	private void keyIsFree() {
		// Keys of Minecraft, JEI (without Ctrl) and Ryan's other mods. Debug keys only work while F3 is held.
		List<String> taken = context.computeOnClient(client -> Arrays.stream(client.options.keyMappings)
				.filter(key -> !key.getName().startsWith("key.mineboundsdrops.") && !key.getName().startsWith("key.debug."))
				.map(key -> key.getDefaultKey().getName()).toList());
		String ours = context.computeOnClient(client -> KeyMapping.get("key.mineboundsdrops.lookup").getDefaultKey().getName());
		check("lookup key " + ours + " is free", !taken.contains(ours)
				&& !List.of("b", "h", "i", "j", "k", "n").contains(ours.substring(ours.lastIndexOf('.') + 1)));
	}

	/** Looks up every item and mob the way a click does, and compares all rows on all pages with the data. */
	private void everyPageIsComplete() {
		String wrong = context.computeOnClient(client -> {
			IJeiRuntime jei = MineboundsJeiPlugin.runtime;
			StringBuilder problems = new StringBuilder();

			for (RecipeIngredientRole role : List.of(RecipeIngredientRole.OUTPUT, RecipeIngredientRole.INPUT)) {
				for (DropItem item : MineboundsJeiPlugin.DATA.items()) {
					// Right-click on a material shows what it makes instead.
					if (role == RecipeIngredientRole.INPUT && MineboundsJeiPlugin.DATA.isMaterial(item)) {
						continue;
					}

					if (!rows(jei, MineboundsJeiPlugin.ITEM_PAGES, WikiIngredient.ITEM_TYPE, item, role)
							.equals(MineboundsJeiPlugin.DATA.mobsThatDrop(item))) {
						problems.append(item.name()).append(", ");
					}
				}

				for (Mob mob : MineboundsJeiPlugin.DATA.mobs()) {
					if (!rows(jei, MineboundsJeiPlugin.MOB_PAGES, WikiIngredient.MOB_TYPE, mob, role)
							.equals(MineboundsJeiPlugin.DATA.dropsOf(mob))) {
						problems.append(mob.name()).append(", ");
					}
				}
			}

			return problems.toString();
		});
		check("every item and mob opens its complete, sorted list" + wrong, wrong.isEmpty());
	}

	private static <T> List<Drop> rows(IJeiRuntime jei, IRecipeType<DropPage<T>> type, IIngredientType<T> ingredientType,
			T ingredient, RecipeIngredientRole role) {
		IFocus<T> focus = jei.getJeiHelpers().getFocusFactory().createFocus(role, ingredientType, ingredient);
		return jei.getRecipeManager().createRecipeLookup(type).limitFocus(List.of(focus)).get()
				.flatMap(page -> page.rows().stream()).toList();
	}

	private void clicking() {
		openInventory();
		search("mystic ash");
		check("Mystic Ash is found by name", on(jei -> filtered(jei, WikiIngredient.ITEM_TYPE).contains(item("Mystic Ash"))));
		context.takeScreenshot("search-item");

		moveToListed(WikiIngredient.ITEM_TYPE, item("Mystic Ash"));
		context.waitTicks(5);
		context.takeScreenshot("item-tooltip");
		click();
		expectPage("left-click opens Mystic Ash", item("Mystic Ash"));
		check("Mystic Ash is shown once, best odds first: " + rows(), on(jei -> gui(jei).getVisibleRecipeLayouts().size()) == 1
				&& rows().equals(MineboundsJeiPlugin.DATA.mobsThatDrop(item("Mystic Ash"))));
		context.takeScreenshot("mystic-ash");

		Drop first = rows().getFirst();
		moveToRow(0, 90);
		context.waitTicks(5);
		context.takeScreenshot("row-tooltip");
		click();
		expectPage("clicking a mob opens its drops", first.mob());
		Drop back = rows().getFirst();
		moveToRow(0, 4);
		click();
		expectPage("clicking an item there opens its mobs", back.item());
		closeAll();

		openInventory();
		search("mystic ash");
		moveToListed(WikiIngredient.ITEM_TYPE, item("Mystic Ash"));
		context.getInput().pressKey(InputConstants.KEY_R);
		expectPage("R opens Mystic Ash", item("Mystic Ash"));
		closeAll();

		openInventory();
		search("zombie miner");
		check("Zombie Miner is found by name", on(jei -> filtered(jei, WikiIngredient.MOB_TYPE).contains(mob("Zombie Miner"))));
		moveToListed(WikiIngredient.MOB_TYPE, mob("Zombie Miner"));
		click();
		expectPage("clicking a mob in the list opens its drops", mob("Zombie Miner"));
		context.waitTicks(3);
		context.takeScreenshot("zombie-miner");
		closeAll();
		search("");
	}

	private void longLists() {
		DropItem longest = MineboundsJeiPlugin.DATA.items().stream()
				.max(java.util.Comparator.comparingInt(item -> MineboundsJeiPlugin.DATA.mobsThatDrop(item).size())).orElseThrow();
		int total = MineboundsJeiPlugin.DATA.mobsThatDrop(longest).size();
		openInventory();
		show(WikiIngredient.ITEM_TYPE, longest);
		context.waitTicks(3);
		context.takeScreenshot("longest-list");
		int visible = on(jei -> page(jei).visibleRows());
		List<Mob> seen = new ArrayList<>();

		for (int row = 0; row < visible; row++) {
			seen.add(mobInRow(row));
		}

		// One notch of the wheel brings one more row into view at the bottom.
		for (int row = visible; row < total; row++) {
			context.getInput().scroll(-1);
			context.waitTicks(2);
			seen.add(mobInRow(visible - 1));
		}

		check(longest.name() + " shows all " + total + " mobs in order by scrolling, " + visible + " at a time",
				seen.equals(MineboundsJeiPlugin.DATA.mobsThatDrop(longest).stream().map(Drop::mob).toList()));
		context.takeScreenshot("longest-list-end");
		click();
		expectPage("a row can be clicked after scrolling", seen.getLast());
		closeAll();

		openInventory();
		show(WikiIngredient.ITEM_TYPE, longest);
		context.waitTicks(3);
		var bar = on(jei -> gui(jei).getVisibleRecipeLayouts().getFirst().getRect());
		move(bar.getX() + bar.getWidth() - 3, bar.getY() + bar.getHeight() - 3);
		click();
		check("clicking the bottom of the scroll bar goes to the end", seen.getLast().equals(mobInRow(visible - 1)));
		closeAll();

		scale(4);
		openInventory();
		show(WikiIngredient.ITEM_TYPE, longest);
		context.waitTicks(3);
		context.takeScreenshot("longest-list-small-screen");
		closeAll();
		scale(2);

		Mob richest = MineboundsJeiPlugin.DATA.mobs().stream()
				.max(java.util.Comparator.comparingInt(mob -> MineboundsJeiPlugin.DATA.dropsOf(mob).size())).orElseThrow();
		openInventory();
		show(WikiIngredient.MOB_TYPE, richest);
		context.waitTicks(3);
		context.takeScreenshot("longest-mob");
		closeAll();

		MineboundsJeiPlugin.DATA.mobs().stream().filter(mob -> MineboundsJeiPlugin.DATA.dropsOf(mob).isEmpty()).findFirst()
				.ifPresent(mob -> {
					openInventory();
					show(WikiIngredient.MOB_TYPE, mob);
					context.waitTicks(3);
					context.takeScreenshot("no-drops-listed");
					closeAll();
				});
	}

	/** Recipes in JEI's lookup against the data, then the same by mouse and keyboard. */
	private void recipes() {
		String wrong = context.computeOnClient(client -> {
			var data = MineboundsJeiPlugin.DATA;
			var jei = MineboundsJeiPlugin.runtime;
			StringBuilder problems = new StringBuilder();

			for (DropItem item : data.items()) {
				List<Recipe> makes = lookup(jei, item, RecipeIngredientRole.OUTPUT);
				List<Recipe> uses = lookup(jei, item, RecipeIngredientRole.INPUT);
				Recipe own = data.recipeFor(item);

				if (!makes.equals(own == null ? List.of() : List.of(own)) || uses.size() != data.recipes().stream()
						.filter(recipe -> recipe.materials().stream().anyMatch(need -> need.item().equals(item))).count()) {
					problems.append(item.name()).append(", ");
				}
			}

			return problems.toString();
		});
		check("every item shows its recipe and what it makes" + wrong, wrong.isEmpty());

		var font = context.computeOnClient(client -> client.font);
		String wide = context.computeOnClient(client -> MineboundsJeiPlugin.DATA.recipes().stream()
				.filter(recipe -> font.width(recipe.makes().name()) > RecipeCategory.WIDTH - 2
						|| font.width(recipe.about()) > RecipeCategory.WIDTH - 2 || font.width(recipe.where()) > RecipeCategory.WIDTH - 2
						|| recipe.materials().size() > 9)
				.map(recipe -> recipe.makes().name()).toList().toString());
		check("every recipe fits: " + wide, wide.equals("[]"));

		openInventory();
		search("alchemist's sword");
		moveToListed(WikiIngredient.ITEM_TYPE, item("Alchemist's Sword"));
		click();
		expectRecipes("left-click opens the recipe", "Alchemist's Sword");
		context.waitTicks(3);
		context.takeScreenshot("recipe");
		var layout = on(jei -> gui(jei).getVisibleRecipeLayouts().getFirst().getRect());
		move(layout.getX() + 10, layout.getY() + 42);
		context.waitTicks(5);
		context.takeScreenshot("recipe-tooltip");
		click();
		expectRecipes("clicking a material opens its own recipe", "Advanced Forging Steel");
		closeAll();

		openInventory();
		search("basic thread");
		moveToListed(WikiIngredient.ITEM_TYPE, item("Basic Thread"));
		context.waitTicks(5);
		context.takeScreenshot("bought-material-tooltip");
		click();
		expectPage("a sold material opens its page", item("Basic Thread"));
		check("Hela sells it: " + rows(), rows().size() == 1 && rows().getFirst().mob().name().equals("Hela"));
		context.takeScreenshot("bought-material");
		moveToRow(0, 90);
		context.waitTicks(5);
		context.takeScreenshot("npc-tooltip");
		click();
		expectPage("clicking an NPC opens the shop", mob("Hela"));
		closeAll();

		for (String name : List.of("Melanie", "Jasper", "Hubert")) {
			openInventory();
			show(WikiIngredient.MOB_TYPE, mob(name));
			context.waitTicks(3);
			context.takeScreenshot("shop-" + name.toLowerCase(java.util.Locale.ROOT));
			closeAll();
		}

		DropItem both = MineboundsJeiPlugin.DATA.items().stream().filter(item -> !MineboundsJeiPlugin.DATA.mobsThatDrop(item).isEmpty()
				&& MineboundsJeiPlugin.DATA.mobsThatDrop(item).getFirst().rarity() == Rarity.SOLD
				&& MineboundsJeiPlugin.DATA.mobsThatDrop(item).getLast().rarity() != Rarity.SOLD)
				.findFirst().orElseThrow();
		openInventory();
		show(WikiIngredient.ITEM_TYPE, both);
		context.waitTicks(3);
		context.takeScreenshot("sold-and-dropped");
		closeAll();

		openInventory();
		search("basic thread");
		moveToListed(WikiIngredient.ITEM_TYPE, item("Basic Thread"));
		context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_RIGHT);
		context.waitTick();
		context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_RIGHT);
		context.waitTicks(5);
		check("right-click shows what a material makes", on(jei -> gui(jei).isOpen()
				&& gui(jei).getVisibleRecipeLayouts().stream().allMatch(shown -> shown.getRecipe() instanceof Recipe recipe
						&& recipe.materials().stream().anyMatch(need -> need.item().name().equals("Basic Thread")))));
		context.takeScreenshot("material-uses");
		closeAll();

		for (String name : List.of("Elementalist's Bow", "Animated Weave", "Shard Bomb", "Masterwork Copper Plating", "Raw Salmon")) {
			openInventory();
			show(WikiIngredient.ITEM_TYPE, item(name));
			context.waitTicks(3);
			context.takeScreenshot("recipe-" + name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z]+", "-"));
			closeAll();
		}

		search("");
	}

	private void pets() {
		var font = context.computeOnClient(client -> client.font);
		String wrong = context.computeOnClient(client -> MineboundsJeiPlugin.DATA.pets().stream()
				.filter(pet -> PetCategory.textHeight(font, pet) > PetCategory.HEIGHT
						|| 22 + Math.max(font.width(pet.name()), font.width(pet.about())) > PetCategory.slotsX(pet)
						|| pet.values().stream().anyMatch(value -> font.width(value) > 27))
				.map(pet -> pet.name() + " " + PetCategory.textHeight(font, pet)).toList().toString());
		check("every pet's page fits: " + wrong, wrong.equals("[]"));
		check("every pet has its own page, by both buttons", on(jei -> MineboundsJeiPlugin.DATA.pets().stream().allMatch(pet ->
				pages(jei, WikiIngredient.PET_TYPE, pet, RecipeIngredientRole.OUTPUT).equals(List.of(pet))
						&& pages(jei, WikiIngredient.PET_TYPE, pet, RecipeIngredientRole.INPUT).equals(List.of(pet)))));
		check("every egg opens its pet", on(jei -> MineboundsJeiPlugin.DATA.pets().stream().filter(pet -> pet.egg() != null)
				.allMatch(pet -> pages(jei, WikiIngredient.ITEM_TYPE, pet.egg(), RecipeIngredientRole.OUTPUT).equals(List.of(pet)))));
		check("right-click on Jasper has the seven pets", on(jei ->
				pages(jei, WikiIngredient.MOB_TYPE, mob("Jasper"), RecipeIngredientRole.INPUT).size()) == 7);

		openInventory();
		search("armadillo");
		Pet armadillo = MineboundsJeiPlugin.DATA.pet("armadillo");
		check("the pet and its egg are found by name", on(jei -> filtered(jei, WikiIngredient.PET_TYPE).size() == 2
				&& filtered(jei, WikiIngredient.ITEM_TYPE).contains(item("Armadillo Egg"))));
		moveToListed(WikiIngredient.PET_TYPE, armadillo);
		context.waitTicks(5);
		context.takeScreenshot("pet-tooltip");
		click();
		expectPet("left-click opens the pet", armadillo);
		context.takeScreenshot("pet");
		moveToPetSlot(armadillo, 1);
		context.waitTicks(5);
		context.takeScreenshot("pet-twin-tooltip");
		click();
		expectPet("clicking the other look opens it", MineboundsJeiPlugin.DATA.pet("blackstone_armadillo"));
		moveToPetSlot(MineboundsJeiPlugin.DATA.pet("blackstone_armadillo"), 0);
		click();
		expectPage("clicking the NPC opens the shop", mob("Jasper"));
		closeAll();

		openInventory();
		show(WikiIngredient.PET_TYPE, armadillo);
		context.waitTicks(3);
		moveToPetSlot(armadillo, 0);
		click();
		expectPage("clicking the egg shows where to get it", item("Armadillo Egg"));
		context.takeScreenshot("egg");
		closeAll();

		for (String slug : List.of("lava_golem", "rex", "dumbo", "ice_wisp")) {
			openInventory();
			show(WikiIngredient.PET_TYPE, MineboundsJeiPlugin.DATA.pet(slug));
			context.waitTicks(3);
			context.takeScreenshot("pet-" + slug);
			closeAll();
		}

		scale(4);
		openInventory();
		show(WikiIngredient.PET_TYPE, MineboundsJeiPlugin.DATA.pet("fire_dragon"));
		context.waitTicks(3);
		context.takeScreenshot("pet-small-screen");
		closeAll();
		scale(2);
		search("");
	}

	private static <T> List<Pet> pages(IJeiRuntime jei, IIngredientType<T> type, T ingredient, RecipeIngredientRole role) {
		return jei.getRecipeManager().createRecipeLookup(MineboundsJeiPlugin.PETS).limitFocus(List.of(jei.getJeiHelpers()
				.getFocusFactory().createFocus(role, type, ingredient))).get().toList();
	}

	private void moveToPetSlot(Pet pet, int slot) {
		var layout = on(jei -> gui(jei).getVisibleRecipeLayouts().getFirst().getRect());
		move(layout.getX() + PetCategory.slotsX(pet) + slot * 18 + 9, layout.getY() + 10);
	}

	private void expectPet(String what, Pet pet) {
		context.waitTicks(3);
		List<?> shown = on(jei -> !gui(jei).isOpen() ? List.of() : gui(jei).getVisibleRecipeLayouts().stream()
				.map(IRecipeLayoutDrawable::getRecipe).toList());
		check(what + ": " + pet.name(), shown.equals(List.of(pet)));
	}

	/** Hides them the way joining MineBounds does. JEI starts anew for the next world, so nothing has to be undone. */
	private void normalRecipes() {
		List<String> before = categories();
		check("normal recipes stay outside MineBounds: " + before, before.contains("minecraft:crafting")
				&& before.contains("minecraft:smelting"));
		check("a stick has normal recipes", pagesFor(Items.STICK) > 0);
		search("");
		check("normal items are listed outside MineBounds", !MineboundsJeiPlugin.minecraftHidden && normalItems() > 1000);
		context.runOnClient(client -> MineboundsJeiPlugin.hideMinecraft(MineboundsJeiPlugin.runtime));
		context.waitTicks(20);
		check("no normal items are listed: " + normalItems(), normalItems() == 0);
		var data = MineboundsJeiPlugin.DATA;
		List<String> foreign = listed().stream().filter(entry -> !(entry instanceof DropItem || entry instanceof Mob
				|| entry instanceof Pet)).map(Object::toString).toList();
		String counts = listed().stream().filter(entry -> !foreign.contains(entry.toString())).collect(
				java.util.stream.Collectors.groupingBy(entry -> entry.getClass().getSimpleName(), java.util.TreeMap::new,
						java.util.stream.Collectors.counting())).toString();
		check("only this mod's entries are left: " + counts + ", others: " + foreign, foreign.isEmpty()
				&& counts.equals("{DropItem=" + data.items().size() + ", Mob=" + data.mobs().size() + ", Pet=" + data.pets().size() + "}"));
		openInventory();
		context.waitTicks(5);
		context.takeScreenshot("normal-items-hidden");
		closeAll();
		List<String> after = categories();
		check("only normal recipes are hidden: " + after, after.equals(before.stream()
				.filter(id -> !id.startsWith("minecraft:")).toList()) && after.contains("mineboundsdrops:recipes"));
		check("a stick has no recipes left", pagesFor(Items.STICK) == 0);
		openInventory();
		show(VanillaTypes.ITEM_STACK, new ItemStack(Items.STICK));
		context.waitTicks(3);
		check("a stick opens nothing", !on(jei -> gui(jei).isOpen()));
		show(WikiIngredient.ITEM_TYPE, item("Alchemist's Sword"));
		expectRecipes("MineBounds recipes still open", "Alchemist's Sword");
		closeAll();
	}

	private int normalItems() {
		return on(jei -> filtered(jei, VanillaTypes.ITEM_STACK).size());
	}

	/** Everything in JEI's list, of every kind. */
	private List<Object> listed() {
		return on(jei -> {
			List<Object> all = new ArrayList<>();
			jei.getIngredientManager().getRegisteredIngredientTypes().forEach(type -> all.addAll(filtered(jei, type)));
			return all;
		});
	}

	private List<String> categories() {
		return on(jei -> jei.getRecipeManager().createRecipeCategoryLookup().get()
				.map(category -> category.getRecipeType().getUid().toString()).toList());
	}

	private long pagesFor(Item item) {
		return on(jei -> jei.getRecipeManager().createRecipeCategoryLookup().limitFocus(List.of(jei.getJeiHelpers().getFocusFactory()
				.createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, new ItemStack(item)))).get().count());
	}

	private static List<Recipe> lookup(IJeiRuntime jei, DropItem item, RecipeIngredientRole role) {
		return jei.getRecipeManager().createRecipeLookup(MineboundsJeiPlugin.RECIPES).limitFocus(List.of(jei.getJeiHelpers()
				.getFocusFactory().createFocus(role, WikiIngredient.ITEM_TYPE, item))).get().toList();
	}

	private void expectRecipes(String what, String makes) {
		context.waitTicks(3);
		String shown = on(jei -> !gui(jei).isOpen() ? "nothing" : gui(jei).getVisibleRecipeLayouts().stream()
				.map(IRecipeLayoutDrawable::getRecipe)
				.map(recipe -> recipe instanceof Recipe made ? made.makes().name() : recipe.toString()).toList().toString());
		check(what + ": " + shown, shown.equals("[" + makes + "]"));
	}

	private void lookupKey(TestSingleplayerContext world) {
		Component icon = Component.literal("\uE001").withStyle(style ->
				style.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("minebounds", "icons"))));
		world.getServer().runOnServer(server -> {
			var player = server.getPlayerList().getPlayers().getFirst();
			player.getInventory().setItem(0, named(Component.empty().append(icon).append(Component.literal(" §dMystic Ash §7x16"))));
			player.getInventory().setItem(1, named(Component.literal("Mystic Ashes")));
			player.getInventory().setItem(2, named(Component.empty().append(icon).append(Component.literal(" Copper Plating"))));
			SimpleContainer chest = new SimpleContainer(27);
			chest.setItem(4, named(Component.literal("Tattered Ore Bag")));
			player.openMenu(new SimpleMenuProvider((id, inventory, who) -> ChestMenu.threeRows(id, inventory, chest),
					Component.literal("Test chest")));
		});
		until("the chest opens", 10_000, () -> context.computeOnClient(client ->
				client.gui.screen() instanceof AbstractContainerScreen<?> screen && screen.getMenu() instanceof ChestMenu
						&& screen.getMenu().getSlot(4).hasItem()));
		moveToSlot(4);
		context.waitTicks(3);
		context.takeScreenshot("chest");
		context.getInput().pressKey(InputConstants.KEY_Y);
		expectPage("the key works on an item in a chest", item("Tattered Ore Bag"));
		closeAll();

		openInventory();
		moveToSlot(36);
		context.waitTicks(3);
		context.getInput().pressKey(InputConstants.KEY_Y);
		expectPage("the key sees through icons, colors and counts", item("Mystic Ash"));
		closeAll();

		openInventory();
		moveToSlot(37);
		context.waitTicks(3);
		context.getInput().pressKey(InputConstants.KEY_Y);
		context.waitTicks(3);
		check("an unknown name does nothing", !on(jei -> gui(jei).isOpen()));
		moveToSlot(30);
		context.waitTicks(3);
		context.getInput().pressKey(InputConstants.KEY_Y);
		context.waitTicks(3);
		check("an empty slot does nothing", !on(jei -> gui(jei).isOpen()));
		closeAll();

		// JEI's own key for uses, on real items.
		openInventory();
		moveToSlot(38);
		context.waitTicks(3);
		context.getInput().pressKey(InputConstants.KEY_U);
		expectRecipes("U on a real item shows what it makes", "Masterwork Copper Plating");
		context.takeScreenshot("real-item-uses");
		closeAll();

		openInventory();
		moveToSlot(36);
		context.waitTicks(3);
		context.getInput().pressKey(InputConstants.KEY_U);
		expectPage("U on a real item that makes nothing shows where to get it", item("Mystic Ash"));
		closeAll();

		openInventory();
		moveToSlot(37);
		context.waitTicks(3);
		context.getInput().pressKey(InputConstants.KEY_U);
		context.waitTicks(3);
		check("U on an unknown name does nothing", !on(jei -> gui(jei).isOpen()));
		context.runOnClient(client -> MineboundsJeiPlugin.minecraftHidden = false);
		moveToSlot(38);
		context.waitTicks(3);
		context.getInput().pressKey(InputConstants.KEY_U);
		context.waitTicks(3);
		check("U is left to JEI when not on MineBounds", !on(jei -> gui(jei).isOpen()));
		context.runOnClient(client -> MineboundsJeiPlugin.minecraftHidden = true);
		closeAll();
	}

	/** Only when MINEBOUNDS_PACK names a copy of the server's resource pack. The pack isn't ours, so it's not in the repository. */
	private void packIcons() {
		String pack = System.getenv("MINEBOUNDS_PACK");

		if (pack == null) {
			return;
		}

		check("without the pack, every item has a vanilla icon", on(jei ->
				MineboundsJeiPlugin.DATA.items().stream().noneMatch(Icons::inPack)));

		try {
			Path folder = FabricLoader.getInstance().getGameDir().resolve("resourcepacks");
			Files.createDirectories(folder);
			Files.copy(Path.of(pack), folder.resolve("minebounds.zip"), StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}

		// As if JEI had started on a server with an unknown address, before the pack arrived.
		context.runOnClient(client -> {
			var jei = MineboundsJeiPlugin.runtime;
			jei.getJeiHelpers().getIngredientVisibility().unhideIngredients(VanillaTypes.ITEM_STACK,
					MineboundsJeiPlugin.minecraftIngredients(jei, VanillaTypes.ITEM_STACK), Set.of(UidContext.Ingredient));
			MineboundsJeiPlugin.minecraftHidden = false;
		});
		context.waitTicks(20);
		check("normal items are back for the test", normalItems() > 1000 && !on(jei -> Icons.isMineBoundsPack()));
		var reloaded = context.computeOnClient(client -> {
			var packs = client.getResourcePackRepository();
			packs.reload();
			List<String> selected = new ArrayList<>(packs.getSelectedIds());
			selected.add("file/minebounds.zip");
			packs.setSelected(selected);
			return client.reloadResourcePacks();
		});
		until("the MineBounds pack loads", 120_000, reloaded::isDone);
		// The loading screen fades out over the game.
		context.waitTicks(60);
		check("the pack hides normal items by itself: " + normalItems(), MineboundsJeiPlugin.minecraftHidden && normalItems() == 0);
		List<DropItem> without = on(jei -> MineboundsJeiPlugin.DATA.items().stream().filter(item -> !Icons.inPack(item)).toList());
		check("Mystic Ash has the pack's picture", !without.contains(item("Mystic Ash")));
		MineboundsDropsClient.LOGGER.info("[test] {} of {} items have the pack's picture. Not: {}",
				MineboundsJeiPlugin.DATA.items().size() - without.size(), MineboundsJeiPlugin.DATA.items().size(), without);

		List<String> plain = on(jei -> MineboundsJeiPlugin.DATA.pets().stream()
				.filter(pet -> !Icons.inPack(pet) || pet.egg() != null && !Icons.inPack(pet.egg())).map(Pet::name).toList());
		check("every pet and egg has the pack's picture: " + plain, plain.isEmpty());

		openInventory();
		context.runOnClient(client -> gui(MineboundsJeiPlugin.runtime).showTypes(List.of(MineboundsJeiPlugin.PETS)));
		context.waitTicks(10);
		int perPage = on(jei -> gui(jei).getVisibleRecipeLayouts().size());

		for (int shown = 0; shown < MineboundsJeiPlugin.DATA.pets().size(); shown += perPage) {
			context.takeScreenshot("pack-pets-" + (shown / perPage + 1));
			context.getInput().pressKey(InputConstants.KEY_PAGEDOWN);
			context.waitTicks(5);
		}

		closeAll();
		packTooltips();
		openInventory();
		search("@minebounds");
		context.waitTicks(20);
		context.takeScreenshot("pack-list");
		var bounds = on(jei -> jei.getGuiRuntime().getIngredientListOverlay().getGridBounds());
		move(bounds.left() + 9, bounds.top() + 9);

		for (int page = 2; page <= 3; page++) {
			context.getInput().scroll(-1);
			context.waitTicks(20);
			context.takeScreenshot("pack-list-" + page);
		}

		show(WikiIngredient.ITEM_TYPE, item("Mystic Ash"));
		context.waitTicks(5);
		context.takeScreenshot("pack-mystic-ash");
		closeAll();
		openInventory();
		show(WikiIngredient.ITEM_TYPE, item("Elementalist's Bow"));
		context.waitTicks(5);
		context.takeScreenshot("pack-recipe");
		closeAll();
		openInventory();
		show(WikiIngredient.MOB_TYPE, mob("C-136"));
		context.waitTicks(5);
		context.takeScreenshot("pack-shop");
		closeAll();
		openInventory();
		show(WikiIngredient.MOB_TYPE, mob("Zombie Miner"));
		context.waitTicks(5);
		context.takeScreenshot("pack-zombie-miner");
		closeAll();
	}

	/** Pointing at an item in the list shows the tooltip that it has in the inventory on the server. */
	private void packTooltips() {
		check("the pack has the tooltips' fonts", on(jei -> Icons.hasTooltips()));
		List<String> without = on(jei -> MineboundsJeiPlugin.DATA.items().stream().filter(item -> !MineboundsJeiPlugin.TOOLTIPS.containsKey(item.slug()))
				.map(DropItem::name).toList());
		check("every item has a tooltip: " + without, without.isEmpty());
		openInventory();

		// Every rarity, a special ability, bars, a utility's shape, a long name and one that only a pet's egg has.
		for (String name : List.of("Faint Crystalline Flakes", "Alchemist's Sword", "Magpie Charm", "Bloodstone", "Rex Egg",
				"Armorer's Spellslinger", "Bow of the Ancients", "Concentrated Potion of Melee Frenzy", "Lucky Bomb", "Raw Salmon")) {
			DropItem item = item(name);
			search(name);
			context.waitTicks(20);
			moveToListed(WikiIngredient.ITEM_TYPE, item);
			context.waitTicks(5);
			context.takeScreenshot("tooltip-" + item.slug().replace('_', '-'));
		}

		closeAll();
		openInventory();
		show(WikiIngredient.ITEM_TYPE, item("Alchemist's Sword"));
		context.waitTicks(5);
		var layout = on(jei -> gui(jei).getVisibleRecipeLayouts().getFirst().getRect());
		move(layout.getX() + 10, layout.getY() + 42);
		context.waitTicks(5);
		context.takeScreenshot("tooltip-in-recipe");
		closeAll();
	}

	private static ItemStack named(Component name) {
		ItemStack stack = new ItemStack(Items.PAPER);
		stack.set(DataComponents.CUSTOM_NAME, name);
		return stack;
	}

	private void updateCommand() {
		context.runOnClient(client -> client.player.connection.sendCommand("mbdrops update"));
		until("/mbdrops update answers", 40_000, () -> chat().stream().anyMatch(line -> line.startsWith("[MineBounds Drops] ")
				&& !line.contains("Checking")));
		String answer = chat().getFirst();
		check("/mbdrops update said: " + answer, !answer.contains("failed"));
	}

	/** Newest line first. The mod writes to chat directly, which no Fabric event reports. */
	private List<String> chat() {
		return context.computeOnClient(client -> {
			try {
				var chat = client.gui.hud.getChat();
				var field = chat.getClass().getDeclaredField("allMessages");
				field.setAccessible(true);
				return ((List<?>) field.get(chat)).stream().map(line -> ((GuiMessage) line).content().getString()).toList();
			} catch (ReflectiveOperationException e) {
				throw new AssertionError(e);
			}
		});
	}

	private static DropItem item(String name) {
		return MineboundsJeiPlugin.DATA.items().stream().filter(item -> item.name().equals(name)).findFirst().orElseThrow();
	}

	private static Mob mob(String name) {
		return MineboundsJeiPlugin.DATA.mobs().stream().filter(mob -> mob.name().equals(name)).findFirst().orElseThrow();
	}

	/** Null while JEI is not running. */
	private <T> T on(Function<IJeiRuntime, T> action) {
		return context.computeOnClient(client -> MineboundsJeiPlugin.runtime == null ? null : action.apply(MineboundsJeiPlugin.runtime));
	}

	private static IRecipesGui gui(IJeiRuntime jei) {
		return jei.getGuiRuntime().getRecipesGui();
	}

	private static <T> List<T> filtered(IJeiRuntime jei, IIngredientType<T> type) {
		return jei.getGuiRuntime().getIngredientFilter().getFilteredIngredients(type);
	}

	private void openInventory() {
		context.runOnClient(client -> client.gui.setScreen(new InventoryScreen(client.player)));
		context.waitTicks(3);
	}

	private void closeAll() {
		context.runOnClient(client -> client.player.closeContainer());
		context.runOnClient(client -> client.gui.setScreen(null));
		context.waitTicks(3);
	}

	private void search(String text) {
		context.runOnClient(client -> MineboundsJeiPlugin.runtime.getGuiRuntime().getIngredientFilter().setFilterText(text));
		context.waitTicks(10);
	}

	private <T> void show(IIngredientType<T> type, T ingredient) {
		context.runOnClient(client -> gui(MineboundsJeiPlugin.runtime).show(MineboundsJeiPlugin.runtime.getJeiHelpers()
				.getFocusFactory().createFocus(RecipeIngredientRole.OUTPUT, type, ingredient)));
	}

	/** Finds an entry in JEI's list by moving the mouse over the grid. */
	private <T> void moveToListed(IIngredientType<T> type, T wanted) {
		var bounds = on(jei -> jei.getGuiRuntime().getIngredientListOverlay().getGridBounds());

		for (int y = bounds.top() + 9; y < bounds.bottom(); y += 18) {
			for (int x = bounds.left() + 9; x < bounds.right(); x += 18) {
				move(x, y);

				if (wanted.equals(on(jei -> jei.getGuiRuntime().getIngredientListOverlay().getIngredientUnderMouse(type)))) {
					return;
				}
			}
		}

		throw new AssertionError("not in JEI's list: " + wanted);
	}

	private void moveToRow(int row, int x) {
		var layout = on(jei -> gui(jei).getVisibleRecipeLayouts().getFirst().getRect());
		var page = on(MineboundsDropsGameTest::page);
		move(layout.getX() + x, layout.getY() + page.headerHeight + row * page.rowHeight + page.rowHeight / 2.0);
	}

	private void moveToSlot(int index) {
		double[] at = context.computeOnClient(client -> {
			var screen = (AbstractContainerScreen<?>) client.gui.screen();
			var place = MineboundsJeiPlugin.runtime.getScreenHelper().getGuiProperties(screen).orElseThrow();
			var slot = screen.getMenu().getSlot(index);
			return new double[] {place.guiLeft() + slot.x + 8, place.guiTop() + slot.y + 8};
		});
		move(at[0], at[1]);
	}

	private void move(double x, double y) {
		double scale = context.computeOnClient(client -> (double) client.getWindow().getGuiScale());
		context.getInput().setCursorPos(x * scale, y * scale);
		context.runOnClient(client -> client.mouseHandler.handleAccumulatedMovement());
		context.waitTick();
	}

	private void click() {
		context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTick();
		context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
	}

	private void expectPage(String what, Object subject) {
		context.waitTicks(3);
		String shown = on(jei -> !gui(jei).isOpen() ? "nothing" : gui(jei).getVisibleRecipeLayouts().stream()
				.map(IRecipeLayoutDrawable::getRecipe)
				.map(recipe -> recipe instanceof DropPage<?> page ? page.subject().toString() : recipe.toString())
				.distinct().toList().toString());
		check(what + ": " + shown, shown.equals("[" + subject + "]"));
	}

	private static DropCategory<?, ?> page(IJeiRuntime jei) {
		return (DropCategory<?, ?>) gui(jei).getVisibleRecipeLayouts().getFirst().getRecipeCategory();
	}

	private Mob mobInRow(int row) {
		moveToRow(row, 90);
		return on(jei -> gui(jei).getIngredientUnderMouse(WikiIngredient.MOB_TYPE)).orElse(null);
	}

	private List<Drop> rows() {
		return on(jei -> gui(jei).getVisibleRecipeLayouts().stream()
				.map(layout -> (DropPage<?>) layout.getRecipe())
				.flatMap(page -> page.rows().stream()).toList());
	}

	private void until(String what, long millis, BooleanSupplier done) {
		long end = System.currentTimeMillis() + millis;

		while (!done.getAsBoolean() && System.currentTimeMillis() < end) {
			context.waitTick();
		}

		check(what, done.getAsBoolean());
	}

	private static void check(String what, boolean ok) {
		if (!ok) {
			throw new AssertionError(what);
		}

		MineboundsDropsClient.LOGGER.info("[test] {} OK", what);
	}
}
