package dev.nextech.client;

import dev.nextech.mod.content.energy.RedstoneControl;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** What the screens of NexTech's devices share: graphite in a metal edge, a status light, wells, and the two buttons. */
abstract class DevicePanel<M extends AbstractContainerMenu> extends AbstractContainerScreen<M> {
	static final int EDGE = 0xFF141518;
	static final int METAL = 0xFF6C717A;
	static final int METAL_HI = 0xFF989EA8;
	static final int BODY = 0xFF303338;
	static final int DEEP = 0xFF212327;
	static final int HOLE = 0xFF141518;
	static final int SLOT = 0xFF5A5F68;
	static final int TEXT = 0xFFE2E6E3;
	static final int DIM = 0xFF9AA0A8;
	static final int AMBER = 0xFFFFA624;
	static final int AMBER_HI = 0xFFFFD278;
	static final int GREEN = 0xFF48DC60;
	static final int RED = 0xFFE84034;

	DevicePanel(M menu, Inventory inventory, Component title, int inventoryY) {
		super(menu, inventory, title);
		imageWidth = 176;
		imageHeight = inventoryY + 82;
		inventoryLabelY = inventoryY - 11;
	}

	/** Adds the on/off and the redstone button. */
	final void controls(int toggle, String tip, BooleanSupplier enabled, int redstone, Supplier<RedstoneControl> mode, BooleanSupplier powered) {
		int y = topPos + inventoryLabelY - 17;
		addRenderableWidget(new Control(leftPos + 8, y, 50, () -> press(toggle), tip, () -> enabled.getAsBoolean() ? "On" : "Off", enabled, GREEN));
		addRenderableWidget(new Control(leftPos + 62, y, 106, () -> press(redstone), "What a redstone signal does: nothing, run only while powered, or stop while powered.",
				() -> switch (mode.get()) {
					case IGNORE -> "Redstone: ignored";
					case ON_WHEN_POWERED -> "Redstone: runs";
					case OFF_WHEN_POWERED -> "Redstone: stops";
				}, powered, RED));
	}

	/** Presses one of the menu's buttons on the server. */
	final void press(int button) {
		minecraft.gameMode.handleInventoryButtonClick(menu.containerId, button);
	}

	/** Adds a button of a screen's own (place within the panel). */
	final AbstractButton button(int x, int y, int width, String label, String tip, Runnable action) {
		return addRenderableWidget(new Control(leftPos + x, topPos + y, width, action, tip, () -> label, () -> true, AMBER));
	}

	/** As {@link #button}, but its label and light follow the server. */
	final AbstractButton toggle(int x, int y, int width, Runnable action, String tip, Supplier<String> label, BooleanSupplier lit) {
		return addRenderableWidget(new Control(leftPos + x, topPos + y, width, action, tip, label, lit, GREEN));
	}

	final void panel(GuiGraphics g, int light) {
		int x = leftPos;
		int y = topPos;
		g.fill(x, y, x + imageWidth, y + imageHeight, EDGE);
		g.fill(x + 1, y + 1, x + imageWidth - 1, y + imageHeight - 1, METAL);
		g.fill(x + 1, y + 1, x + imageWidth - 1, y + 2, METAL_HI);
		g.fill(x + 3, y + 3, x + imageWidth - 3, y + imageHeight - 3, BODY);
		g.fill(x + 3, y + 3, x + imageWidth - 3, y + 16, DEEP);
		g.fill(x + imageWidth - 14, y + 7, x + imageWidth - 9, y + 12, light);
	}

	final void slots(GuiGraphics g) {
		for (Slot slot : menu.slots) {
			int x = leftPos + slot.x;
			int y = topPos + slot.y;
			well(g, x, y, 16, 16);
			g.fill(x, y, x + 16, y + 16, SLOT); // light enough for dark items
		}
	}

	static void well(GuiGraphics g, int x, int y, int w, int h) {
		g.fill(x - 1, y - 1, x + w + 1, y + h + 1, METAL);
		g.fill(x - 1, y - 1, x + w, y, EDGE);
		g.fill(x - 1, y - 1, x, y + h, EDGE);
		g.fill(x, y, x + w, y + h, HOLE);
	}

	@Override
	protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
		g.drawString(font, title, 8, 6, TEXT, false);
		g.drawString(font, playerInventoryTitle, 8, inventoryLabelY, DIM, false);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
		super.render(g, mouseX, mouseY, partial);
		renderTooltip(g, mouseX, mouseY);
	}

	/** A button: the server does what it says, and the label follows the server. */
	private final class Control extends AbstractButton {
		private final Runnable action;
		private final Supplier<String> label;
		private final BooleanSupplier lit;
		private final int colour;

		private Control(int x, int y, int width, Runnable action, String tip, Supplier<String> label, BooleanSupplier lit, int colour) {
			super(x, y, width, 14, Component.empty());
			this.action = action;
			this.label = label;
			this.lit = lit;
			this.colour = colour;
			setTooltip(Tooltip.create(Component.literal(tip)));
		}

		@Override
		public Component getMessage() {
			return Component.literal(label.get());
		}

		@Override
		public void onPress(InputWithModifiers input) {
			action.run();
		}

		@Override
		protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
			int x = getX();
			int y = getY();
			g.fill(x, y, x + width, y + height, EDGE);
			g.fill(x + 1, y + 1, x + width - 1, y + height - 1, isHoveredOrFocused() ? METAL : 0xFF4E525A);
			g.fill(x + 1, y + 1, x + width - 1, y + 2, METAL_HI);
			g.fill(x + 4, y + 5, x + 8, y + 9, lit.getAsBoolean() ? colour : HOLE);
			g.drawString(font, label.get(), x + 11, y + 3, TEXT, false);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput out) {
			defaultButtonNarrationText(out);
		}
	}
}
