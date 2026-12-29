package io.github.mineboundsdrops;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.mineboundsdrops.jei.MineboundsJeiPlugin;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The lookup key and the updater. Everything else is in the JEI plugin. */
public final class MineboundsDropsClient implements ClientModInitializer {
	public static final String MOD_ID = "mineboundsdrops";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitializeClient() {
		AutoUpdater.start();
		// The updater runs on its own thread, and at launch there is no chat to write to yet.
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			String notice = AutoUpdater.notice;

			if (notice != null && client.player != null) {
				AutoUpdater.notice = null;
				say(Component.literal(notice));
			}
		});

		KeyMapping.Category category = KeyMapping.Category.register(id("main"));
		KeyMapping lookup = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.mineboundsdrops.lookup", InputConstants.KEY_Y, category));

		// A key mapping does not fire while a screen is open, so the key is read from the screen.
		Identifier beforeJei = id("before_jei");
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			var keyPress = ScreenKeyboardEvents.allowKeyPress(screen);
			keyPress.register((current, event) ->
					!lookup.matches(event) || isTyping(current) || !MineboundsJeiPlugin.showHovered(current));
			// JEI takes its own keys on every item, also when it has nothing to show.
			keyPress.addPhaseOrdering(beforeJei, Event.DEFAULT_PHASE);
			keyPress.register(beforeJei, (current, event) -> isTyping(current) || !MineboundsJeiPlugin.showHoveredUses(current, event));
		});

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
				dispatcher.register(ClientCommands.literal("mbdrops")
						.then(ClientCommands.literal("update").executes(context -> {
							say(Component.literal("Checking GitHub for updates..."));
							AutoUpdater.checkNow();
							return 1;
						}))));
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	/** Writes to the player's own chat. Nothing is sent to the server. */
	static void say(MutableComponent text) {
		Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(
				Component.literal("[MineBounds Drops] ").withStyle(ChatFormatting.GOLD)
						.append(text.withStyle(ChatFormatting.GRAY)));
	}

	private static boolean isTyping(ContainerEventHandler container) {
		return container.children().stream().anyMatch(child -> child instanceof EditBox box && box.isFocused()
				|| child instanceof ContainerEventHandler nested && isTyping(nested));
	}
}
