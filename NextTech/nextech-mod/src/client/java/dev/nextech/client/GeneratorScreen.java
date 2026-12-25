package dev.nextech.client;

import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.GeneratorMenu;
import dev.nextech.mod.content.energy.GeneratorStarter;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

import org.lwjgl.glfw.GLFW;

import java.util.Locale;

/**
 * The generator's screen, drawn as the block looks: graphite in a metal edge, the firebox window over
 * the fuel slot, an amber tank, and what it does. All values are the server's ({@link GeneratorMenu}).
 * A twin or quad generator that stands still shows the starting game ({@link GeneratorStarter}) instead
 * of its output.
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
	// the starting game: a bar as long as GeneratorStarter.TRACK
	private static final int BAR_Y = 47;

	private AbstractButton pull;
	/** The server's time in this turn as last told, and when that was; the needle runs on in between. */
	private int turn = -1;
	private long told;

	public GeneratorScreen(GeneratorMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title, GeneratorMenu.INVENTORY_Y);
	}

	@Override
	protected void init() {
		super.init();
		controls(GeneratorMenu.TOGGLE, "Switch the generator on or off. It keeps its fuel.", menu::enabled, GeneratorMenu.REDSTONE, menu::redstone, menu::powered);
		pull = button(INFO_X, 58, 46, "Pull", "Pull the starter while the needle is in the green zone (or press Space).", this::pull);
		pull.visible = menu.playing();
	}

	@Override
	protected void containerTick() {
		super.containerTick();
		pull.visible = menu.playing();
		if (menu.turn() != turn) {
			turn = menu.turn();
			told = net.minecraft.Util.getMillis();
		}
	}

	/** Ticks into this turn as the player sees it. */
	private float moment() {
		return Math.max(0, turn) + Math.min(3, (net.minecraft.Util.getMillis() - told) / 50f);
	}

	private void pull() {
		if (menu.playing()) {
			press(GeneratorMenu.PULL + Math.round(moment() * GeneratorMenu.PULL_STEPS));
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == GLFW.GLFW_KEY_SPACE && menu.playing()) {
			pull(); // before a focused button takes the key
			return true;
		}
		return super.keyPressed(event);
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
		int level = fuel <= 0 ? 0 : (int) Math.max(1, fuel * TANK_H / capacity());
		int bottom = y + TANK_Y + TANK_H;
		if (level > 0) {
			g.fillGradient(x + TANK_X, bottom - level, x + TANK_X + TANK_W, bottom, AMBER, 0xFFC45406);
			g.fill(x + TANK_X, bottom - level, x + TANK_X + TANK_W, bottom - level + 1, AMBER_HI);
		}
		for (int i = 1; i < 4; i++) {
			g.fill(x + TANK_X, bottom - i * TANK_H / 4, x + TANK_X + 5, bottom - i * TANK_H / 4 + 1, METAL_HI);
		}
		if (menu.playing()) {
			game(g, x + INFO_X, y + BAR_Y);
			return;
		}
		well(g, x + INFO_X, y + 60, 100, 5);
		g.fill(x + INFO_X, y + 60, x + INFO_X + (int) Math.min(100, menu.produced() * 100L / output()), y + 65, GREEN);
	}

	/** The bar with its green zone and the needle, and a light for every good pull. */
	private void game(GuiGraphics g, int x, int y) {
		int done = menu.pulls();
		int from = x + menu.zone();
		int to = from + GeneratorStarter.zoneWidth(menu.size(), done);
		well(g, x, y, GeneratorStarter.TRACK, 7);
		g.fill(from, y, to, y + 7, 0xFF2C8A3C);
		g.fill(from, y, to, y + 1, GREEN);
		int needle = x + Math.round(GeneratorStarter.needle(menu.size(), done, moment()));
		g.fill(needle - 1, y - 2, needle + 1, y + 9, AMBER_HI);
		for (int i = 0; i < GeneratorStarter.pulls(menu.size()); i++) {
			int light = x + 52 + i * 10;
			well(g, light, y + 15, 6, 6);
			g.fill(light, y + 15, light + 6, y + 21, i < done ? GREEN : HOLE);
		}
	}

	private long capacity() {
		return GeneratorBlockEntity.MAX_FUEL * menu.size();
	}

	private long output() {
		return GeneratorBlockEntity.output(menu.size());
	}

	@Override
	protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
		super.renderLabels(g, mouseX, mouseY);
		String state = !menu.enabled() ? "Switched off" : menu.fuel() <= 0 ? "Needs fuel" : menu.waiting() ? "Not all loaded" : !menu.started()
				? "Start the engine" : burning() ? "Running" : "Ready, no demand";
		g.drawString(font, state, INFO_X, 22, !menu.enabled() ? RED : menu.fuel() <= 0 || !menu.started() ? AMBER : burning() ? GREEN : TEXT, false);
		g.drawString(font, String.format(Locale.ROOT, "%,d FE", menu.fuel()), INFO_X, 34, TEXT, false);
		if (!menu.playing()) {
			g.drawString(font, menu.produced() + " / " + output() + " FE/t", INFO_X, 48, DIM, false);
		}
	}

	/** How long the fuel lasts at the current output, or at full output while it idles. */
	private String lasts() {
		long seconds = menu.fuel() / (burning() ? menu.produced() : output()) / 20;
		String time = seconds >= 3600 ? seconds / 3600 + " h " + seconds % 3600 / 60 + " min" : seconds >= 120 ? seconds / 60 + " min" : seconds + " s";
		return time + (burning() ? " left at this output" : " at full output");
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
		super.render(g, mouseX, mouseY, partial);
		renderTooltip(g, mouseX, mouseY);
		if (isHovering(TANK_X, TANK_Y, TANK_W, TANK_H, mouseX, mouseY)) {
			g.setComponentTooltipForNextFrame(font, java.util.List.of(
					Component.literal(String.format(Locale.ROOT, "Fuel: %,d of %,d FE", menu.fuel(), capacity())),
					Component.literal(lasts())), mouseX, mouseY);
		}
	}
}
