package io.github.mineboundsdrops.core;

/**
 * How well a mob is protected against each style of attack, as the wiki states it: a number, a range such as "77 to 144"
 * for a boss whose strength varies, or "Immune".
 */
public record Defense(String melee, String ranged, String magic) {
}
