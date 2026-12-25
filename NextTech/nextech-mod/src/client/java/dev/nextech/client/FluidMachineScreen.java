package dev.nextech.client;

import dev.nextech.mod.content.fluid.FluidMachineBlock.Kind;
import dev.nextech.mod.content.fluid.FluidMachineBlockEntity;
import dev.nextech.mod.content.fluid.FluidMachineMenu;
import dev.nextech.mod.content.machine.ProcessorBlockEntity;
import net.fabricmc.fabric.api.transfer.v1.client.fluid.FluidVariantRendering;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributes;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import java.util.List;

/** The screen of melter, mixer and bottler: tanks and slots from left to right, what happens between, and the power. */
final class FluidMachineScreen extends DevicePanel<FluidMachineMenu> {
	private static final int TANK_Y = 21;
	private static final int TANK_W = 20;
	private static final int TANK_H = 40;

	FluidMachineScreen(FluidMachineMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title, FluidMachineMenu.INVENTORY_Y);
	}

	@Override
	protected void init() {
		super.init();
		controls(FluidMachineMenu.TOGGLE, "Switch the machine on or off. It keeps what is in it.", menu::enabled, FluidMachineMenu.REDSTONE, menu::redstone, menu::powered);
	}

	/** Where each tank is; -1 for one this machine does not have. */
	private int tankX(int tank) {
		return switch (menu.kind()) {
			case MELTER -> tank == FluidMachineBlockEntity.OUT ? 130 : -1;
			case MIXER -> tank == 0 ? 14 : tank == 1 ? 40 : 142;
			case BOTTLER -> tank == 0 ? 14 : -1;
		};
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
		for (int i = 0; i < FluidMachineBlockEntity.TANKS; i++) {
			if (tankX(i) >= 0) {
				tank(g, i, x + tankX(i), y + TANK_Y);
			}
		}
		int from = menu.kind() == Kind.MELTER ? 52 : 74;
		int to = menu.kind() == Kind.MELTER ? 120 : 130;
		well(g, x + from, y + 41, to - from, 6);
		g.fill(x + from, y + 41, x + from + (to - from) * menu.permille() / 1000, y + 47, menu.kind() == Kind.MELTER ? AMBER : GREEN);
		well(g, x + 118, y + 70, 50, 5);
		long rate = menu.kind().rate();
		g.fill(x + 118, y + 70, x + 118 + (int) Math.min(50, menu.received() * 50L / rate), y + 75, menu.received() < rate ? AMBER : GREEN);
	}

	private void tank(GuiGraphics g, int tank, int x, int y) {
		well(g, x, y, TANK_W, TANK_H);
		FluidVariant fluid = FluidVariant.of(menu.fluid(tank));
		TextureAtlasSprite sprite = fluid.isBlank() || menu.amount(tank) == 0 ? null : FluidVariantRendering.getSprite(fluid);
		if (sprite != null) {
			int high = Math.clamp((long) menu.amount(tank) * TANK_H / FluidMachineBlockEntity.TANK_MB, 1, TANK_H);
			int colour = 0xFF000000 | FluidVariantRendering.getColor(fluid);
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
		String state = switch (menu.state()) {
			case OFF -> "Switched off";
			case IDLE -> menu.kind() == Kind.MELTER ? "Waiting for items" : "Waiting for fluid";
			case FULL -> "Output is full";
			case NO_POWER -> "No power";
			case WORKING -> menu.received() < menu.kind().rate() ? "Low power, slower" : "Working " + menu.permille() / 10 + "%";
		};
		g.drawString(font, state, 8, 68, menu.state() == ProcessorBlockEntity.State.IDLE ? TEXT : light(), false);
		String power = menu.received() + " FE/t";
		g.drawString(font, power, 114 - font.width(power), 68, DIM, false);
	}

	@Override
	public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
		super.render(g, mouseX, mouseY, partial);
		for (int i = 0; i < FluidMachineBlockEntity.TANKS; i++) {
			if (tankX(i) >= 0 && isHovering(tankX(i), TANK_Y, TANK_W, TANK_H, mouseX, mouseY)) {
				boolean empty = menu.amount(i) == 0;
				g.setComponentTooltipForNextFrame(font, List.of(empty ? Component.literal("Empty") : FluidVariantAttributes.getName(FluidVariant.of(menu.fluid(i))),
						Component.literal(String.format(java.util.Locale.ROOT, "%,d of %,d mB", menu.amount(i), FluidMachineBlockEntity.TANK_MB)).withColor(DIM)), mouseX, mouseY);
			}
		}
	}
}
