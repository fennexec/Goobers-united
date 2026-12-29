package dev.grimm.tides.equipment;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.GameRules;

import java.util.List;

/** Server-side changes to a player's Frame slots. */
public final class EquipmentService {

	private EquipmentService() {}

	public static TidesEquipment equipment(Player player) {
		return dev.grimm.tides.platform.Attach.get(player, TidesAttachments.EQUIPMENT, TidesEquipment.EMPTY);
	}

	public static void set(Player player, TidesEquipment equipment) {
		dev.grimm.tides.platform.Attach.set(player, TidesAttachments.EQUIPMENT, equipment);
	}

	/**
	 * A player died. Learned and chosen abilities always stay; a wound may be counted; the Frames drop
	 * like equipment unless the world keeps inventories.
	 */
	public static void onDeath(ServerPlayer player, net.minecraft.world.damagesource.DamageSource source) {
		dev.grimm.tides.patron.Wounds.onDeath(player, source);
		ServerLevel level = player.serverLevel();
		if (level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) {
			return;
		}
		List<ItemStack> stacks = List.copyOf(equipment(player).frames().values());
		set(player, TidesEquipment.EMPTY);
		for (ItemStack stack : stacks) {
			if (!stack.isEmpty() && !EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP)) {
				ItemEntity item = new ItemEntity(level, player.getX(), player.getY() + 0.5, player.getZ(), stack.copy());
				item.setDefaultPickUpDelay();
				level.addFreshEntity(item);
			}
		}
	}
}
