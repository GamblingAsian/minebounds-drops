package io.github.mineboundsdrops.jei;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.Optional;
import mezz.jei.api.gui.ingredient.IRecipeSlotDrawable;
import mezz.jei.api.gui.inputs.IJeiInputHandler;
import mezz.jei.api.gui.inputs.IJeiUserInput;
import mezz.jei.api.gui.inputs.RecipeSlotUnderMouse;
import mezz.jei.api.gui.widgets.ISlottedRecipeWidget;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenPosition;
import net.minecraft.client.gui.navigation.ScreenRectangle;

/** The rows under a page's heading. They scroll by whole rows, with the mouse wheel or the bar on the right. */
final class DropList implements ISlottedRecipeWidget, IJeiInputHandler {
	/** Room on the right for the scroll bar and the gap next to it. */
	static final int BAR = 8;
	private static final int BAR_WIDTH = 6;

	/** Draws the text of one row whose top is at y. */
	interface RowPainter {
		void draw(GuiGraphicsExtractor graphics, int index, int y);
	}

	private final List<IRecipeSlotDrawable> slots;
	private final RowPainter painter;
	private final int top;
	private final int rowHeight;
	private final int width;
	private final int visible;
	/** Rows above the first visible one. Touchpads scroll by fractions, so it isn't always whole. */
	private double scrolled;

	DropList(List<IRecipeSlotDrawable> slots, RowPainter painter, int top, int rowHeight, int width, int visible) {
		this.slots = List.copyOf(slots);
		this.painter = painter;
		this.top = top;
		this.rowHeight = rowHeight;
		this.width = width;
		this.visible = visible;
	}

	/** Where a row's 16 pixel icon starts. */
	static int iconOffset(int rowHeight) {
		return (rowHeight - 16) / 2;
	}

	private int hidden() {
		return Math.max(0, slots.size() - visible);
	}

	private int first() {
		return (int) Math.round(scrolled);
	}

	private void scrollTo(double row) {
		scrolled = Math.clamp(row, 0, hidden());
	}

	@Override
	public ScreenPosition getPosition() {
		return new ScreenPosition(0, top);
	}

	@Override
	public ScreenRectangle getArea() {
		return new ScreenRectangle(0, top, width, visible * rowHeight);
	}

	@Override
	public ScreenRectangle getScreenRectangle() {
		return getArea();
	}

	/** The row under the mouse, or -1. */
	private int rowAt(double mouseX, double mouseY) {
		if (mouseX < 0 || mouseX >= width - BAR || mouseY < 0 || mouseY >= visible * rowHeight) {
			return -1;
		}

		int row = first() + (int) (mouseY / rowHeight);
		return row < slots.size() ? row : -1;
	}

	private IRecipeSlotDrawable place(int row) {
		IRecipeSlotDrawable slot = slots.get(row);
		slot.setPosition(2, (row - first()) * rowHeight + iconOffset(rowHeight));
		return slot;
	}

	@Override
	public Optional<RecipeSlotUnderMouse> getSlotUnderMouse(double mouseX, double mouseY) {
		int row = rowAt(mouseX, mouseY);
		return row < 0 ? Optional.empty() : Optional.of(new RecipeSlotUnderMouse(place(row), getPosition()));
	}

	@Override
	public void drawWidget(GuiGraphicsExtractor graphics, double mouseX, double mouseY) {
		int hovered = rowAt(mouseX, mouseY);
		int right = width - BAR;

		for (int row = first(); row < Math.min(slots.size(), first() + visible); row++) {
			int y = (row - first()) * rowHeight;
			graphics.fill(0, y, right, y + 1, 0x30000000);

			if (row == hovered) {
				graphics.fill(0, y + 1, right, y + rowHeight, 0x28FFFFFF);
			}

			painter.draw(graphics, row, y);
			place(row).draw(graphics, row == hovered);
		}

		if (hidden() > 0) {
			int height = visible * rowHeight;
			int thumb = thumbHeight();
			int y = (int) Math.round((height - thumb) * scrolled / hidden());
			graphics.fill(width - BAR_WIDTH, 0, width, height, 0x40000000);
			graphics.fill(width - BAR_WIDTH, y, width, y + thumb, 0xFF6A6A6A);
			graphics.fill(width - BAR_WIDTH, y, width - 1, y + thumb - 1, 0xFFB4B4B4);
		}
	}

	private int thumbHeight() {
		return Math.max(12, visible * rowHeight * visible / slots.size());
	}

	private boolean dragBar(double mouseX, double mouseY) {
		if (hidden() == 0 || mouseX < width - BAR) {
			return false;
		}

		int thumb = thumbHeight();
		scrollTo((mouseY - thumb / 2.0) / (visible * rowHeight - thumb) * hidden());
		return true;
	}

	@Override
	public boolean handleInput(double mouseX, double mouseY, IJeiUserInput input) {
		InputConstants.Key key = input.getKey();
		return key.getType() == InputConstants.Type.MOUSE && key.getValue() == InputConstants.MOUSE_BUTTON_LEFT
				&& dragBar(mouseX, mouseY);
	}

	@Override
	public boolean handleMouseDragged(double mouseX, double mouseY, InputConstants.Key button, double dragX, double dragY) {
		return button.getValue() == InputConstants.MOUSE_BUTTON_LEFT && dragBar(mouseX, mouseY);
	}

	/** Also takes the wheel when nothing is hidden, so that it doesn't jump to another page by accident. */
	@Override
	public boolean handleMouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
		scrollTo(scrolled - deltaY);
		return true;
	}
}
