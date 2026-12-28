package io.github.mineboundsdrops.core;

/** Somewhere a mob can be found, such as "Forest Camp" at 394, 88, 335. */
public record Place(String name, int x, int y, int z) {
	/** Written the way the wiki does. */
	public String coordinates() {
		return x + ", " + y + ", " + z;
	}
}
