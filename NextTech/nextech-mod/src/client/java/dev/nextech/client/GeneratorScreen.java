package dev.nextech.client;

import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.GeneratorMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

import java.util.Locale;

/**
 * The generator's screen, drawn as the block looks: graphite in a metal edge, the firebox window over
 * the fuel slot, an amber tank, and what it does. All values are the server's ({@link GeneratorMenu}).
 */
public final class GeneratorScreen extends DevicePanel<GeneratorMenu> {
	private static final ResourceLocation FIRE = ResourceLocation.fromNamespaceAndPath("nextech", "textures/block/generator_fire.png");
	private static final int FIRE_FRAMES = 12;

	// the tank and the text beside it
	private static final int TANK_X = 44;
	private static final int TANK_Y = 22;
	private static final int TANK_W = 16;
	private static final int TANK_H = 50;
	private static final int INFO_X = 68;

	public GeneratorScreen(GeneratorMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title, GeneratorMenu.INVENTORY_Y);
	}

	@Override
	protected void init() {
		super.init();
		controls(GeneratorMenu.TOGGLE, "Switch the generator on or off. It keeps its fuel.", menu::enabled, GeneratorMenu.REDSTONE, menu::redstone, menu::powered);
	}

	private boolean burning() {
		return menu.produced() > 0;
	}

	@Override
	protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
		int x = leftPos;
		int y = topPos;
		panel(g, !menu.enabled() ? RED : burning() ? GREEN : AMBER);

		// the firebox window: the same flame as on the block, twice its size
		well(g, x + 11, y + 22, 28, 28);
		if (burning()) {
			int frame = (int) (net.minecraft.Util.getMillis() / 100 % FIRE_FRAMES);
			g.blit(RenderPipelines.GUI_TEXTURED, FIRE, x + 11, y + 22, 3, 4 + 16 * frame, 28, 28, 7, 8, 16, 16 * FIRE_FRAMES);
		}
		slots(g);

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

	@Override
	protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
		super.renderLabels(g, mouseX, mouseY);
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
}
