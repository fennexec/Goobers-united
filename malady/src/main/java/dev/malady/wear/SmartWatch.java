package dev.malady.wear;

import com.mojang.serialization.Codec;
import dev.malady.Malady;
import dev.malady.device.Devices;
import dev.malady.food.MaladyItems;
import dev.nextech.mod.api.ItemCharging;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.Map;

/** Measures its wearer as long as its battery lasts. NexTech's charging pad fills it. */
public final class SmartWatch extends Item {
	/** FE in a thing's battery. What does not have this needs none. */
	public static final DataComponentType<Long> CHARGE = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, Malady.id("charge"),
			DataComponentType.<Long>builder().persistent(Codec.LONG).networkSynchronized(ByteBufCodecs.VAR_LONG).build());
	public static final long CAPACITY = 96_000;
	/** Each minute it is worn: it lasts two hours, six days of the game. */
	static final long USE = 800;
	private static final int MINUTE = 1200;

	public SmartWatch(Properties properties) {
		super(properties.stacksTo(1).component(CHARGE, CAPACITY));
	}

	/** After the items. */
	public static void register() {
		ItemCharging.register(MaladyItems.SMART_WATCH, CAPACITY, CHARGE);
	}

	/** Whether something has energy, or needs none. */
	public static boolean works(ItemStack stack) {
		return stack.getOrDefault(CHARGE, 1L) > 0;
	}

	/** How full its battery is; 1 % is the last that is shown. */
	public static int percent(ItemStack stack) {
		return Mth.clamp((int) Math.ceilDiv(100 * stack.getOrDefault(CHARGE, 0L), CAPACITY), 0, 100);
	}

	/** The watch that a player wears and that has energy, else one without, else an empty stack. */
	public static ItemStack of(Player player) {
		ItemStack good = Wearing.find(player, stack -> stack.is(MaladyItems.SMART_WATCH) && works(stack));
		return good.isEmpty() ? Wearing.find(player, stack -> stack.is(MaladyItems.SMART_WATCH)) : good;
	}

	/** Once a tick for each player. */
	public static void tick(ServerPlayer player) {
		if (player.level().getGameTime() % MINUTE == 0) {
			minute(player);
		}
	}

	static void minute(ServerPlayer player) {
		for (Map.Entry<WearSlot, ItemStack> each : Wearing.all(player).entrySet()) {
			ItemStack stack = each.getValue();
			if (!stack.is(MaladyItems.SMART_WATCH) || !works(stack)) {
				continue;
			}
			int before = percent(stack);
			ItemStack used = stack.copy();
			used.set(CHARGE, Math.max(0, stack.getOrDefault(CHARGE, 0L) - USE));
			Wearing.set(player, each.getKey(), used);
			boolean empty = !works(used);
			if (empty || before > 10 && percent(used) <= 10) {
				player.displayClientMessage(Component.translatable("malady.watch." + (empty ? "empty" : "low")), true);
				player.level().playSound(null, player.getX(), player.getY(), player.getZ(), Devices.MONITOR_BEEP, SoundSource.PLAYERS, 0.4f, empty ? 0.7f : 1.3f);
			}
		}
	}

	@Override
	public boolean isBarVisible(ItemStack stack) {
		return percent(stack) < 100;
	}

	@Override
	public int getBarWidth(ItemStack stack) {
		return Math.round(13 * percent(stack) / 100f);
	}

	@Override
	public int getBarColor(ItemStack stack) {
		int percent = percent(stack);
		return percent <= 10 ? 0xF2453D : percent <= 30 ? 0xF2B33D : 0x4BE07C;
	}
}
