package dev.grimm.tides.patron;

import dev.grimm.tides.ability.AbilityState;
import dev.grimm.tides.ability.Windows;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.equipment.TidesEquipment;
import dev.grimm.tides.network.TotemRevealPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Which patron a player gets is left to chance. Totems are not crafted: each player is given one at
 * random the first time they join a world, and a Rune of Fate trades it for another.
 */
public final class Fate {

	/** Long enough after joining for the client to show the message and the effect. */
	private static final int DELAY_TICKS = 40;

	private Fate() {}

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				// Not before the loading screen is gone, or the reveal plays unseen.
				if (player.tickCount >= DELAY_TICKS && player.connection.hasClientLoaded()) {
					greet(player);
				}
			}
		});
	}

	/** Give a player their first Totem, once ever in this world. */
	public static void greet(ServerPlayer player) {
		if (player.hasAttached(TidesAttachments.RECEIVED_TOTEM) || !player.isAlive()) {
			return;
		}
		player.setAttached(TidesAttachments.RECEIVED_TOTEM, true);
		// Someone who played before Totems were given out keeps the one they have.
		if (EquipmentService.equipment(player).totem().getItem() instanceof TotemItem
				|| player.getInventory().getNonEquipmentItems().stream().anyMatch(s -> s.getItem() instanceof TotemItem)) {
			return;
		}
		TotemItem totem = pick(player.getRandom(), null);
		EquipmentService.setTotem(player, new ItemStack(totem));
		if (ServerPlayNetworking.canSend(player, TotemRevealPayload.TYPE)) {
			ServerPlayNetworking.send(player, new TotemRevealPayload(new ItemStack(totem)));
		}
		player.sendSystemMessage(Component.translatable("message.tides.chosen", totem.patron().displayName()));
	}

	/**
	 * Trade the equipped Totem for one of another patron, keeping its stage and the Soul. Returns
	 * false, telling the player why, if that is not allowed now.
	 */
	public static boolean reroll(ServerPlayer player) {
		TidesEquipment equipment = EquipmentService.equipment(player);
		if (!(equipment.totem().getItem() instanceof TotemItem current)) {
			return refuse(player, "message.tides.reroll.no_totem");
		}
		// Changing patron must not be a way around a Stage IV cooldown.
		if (!EquipmentService.canRemoveSoul(player)) {
			return refuse(player, "message.tides.reroll.soul_locked");
		}
		TotemItem next = pick(player.getRandom(), current);
		AbilityState.set(player, Windows.NONE);
		EquipmentService.setTotem(player, equipment.totem().transmuteCopy(next));
		player.sendSystemMessage(Component.translatable("message.tides.chosen", next.patron().displayName()));
		return true;
	}

	private static boolean refuse(ServerPlayer player, String message) {
		player.sendOverlayMessage(Component.translatable(message));
		return false;
	}

	private static TotemItem pick(RandomSource random, TotemItem except) {
		List<TotemItem> totems = BuiltInRegistries.ITEM.stream()
				.filter(item -> item instanceof TotemItem totem && (except == null || !totem.patron().equals(except.patron())))
				.map(TotemItem.class::cast)
				.toList();
		return totems.get(random.nextInt(totems.size()));
	}
}
