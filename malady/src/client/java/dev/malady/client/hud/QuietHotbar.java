package dev.malady.client.hud;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** The hotbar goes down out of sight while nobody uses it. */
public final class QuietHotbar {
	private static final int STAYS = 60;
	private static final float DOWN_PER_TICK = 0.1f;
	private static final float UP_PER_TICK = 0.34f;
	private static final int HEIGHT = 26;
	private static final int SLOTS = Inventory.SELECTION_SIZE + 1; // and the other hand

	private static final Item[] ITEMS = new Item[SLOTS];
	private static final int[] COUNTS = new int[SLOTS];
	private static int selected = -1;
	private static int quiet;
	private static float down;
	private static float downBefore;

	private QuietHotbar() {
	}

	public static void register() {
		HudElementRegistry.replaceElement(VanillaHudElements.HOTBAR, QuietHotbar::wrap);
		ClientTickEvents.END_CLIENT_TICK.register(QuietHotbar::tick);
	}

	private static HudElement wrap(HudElement hotbar) {
		return (graphics, delta) -> {
			float now = (float) Mth.smoothstep(Mth.lerp(delta.getGameTimeDeltaPartialTick(false), downBefore, down));
			if (now >= 1) {
				return;
			}
			graphics.pose().pushMatrix();
			graphics.pose().translate(0, HEIGHT * now);
			hotbar.render(graphics, delta);
			graphics.pose().popMatrix();
		};
	}

	private static void tick(Minecraft client) {
		LocalPlayer player = client.player;
		if (player == null) {
			quiet = 0;
			return;
		}
		quiet = used(client, player) ? 0 : quiet + 1;
		downBefore = down;
		down = Mth.clamp(down + (quiet > STAYS ? DOWN_PER_TICK : -UP_PER_TICK), 0, 1);
	}

	/** Another slot, another item or number of them, a hotbar key, or something in the hand is used. Wear on a tool does not count. */
	private static boolean used(Minecraft client, LocalPlayer player) {
		Inventory inventory = player.getInventory();
		boolean used = client.screen != null || player.isUsingItem() || selected != inventory.getSelectedSlot() || client.options.keyUse.isDown() && !player.getMainHandItem().isEmpty();
		selected = inventory.getSelectedSlot();
		for (KeyMapping key : client.options.keyHotbarSlots) {
			used |= key.isDown();
		}
		for (int i = 0; i < SLOTS; i++) {
			ItemStack stack = i < Inventory.SELECTION_SIZE ? inventory.getItem(i) : player.getOffhandItem();
			used |= ITEMS[i] != stack.getItem() || COUNTS[i] != stack.getCount();
			ITEMS[i] = stack.getItem();
			COUNTS[i] = stack.getCount();
		}
		return used;
	}

	public static boolean hidden() {
		return down >= 1;
	}
}
