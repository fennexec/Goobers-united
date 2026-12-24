package dev.malady.client.wear;

import com.mojang.blaze3d.platform.InputConstants;
import dev.malady.client.TreatingClient;
import dev.malady.client.screen.WatchScreen;
import dev.malady.food.MaladyItems;
import dev.malady.injury.Trauma;
import dev.malady.wear.SmartWatch;
import dev.malady.wear.WearSlot;
import dev.malady.wear.WearSlots;
import dev.malady.wear.Wearable;
import dev.malady.wear.Wearing;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.world.level.Level;

import java.util.Locale;

/** How Malady's own things to wear look. */
public final class WearClient {
	private static final KeyMapping KEY = new KeyMapping("key.malady.watch", InputConstants.KEY_J, TreatingClient.CATEGORY);

	private WearClient() {
	}

	public static boolean isKey(KeyEvent event) {
		return KEY.matches(event);
	}

	/** The hour of the day, as clocks have it: the sun rises at six. */
	public static String time(Level level) {
		long minutes = (level.getDayTime() + 6000) % 24000 * 60 / 1000;
		return String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60);
	}

	private static void tick(Minecraft client) {
		while (KEY.consumeClick()) {
			if (client.player == null || client.screen != null || client.player.isSpectator() || Trauma.collapsed(client.player)) {
				continue;
			}
			if (SmartWatch.of(client.player).isEmpty()) {
				client.player.displayClientMessage(Component.translatable("malady.watch.none"), true);
			} else {
				client.setScreen(new WatchScreen());
			}
		}
	}

	public static void register() {
		KeyBindingHelper.registerKeyBinding(KEY);
		ClientTickEvents.END_CLIENT_TICK.register(WearClient::tick);
		WearLayer.register();
		WearRenderer.register(MaladyItems.SMART_WATCH, new WatchRenderer());
		WearRenderer.register(MaladyItems.SURGICAL_MASK, new ItemOnBody(0, -2.3f, -1.35f, 0.6f));
		WearRenderer.register(MaladyItems.SCARF, new ItemOnBody(0, 3.7f, 0, 0.7f));
		WearRenderer glasses = new ItemOnBody(0, -4, -0.45f, 0.64f);
		WearRenderer overMask = new ItemOnBody(0, -4.1f, -1.05f, 0.66f);
		WearRenderer.register(MaladyItems.SUNGLASSES, (view, poses, collector, light) ->
				(Wearing.get(view.player(), WearSlots.FACE).isEmpty() ? glasses : overMask).render(view, poses, collector, light));
		ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
			Wearable wearable = stack.get(Wearable.COMPONENT);
			if (wearable == null) {
				return;
			}
			lines.add(Component.translatable("malady.wear.worn_on", ComponentUtils.formatList(wearable.slots(), WearSlot::name)).withStyle(ChatFormatting.GRAY));
			if (stack.is(MaladyItems.SMART_WATCH)) {
				lines.add(Component.translatable("malady.watch.charge", SmartWatch.percent(stack)).withStyle(SmartWatch.percent(stack) <= 10 ? ChatFormatting.RED : ChatFormatting.GRAY));
				lines.add(Component.translatable("malady.watch.hint").withStyle(ChatFormatting.DARK_GRAY));
				lines.add(Component.translatable("malady.watch.open", KEY.getTranslatedKeyMessage()).withStyle(ChatFormatting.DARK_GRAY));
			} else if (stack.is(MaladyItems.SURGICAL_MASK)) {
				lines.add(Component.translatable("malady.mask.hint").withStyle(ChatFormatting.DARK_GRAY));
			} else if (stack.is(MaladyItems.SUNGLASSES)) {
				lines.add(Component.translatable("malady.sunglasses.hint").withStyle(ChatFormatting.DARK_GRAY));
			} else if (stack.is(MaladyItems.SCARF)) {
				lines.add(Component.translatable("malady.scarf.hint").withStyle(ChatFormatting.DARK_GRAY));
			}
		});
	}
}
