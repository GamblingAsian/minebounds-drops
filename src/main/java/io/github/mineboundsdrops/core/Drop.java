package io.github.mineboundsdrops.core;

/** Rarity belongs to the pair: one item can be Common from one mob and Uncommon from another. */
public record Drop(Mob mob, DropItem item, Rarity rarity) {
}
