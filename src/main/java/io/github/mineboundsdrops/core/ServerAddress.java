package io.github.mineboundsdrops.core;

import java.util.Locale;

/** Recognizes MineBounds by the address in the player's server list. */
public final class ServerAddress {
	private static final String DOMAIN = "minebounds.com";

	private ServerAddress() { }

	/** True for minebounds.com and everything under it, such as play.minebounds.com:25565. */
	public static boolean isMineBounds(String address) {
		String host = address.trim().toLowerCase(Locale.ROOT).replaceFirst(":\\d+$", "").replaceFirst("\\.$", "");
		return host.equals(DOMAIN) || host.endsWith("." + DOMAIN);
	}
}
