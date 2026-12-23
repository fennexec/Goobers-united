package dev.nextech.client;

import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.GeneratorMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

import java.util.Locale;

/**
 * The generator's screen, drawn as the block looks: graphite in a metal edge, the firebox window over
 * the fuel slot, an amber tank, and what it does. All values are the server's ({@link GeneratorMenu}).
 */
public final class GeneratorScreen extends AbstractContainerScreen<GeneratorMenu> {
	private static final int EDGE = 0xFF141518;
	private static final int METAL = 0xFF6C717A;
	private static final int METAL_HI = 0xFF989EA8;
	private static final int BODY = 0xFF303338;
	private static final int DEEP = 0xFF212327;
	private static final int HOLE = 0xFF141518;
	private static final int SLOT = 0xFF5A5F68;
	private static final int TEXT = 0xFFE2E6E3;
	private static final int DIM = 0xFF9AA0A8;
	private static final int AMBER = 0xFFFFA624;
	private static final int AMBER_HI = 0xFFFFD278;
	private static final int GREEN = 0xFF48DC60;
	private static final int RED = 0xFFE84034;
	private static final ResourceLocation FIRE = ResourceLocation.fromNamespaceAndPath("nextech", "textures/block/generator_fire.png");
	private static final int FIRE_FRAMES = 12;

	// the tank and the text beside it
	private static final int TANK_X = 44;
	private static final int TANK_Y = 22;
	private static final int TANK_W = 16;
	private static final int TANK_H = 50;
	private static final int INFO_X = 68;

	public GeneratorScreen(GeneratorMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title);
		imageWidth = 176;
		imageHeight = 186;
		inventoryLabelY = GeneratorMenu.INVENTORY_Y - 11;
	}

	@Override
	protected void init() {
		super.init();
		addRenderableWidget(new Control(leftPos + 8, topPos + 76, 50, GeneratorMenu.TOGGLE));
		addRenderableWidget(new Control(leftPos + 62, topPos + 76, 106, GeneratorMenu.REDSTONE));
	}

	private boolean burning() {
		return menu.produced() > 0;
	}

	@Override
	protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
		int x = leftPos;
		int y = topPos;
		g.fill(x, y, x + imageWidth, y + imageHeight, EDGE);
		g.fill(x + 1, y + 1, x + imageWidth - 1, y + imageHeight - 1, METAL);
		g.fill(x + 1, y + 1, x + imageWidth - 1, y + 2, METAL_HI);
		g.fill(x + 3, y + 3, x + imageWidth - 3, y + imageHeight - 3, BODY);
		g.fill(x + 3, y + 3, x + imageWidth - 3, y + 16, DEEP);
		g.fill(x + imageWidth - 14, y + 7, x + imageWidth - 9, y + 12, !menu.enabled() ? RED : burning() ? GREEN : AMBER);

		// the firebox window: the same flame as on the block, twice its size
		well(g, x + 11, y + 22, 28, 28);
		if (burning()) {
			int frame = (int) (net.minecraft.Util.getMillis() / 100 % FIRE_FRAMES);
			g.blit(RenderPipelines.GUI_TEXTURED, FIRE, x + 11, y + 22, 3, 4 + 16 * frame, 28, 28, 7, 8, 16, 16 * FIRE_FRAMES);
		}
		for (Slot slot : menu.slots) {
			well(g, x + slot.x, y + slot.y, 16, 16);
			g.fill(x + slot.x, y + slot.y, x + slot.x + 16, y + slot.y + 16, SLOT); // light enough for coal
		}

		well(g, x + TANK_X, y + TANK_Y, TANK_W, TANK_H);
		long fuel = menu.fuel();
		int level = fuel <= 0 ? 0 : (int) Math.max(1, fuel * TANK_H / GeneratorBlockEntity.MAX_FUEL);
		int bottom = y + TANK_Y + TANK_H;
		if (level > 0) {
			g.fillGradient(x + TANK_X, bottom - level, x + TANK_X + TANK_W, bottom, AMBER, 0xFFC45406);
			g.fill(x + TANK_X, bottom - level, x + TANK_X + TANK_W, bottom - level + 1, AMBER_HI);
		}
		for (int i = 1; i < 4; i++) {
			g.fill(x + TANK_X, bottom - i * TANK_H / 4, x + TANK_X + 5, bottom - i * TANK_H / 4 + 1, METAL_HI);
		}
		well(g, x + INFO_X, y + 60, 100, 5);
		g.fill(x + INFO_X, y + 60, x + INFO_X + (int) Math.min(100, menu.produced() * 100L / GeneratorBlockEntity.OUTPUT), y + 65, GREEN);
	}

	private static void well(GuiGraphics g, int x, int y, int w, int h) {
		g.fill(x - 1, y - 1, x + w + 1, y + h + 1, METAL);
		g.fill(x - 1, y - 1, x + w, y, EDGE);
		g.fill(x - 1, y - 1, x, y + h, EDGE);
		g.fill(x, y, x + w, y + h, HOLE);
	}

	@Override
	protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
		g.drawString(font, title, 8, 6, TEXT, false);
		g.drawString(font, playerInventoryTitle, GeneratorMenu.INVENTORY_X, inventoryLabelY, DIM, false);
		String state = !menu.enabled() ? "Switched off" : menu.fuel() <= 0 ? "Needs fuel" : burning() ? "Running" : "Ready, no demand";
		g.drawString(font, state, INFO_X, 22, !menu.enabled() ? RED : menu.fuel() <= 0 ? AMBER : burning() ? GREEN : TEXT, false);
		g.drawString(font, String.format(Locale.ROOT, "%,d FE", menu.fuel()), INFO_X, 34, TEXT, false);
		g.drawString(font, menu.produced() + " / " + GeneratorBlockEntity.OUTPUT + " FE/t", INFO_X, 48, DIM, false);
	}

	/** How long the fuel lasts at the current output, or at full output while it idles. */
	private String lasts() {
		long seconds = menu.fuel() / (burning() ? menu.produced() : GeneratorBlockEntity.OUTPUT) / 20;
		String time = seconds >= 3600 ? seconds / 3600 + " h " + seconds % 3600 / 60 + " min" : seconds >= 120 ? seconds / 60 + " min" : seconds + " s";
		return time + (burning() ? " left at this output" : " at full output");
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
		super.render(g, mouseX, mouseY, partial);
		renderTooltip(g, mouseX, mouseY);
		if (isHovering(TANK_X, TANK_Y, TANK_W, TANK_H, mouseX, mouseY)) {
			g.setComponentTooltipForNextFrame(font, java.util.List.of(
					Component.literal(String.format(Locale.ROOT, "Fuel: %,d of %,d FE", menu.fuel(), GeneratorBlockEntity.MAX_FUEL)),
					Component.literal(lasts())), mouseX, mouseY);
		}
	}

	/** One of the two buttons; the server does what it says and the label follows the server. */
	private final class Control extends net.minecraft.client.gui.components.AbstractButton {
		private final int action;

		private Control(int x, int y, int width, int action) {
			super(x, y, width, 14, Component.empty());
			this.action = action;
			setTooltip(Tooltip.create(Component.literal(action == GeneratorMenu.TOGGLE ? "Switch the generator on or off. It keeps its fuel."
					: "What a redstone signal does: nothing, run only while powered, or stop while powered.")));
		}

		private String label() {
			if (action == GeneratorMenu.TOGGLE) {
				return menu.enabled() ? "On" : "Off";
			}
			return switch (menu.redstone()) {
				case IGNORE -> "Redstone: ignored";
				case ON_WHEN_POWERED -> "Redstone: runs";
				case OFF_WHEN_POWERED -> "Redstone: stops";
			};
		}

		@Override
		public Component getMessage() {
			return Component.literal(label());
		}

		@Override
		public void onPress(net.minecraft.client.input.InputWithModifiers input) {
			minecraft.gameMode.handleInventoryButtonClick(menu.containerId, action);
		}

		@Override
		protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
			int x = getX();
			int y = getY();
			g.fill(x, y, x + width, y + height, EDGE);
			g.fill(x + 1, y + 1, x + width - 1, y + height - 1, isHoveredOrFocused() ? METAL : 0xFF4E525A);
			g.fill(x + 1, y + 1, x + width - 1, y + 2, METAL_HI);
			boolean lit = action == GeneratorMenu.TOGGLE ? menu.enabled() : menu.powered();
			g.fill(x + 4, y + 5, x + 8, y + 9, lit ? action == GeneratorMenu.TOGGLE ? GREEN : RED : HOLE);
			g.drawString(font, label(), x + 11, y + 3, TEXT, false);
		}

		@Override
		protected void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput out) {
			defaultButtonNarrationText(out);
		}
	}
}
