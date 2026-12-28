package io.github.mineboundsdrops.core;

import java.util.List;

/**
 * A MineBounds item, identified by its wiki slug.
 *
 * @param fallbackIcon id of the vanilla item drawn when there is no picture
 * @param sources how to get an item that no mob drops and no recipe makes, one line each. Empty for all others
 */
public record DropItem(String slug, String name, String fallbackIcon, List<String> sources) {
}
