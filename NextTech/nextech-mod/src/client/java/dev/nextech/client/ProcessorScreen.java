package dev.nextech.client;

import dev.nextech.mod.content.machine.ProcessorBlock;
import dev.nextech.mod.content.machine.ProcessorBlockEntity;
import dev.nextech.mod.content.machine.ProcessorMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/** The electric furnace's and the crusher's screen: in, what happens to it, out, and the power it gets. */
final class ProcessorScreen extends DevicePanel<ProcessorMenu> {
	private static final int COIL_FRAMES = 8;
	private static final int BAR_X = 50;
	private static final int BAR_W = 76;

	ProcessorScreen(ProcessorMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title, ProcessorMenu.INVENTORY_Y);
	}

	@Override
	protected void init() {
		super.init();
		controls(ProcessorMenu.TOGGLE, "Switch the machine on or off. It keeps its items.", menu::enabled, ProcessorMenu.REDSTONE, menu::redstone, menu::powered);
	}

	private int light() {
		return switch (menu.state()) {
			case OFF, FULL -> RED;
			case NO_POWER -> AMBER;
			case WORKING -> GREEN;
			case IDLE -> DIM;
		};
	}

	@Override
	protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
		int x = leftPos;
		int y = topPos;
		panel(g, light());
		slots(g);
		// the way from in to out: the furnace's coils, the crusher's two rollers, filling up as the item does
		well(g, x + BAR_X, y + 26, BAR_W, 28);
		boolean working = menu.state() == ProcessorBlockEntity.State.WORKING;
		int done = menu.permille() * BAR_W / 1000;
		if (menu.kind() == ProcessorBlock.Kind.FURNACE) {
			int frame = working ? (int) (net.minecraft.Util.getMillis() / 120 % COIL_FRAMES) : -1;
			for (int i = 0; i < 3; i++) {
				g.fill(x + BAR_X + 3, y + 30 + i * 8, x + BAR_X + BAR_W - 3, y + 33 + i * 8, frame < 0 ? 0xFF3A3D43 : 0xFFC4500C);
				if (frame >= 0) {
					int glow = (frame + i * 3) % COIL_FRAMES * (BAR_W - 6) / COIL_FRAMES;
					g.fill(x + BAR_X + 3 + glow, y + 30 + i * 8, x + Math.min(BAR_X + BAR_W - 3, BAR_X + 3 + glow + 14), y + 33 + i * 8, AMBER_HI);
				}
			}
		} else {
			int turn = working ? (int) (net.minecraft.Util.getMillis() / 90 % 6) : 0;
			for (int i = -1; i <= BAR_W / 6; i++) {
				int up = Math.clamp(BAR_X + i * 6 + turn, BAR_X, BAR_X + BAR_W - 3);
				int down = Math.clamp(BAR_X + (i + 1) * 6 - turn, BAR_X, BAR_X + BAR_W - 3);
				g.fill(x + up, y + 27, x + up + 3, y + 37, METAL);
				g.fill(x + down, y + 43, x + down + 3, y + 53, METAL_HI);
			}
		}
		g.fill(x + BAR_X, y + 56, x + BAR_X + BAR_W, y + 58, HOLE);
		g.fill(x + BAR_X, y + 56, x + BAR_X + done, y + 58, GREEN);
		// power
		well(g, x + 118, y + 66, 50, 5);
		g.fill(x + 118, y + 66, x + 118 + (int) Math.min(50, menu.received() * 50L / menu.rate()), y + 71, menu.received() < menu.rate() ? AMBER : GREEN);
	}

	@Override
	protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
		super.renderLabels(g, mouseX, mouseY);
		String state = switch (menu.state()) {
			case OFF -> "Switched off";
			case IDLE -> menu.getSlot(ProcessorBlockEntity.INPUT).hasItem() ? "Cannot use this" : "Waiting for items";
			case FULL -> "Output is full";
			case NO_POWER -> "No power";
			case WORKING -> menu.received() < menu.rate() ? "Low power, slower" : "Working " + menu.permille() / 10 + "%";
		};
		g.drawString(font, state, 8, 64, light() == DIM ? TEXT : light(), false);
		String power = menu.received() + " FE/t";
		g.drawString(font, power, 114 - font.width(power), 64, DIM, false);
	}
}
