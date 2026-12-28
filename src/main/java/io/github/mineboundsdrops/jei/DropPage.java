package io.github.mineboundsdrops.jei;

import io.github.mineboundsdrops.core.Drop;
import java.util.ArrayList;
import java.util.List;

/** Part of the list for one item or mob. A list that is too long continues on the next page. */
record DropPage<T>(T subject, List<Drop> rows, int total, int number, int count) {
	static final int ROWS = 6;

	/** At least one page, so that a mob without listed drops can be opened too. */
	static <T> List<DropPage<T>> split(T subject, List<Drop> drops) {
		int count = Math.max(1, (drops.size() + ROWS - 1) / ROWS);
		List<DropPage<T>> pages = new ArrayList<>();

		for (int i = 0; i < count; i++) {
			pages.add(new DropPage<>(subject, List.copyOf(drops.subList(i * ROWS, Math.min(drops.size(), (i + 1) * ROWS))),
					drops.size(), i + 1, count));
		}

		return pages;
	}
}
