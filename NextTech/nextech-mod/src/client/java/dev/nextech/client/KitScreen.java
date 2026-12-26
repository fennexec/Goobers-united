package dev.nextech.client;

import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.content.kit.MachineKitMenu;
import net.fabricmc.fabric.api.transfer.v1.client.fluid.FluidVariantRendering;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributes;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;

/** The screen of every machine of the kit: tanks on the left, its slots, its parts on the right, below them what it does. */
final class KitScreen extends DevicePanel<MachineKitMenu> {
	private static final int TANK_X = 14;
	private static final int TANK_STEP = 26;
	private static final int TANK_Y = 21;
	private static final int TANK_W = 20;
	private static final int TANK_H = 40;
	private static final int TANKS = 4;
	private static final int PART_COLUMNS = 3;
	private static final int BAR = 50;

	KitScreen(MachineKitMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title, MachineKitMenu.INVENTORY_Y);
	}

	@Override
	protected void init() {
		super.init();
		controls(MachineKitMenu.TOGGLE, "Switch the machine on or off. It keeps what is in it.", () -> menu.view().enabled(), MachineKitMenu.REDSTONE,
				() -> RedstoneControl.values()[Math.floorMod(menu.view().redstone(), RedstoneControl.values().length)], () -> menu.view().powered());
	}

	private int light() {
		return !menu.view().enabled() ? RED : menu.view().running() ? GREEN : AMBER;
	}

	private List<MachineKitMenu.Tank> tanks() {
		List<MachineKitMenu.Tank> all = menu.view().tanks();
		return all.subList(0, Math.min(TANKS, all.size()));
	}

	private int partX(int i) {
		int count = menu.view().parts().size();
		int columns = Math.min(count, PART_COLUMNS);
		return 168 - 18 * columns + 18 * (i % PART_COLUMNS);
	}

	private static int partY(int i) {
		return 21 + 18 * (i / PART_COLUMNS);
	}

	/** Parts are shown where no slot is: a machine with slots on the right shows none. */
	private boolean showsParts() {
		int parts = menu.view().parts().size();
		return parts > 0 && parts <= 2 * PART_COLUMNS && menu.slots.stream().limit(menu.slots.size() - 36L).noneMatch(s -> s.x + 17 > partX(0));
	}

	@Override
	protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
		MachineKitMenu.View view = menu.view();
		int x = leftPos;
		int y = topPos;
		panel(g, light());
		slots(g);
		List<MachineKitMenu.Tank> tanks = tanks();
		for (int i = 0; i < tanks.size(); i++) {
			tank(g, tanks.get(i), x + TANK_X + i * TANK_STEP, y + TANK_Y);
		}
		if (showsParts()) {
			for (int i = 0; i < view.parts().size(); i++) {
				g.fill(x + partX(i), y + partY(i), x + partX(i) + 17, y + partY(i) + 17, DEEP);
				g.renderItem(view.parts().get(i), x + partX(i), y + partY(i));
			}
		}
		if (view.progress() >= 0) {
			well(g, x + 118, y + 62, BAR, 3);
			g.fill(x + 118, y + 62, x + 118 + Math.round(BAR * view.progress()), y + 65, GREEN);
		}
		if (view.maxEnergy() > 0) {
			well(g, x + 118, y + 70, BAR, 5);
			g.fill(x + 118, y + 70, x + 118 + (int) Math.min(BAR, view.energy() * BAR / view.maxEnergy()), y + 75, AMBER);
		}
	}

	private static void tank(GuiGraphics g, MachineKitMenu.Tank tank, int x, int y) {
		well(g, x, y, TANK_W, TANK_H);
		TextureAtlasSprite sprite = tank.fluid().isBlank() || tank.amount() == 0 ? null : FluidVariantRendering.getSprite(tank.fluid());
		if (sprite != null) {
			int high = Math.clamp(tank.amount() * TANK_H / tank.capacity(), 1, TANK_H);
			int colour = 0xFF000000 | FluidVariantRendering.getColor(tank.fluid());
			g.enableScissor(x, y + TANK_H - high, x + TANK_W, y + TANK_H);
			for (int v = TANK_H; v > 0; v -= 16) {
				for (int u = 0; u < TANK_W; u += 16) {
					g.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x + u, y + v - 16, 16, 16, colour);
				}
			}
			g.disableScissor();
		}
		for (int i = 1; i < 4; i++) {
			g.fill(x, y + i * TANK_H / 4, x + 4, y + i * TANK_H / 4 + 1, METAL_HI);
		}
	}

	@Override
	protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
		super.renderLabels(g, mouseX, mouseY);
		String text = menu.view().text();
		int room = menu.view().maxEnergy() > 0 || menu.view().progress() >= 0 ? 106 : 160;
		g.drawString(font, font.width(text) <= room ? text : font.plainSubstrByWidth(text, room - font.width("…")) + "…", 8, 68, menu.view().enabled() && !menu.view().running() ? TEXT : light(), false);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
		super.render(g, mouseX, mouseY, partial);
		MachineKitMenu.View view = menu.view();
		List<MachineKitMenu.Tank> tanks = tanks();
		for (int i = 0; i < tanks.size(); i++) {
			MachineKitMenu.Tank tank = tanks.get(i);
			if (isHovering(TANK_X + i * TANK_STEP, TANK_Y, TANK_W, TANK_H, mouseX, mouseY)) {
				g.setComponentTooltipForNextFrame(font, List.of(tank.amount() == 0 ? Component.literal("Empty") : FluidVariantAttributes.getName(tank.fluid()),
						Component.literal(String.format(Locale.ROOT, "%,d of %,d mB", Math.ceilDiv(tank.amount(), 81L), tank.capacity() / 81)).withColor(DIM)), mouseX, mouseY);
			}
		}
		if (showsParts()) {
			for (int i = 0; i < view.parts().size(); i++) {
				ItemStack part = view.parts().get(i);
				if (isHovering(partX(i), partY(i), 16, 16, mouseX, mouseY)) {
					g.setTooltipForNextFrame(font, part, mouseX, mouseY);
				}
			}
		}
		if (view.maxEnergy() > 0 && isHovering(118, 69, BAR, 7, mouseX, mouseY)) {
			g.setTooltipForNextFrame(font, Component.literal(String.format(Locale.ROOT, "%,d of %,d FE/t", view.energy(), view.maxEnergy())), mouseX, mouseY);
		}
		if (view.text().length() > 0 && font.width(view.text()) > 106 && isHovering(8, 67, 106, 10, mouseX, mouseY)) {
			g.setTooltipForNextFrame(font, Component.literal(view.text()), mouseX, mouseY);
		}
	}
}
