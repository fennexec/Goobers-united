package dev.nextech.client;

import dev.nextech.mod.laptop.AppIcons;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * An application as the desktop shows it: on the desktop, in the launcher, on the taskbar, in its window's
 * title and on its notifications. Built from the laptop's built-in applications and the server's app list,
 * so no application needs its own desktop code. Its icon is a GUI sprite ({@link AppIcons}; NexTech's own
 * apps), else an item's picture (another mod's app that names an item), else a lettered tile.
 *
 * @param id     the application's id ({@code local:...} for the built-in ones)
 * @param title  its name
 * @param sprite the GUI sprite drawn as its icon, or null
 * @param item   the item drawn as its icon when there is no sprite, or null for a lettered tile
 * @param server whether it is a server application (an {@link dev.nextech.mod.laptop.LaptopApp})
 */
record DesktopEntry(String id, String title, @Nullable ResourceLocation sprite, @Nullable ItemStack item, boolean server) {
	/** Prefix of the built-in applications' ids. */
	static final String LOCAL = "local:";

	static DesktopEntry local(String name, String title, String icon) {
		return create(LOCAL + name, title, icon, false);
	}

	static DesktopEntry server(String id, String title, String icon) {
		return create(id, title, icon, true);
	}

	private static DesktopEntry create(String id, String title, String icon, boolean server) {
		ResourceLocation key = icon.isEmpty() ? null : ResourceLocation.tryParse(icon);
		if (key != null && AppIcons.isSprite(icon)) {
			return new DesktopEntry(id, title, key, null, server);
		}
		return new DesktopEntry(id, title, null, item(key), server);
	}

	private static @Nullable ItemStack item(@Nullable ResourceLocation key) {
		if (key == null) {
			return null;
		}
		Item item = BuiltInRegistries.ITEM.getOptional(key).orElse(Items.AIR);
		return item == Items.AIR ? null : new ItemStack(item);
	}

	/** Draws the 16×16 icon. */
	void drawIcon(GuiGraphics g, Font font, int x, int y) {
		if (sprite != null && drawSprite(g, sprite, x, y)) {
			return;
		}
		if (item != null) {
			g.renderFakeItem(item, x, y);
			return;
		}
		int hue = Math.floorMod(id.hashCode(), 6);
		int[] colors = {0xFF2F6F8F, 0xFF6F4F8F, 0xFF8F6F2F, 0xFF2F8F5F, 0xFF8F3F3F, 0xFF4F5F8F};
		g.fill(x + 1, y + 1, x + 15, y + 15, colors[hue]);
		String letter = title.isEmpty() ? "?" : title.substring(0, 1).toUpperCase(Locale.ROOT);
		g.drawCenteredString(font, letter, x + 8, y + 4, 0xFFFFFFFF);
	}

	/**
	 * Draws a 16×16 GUI sprite.
	 *
	 * @return false (nothing drawn) if the sprite is not in the GUI atlas, so a missing icon never shows as
	 *         the missing-texture pattern
	 */
	static boolean drawSprite(GuiGraphics g, ResourceLocation sprite, int x, int y) {
		TextureAtlas atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.GUI);
		if (atlas.getSprite(sprite) == atlas.missingSprite()) {
			return false;
		}
		g.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, 16, 16);
		return true;
	}
}
