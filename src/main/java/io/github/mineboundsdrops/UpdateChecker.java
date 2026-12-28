package io.github.mineboundsdrops;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.mineboundsdrops.core.Versions;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** /mbdrops update: compares this version with the newest GitHub release. It downloads and installs nothing. */
final class UpdateChecker {
	private static final AtomicBoolean BUSY = new AtomicBoolean();

	private UpdateChecker() { }

	static void check() {
		if (!BUSY.compareAndSet(false, true)) {
			return;
		}

		Thread thread = new Thread(() -> {
			MutableComponent answer;

			try {
				answer = ask();
			} catch (Exception e) {
				MineboundsDropsClient.LOGGER.warn("Update check failed", e);
				answer = Component.literal("Update check failed. Details are in logs/latest.log");
			} finally {
				BUSY.set(false);
			}

			MutableComponent message = answer;
			Minecraft client = Minecraft.getInstance();
			client.execute(() -> {
				if (client.player != null) {
					MineboundsDropsClient.say(message);
				}
			});
		}, "mineboundsdrops-update");
		thread.setDaemon(true);
		thread.start();
	}

	private static MutableComponent ask() throws Exception {
		Properties build = new Properties();

		try (InputStream in = UpdateChecker.class.getResourceAsStream("/mineboundsdrops-build.properties")) {
			if (in != null) {
				build.load(in);
			}
		}

		String repo = build.getProperty("repo", "");

		if (!repo.matches("[\\w.-]+/[\\w.-]+")) {
			return Component.literal("This jar does not know its GitHub repository, so it cannot check for updates");
		}

		String current = FabricLoader.getInstance().getModContainer(MineboundsDropsClient.MOD_ID).orElseThrow()
				.getMetadata().getVersion().getFriendlyString();

		try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()) {
			HttpResponse<String> response = http.send(
					HttpRequest.newBuilder(URI.create("https://api.github.com/repos/" + repo + "/releases/latest"))
							.header("User-Agent", MineboundsDropsClient.MOD_ID)
							.timeout(Duration.ofSeconds(20))
							.build(),
					HttpResponse.BodyHandlers.ofString());

			if (response.statusCode() == 404) {
				return Component.literal("No release has been published yet. You have version " + current);
			}

			if (response.statusCode() != 200) {
				return Component.literal("GitHub answered " + response.statusCode() + ". Try again later");
			}

			JsonObject release = JsonParser.parseString(response.body()).getAsJsonObject();
			String latest = release.get("tag_name").getAsString().replaceFirst("^v", "");

			if (!Versions.isNewer(latest, current)) {
				return Component.literal("You have the newest version (" + current + ")");
			}

			URI page = URI.create("https://github.com/" + repo + "/releases/latest");
			return Component.literal("Version " + latest + " is out. You have " + current + ". ")
					.append(Component.literal("Open the download page").withStyle(style -> style
							.withUnderlined(true).withClickEvent(new ClickEvent.OpenUrl(page))));
		}
	}
}
