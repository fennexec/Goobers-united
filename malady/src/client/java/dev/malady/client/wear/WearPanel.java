package dev.malady.client.wear;

import dev.malady.wear.WearMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.Slot;

/** The panel beside the inventory, under the slots of {@link WearMenu}. */
public final class WearPanel {
	private static final ResourceLocation SLOT = ResourceLocation.withDefaultNamespace("container/slot");

	private WearPanel() {
	}

	private static int columns(int rows) {
		return (WearMenu.count() + rows - 1) / rows;
	}

	private static int width(int rows) {
		return 2 * WearMenu.MARGIN + 18 * columns(rows);
	}

	private static int height(int rows) {
		return 2 * WearMenu.MARGIN + 18 * Math.min(rows, WearMenu.count());
	}

	/** Whether a place on the screen is on the panel; left and top are those of the inventory. */
	public static boolean covers(double x, double y, int left, int top, int rows) {
		int right = left - WearMenu.GAP;
		return !WearMenu.covered && WearMenu.count() > 0 && x >= right - width(rows) && x < right && y >= top && y < top + height(rows);
	}

	public static void draw(GuiGraphics graphics, int left, int top, int rows, int mouseX, int mouseY) {
		Minecraft client = Minecraft.getInstance();
		if (WearMenu.covered || WearMenu.count() == 0 || client.player == null) {
			return;
		}
		int x1 = left - WearMenu.GAP;
		int x0 = x1 - width(rows);
		int y1 = top + height(rows);
		// As the frames of Minecraft's own screens
		graphics.fill(x0 + 2, top, x1 - 2, y1, 0xFF000000);
		graphics.fill(x0, top + 2, x1, y1 - 2, 0xFF000000);
		graphics.fill(x0 + 1, top + 1, x1 - 1, y1 - 1, 0xFF000000);
		graphics.fill(x0 + 1, top + 2, x1 - 2, y1 - 2, 0xFFFFFFFF);
		graphics.fill(x0 + 2, top + 1, x1 - 2, y1 - 2, 0xFFFFFFFF);
		graphics.fill(x0 + 3, top + 3, x1 - 1, y1 - 2, 0xFF555555);
		graphics.fill(x0 + 3, top + 3, x1 - 2, y1 - 1, 0xFF555555);
		graphics.fill(x0 + 3, top + 3, x1 - 3, y1 - 3, 0xFFC6C6C6);
		for (Slot slot : client.player.inventoryMenu.slots) {
			if (slot instanceof WearMenu.Place place && place.isActive()) {
				int x = left + WearMenu.x(place.index(), rows) - 1;
				int y = top + WearMenu.y(place.index(), rows) - 1;
				graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT, x, y, 18, 18);
				if (!place.hasItem() && client.player.containerMenu.getCarried().isEmpty() && mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18) {
					graphics.setTooltipForNextFrame(client.font, place.slot().name(), mouseX, mouseY);
				}
			}
		}
	}
}
