package io.github.mineboundsdrops.jei;

import io.github.mineboundsdrops.core.Drop;
import java.util.List;

/** The whole list for one item or mob, best odds first. */
record DropPage<T>(T subject, List<Drop> rows) {
}
