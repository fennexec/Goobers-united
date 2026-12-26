package dev.nextech.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nextech.mod.content.kit.KitContent;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.lang.ref.WeakReference;
import java.util.List;

/** The line in the tooltip of a machine's frame and parts: hold the forward key to see how the machine is built. */
final class GuideHint {
	/** Ticks the key is held. */
	private static final int HOLD = 10;
	private static final int BARS = 24;

	private static ItemStack aimed = ItemStack.EMPTY;
	private static int unseen;
	private static ItemStack asked = ItemStack.EMPTY;
	private static WeakReference<Object> askedIn = new WeakReference<>(null);
	private static List<Guide> answer = List.of();
	private static int held;

	private GuideHint() {
	}

	/** Adds the line; also tells which item the mouse is on. */
	static void tooltip(ItemStack stack, List<Component> lines) {
		Minecraft client = Minecraft.getInstance();
		if (!client.isSameThread() || !usable(client)) {
			return;
		}
		List<Guide> guides = guides(client, stack);
		if (guides.isEmpty()) {
			return;
		}
		if (!ItemStack.isSameItem(aimed, stack)) {
			aimed = stack.copy();
			held = 0;
		}
		unseen = 0;
		int full = BARS * held / HOLD;
		lines.add(held == 0 ? Component.literal("Hold ").append(client.options.keyUp.getTranslatedKeyMessage().copy().withStyle(ChatFormatting.WHITE)).append(" ").append(guides.size() == 1 ? "to see how it is built" : "to see what to build")
				.withStyle(ChatFormatting.DARK_GRAY)
				: Component.literal("|".repeat(full)).withStyle(ChatFormatting.GOLD).append(Component.literal("|".repeat(BARS - full)).withStyle(ChatFormatting.DARK_GRAY)));
	}

	/** The machine frame is for everything; other things lead to what they are needed for. Remembered for the item last asked for. */
	private static List<Guide> guides(Minecraft client, ItemStack stack) {
		if (client.level != askedIn.get() || !ItemStack.isSameItem(asked, stack)) {
			asked = stack.copy();
			askedIn = new WeakReference<>(client.level);
			answer = stack.is(KitContent.FRAME_ITEM) ? Guide.all(client.level) : Guide.about(client.level, stack);
		}
		return answer;
	}

	/** Not while something is carried or typed. */
	private static boolean usable(Minecraft client) {
		return client.level != null && client.screen instanceof AbstractContainerScreen<?> screen && screen.getMenu().getCarried().isEmpty()
				&& !(screen.getFocused() instanceof EditBox box && box.canConsumeInput());
	}

	static void tick(Minecraft client) {
		if (aimed.isEmpty()) {
			return;
		}
		if (++unseen > 3 || !usable(client)) {
			aimed = ItemStack.EMPTY;
			held = 0;
			return;
		}
		InputConstants.Key key = KeyBindingHelper.getBoundKeyOf(client.options.keyUp);
		if (key.getType() != InputConstants.Type.KEYSYM || key.equals(InputConstants.UNKNOWN) || !InputConstants.isKeyDown(client.getWindow(), key.getValue())) {
			held = 0;
		} else if (++held >= HOLD) {
			List<Guide> guides = guides(client, aimed);
			aimed = ItemStack.EMPTY;
			held = 0;
			client.setScreen(guides.size() == 1 ? new GuideScreen(guides, 0, client.screen, null) : new BuildMenuScreen(guides, client.screen, null));
		}
	}
}
