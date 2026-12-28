package io.github.mineboundsdrops.core;

/**
 * A MineBounds item, identified by its wiki slug.
 *
 * @param fallbackIcon id of the vanilla item drawn when there is no picture
 */
public record DropItem(String slug, String name, String fallbackIcon) {
}
