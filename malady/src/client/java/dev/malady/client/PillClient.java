package dev.malady.client;

import dev.malady.treatment.Medicine;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** One pill for one press of the use key, however long it is held. */
public final class PillClient {
	private static boolean taken;

	private PillClient() {
	}

	static void register() {
		ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
			if (stack.getItem() instanceof Medicine) {
				lines.add(Math.min(1, lines.size()), Component.translatable("malady.pills", Medicine.left(stack), Medicine.PILLS).withStyle(ChatFormatting.GRAY));
			}
		});
	}

	/** Once a tick. */
	static void tick(Minecraft client) {
		if (client.player == null || !client.options.keyUse.isDown()) {
			taken = false;
		} else if (client.player.isUsingItem() && client.player.getUseItem().getItem() instanceof Medicine) {
			taken = true;
		}
	}

	/** Whether the key is still held from the last pill. */
	public static boolean waits() {
		return taken;
	}
}
