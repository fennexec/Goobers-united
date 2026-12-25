package dev.grimm.tides.equipment;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.combat.CombatTracker;
import dev.grimm.tides.content.TidesComponents;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.patron.SoulTimers;
import dev.grimm.tides.patron.TotemItem;
import dev.grimm.tides.patron.TotemStage;
import dev.grimm.tides.patron.UpgradeItem;
import dev.grimm.tides.vfx.TidesMoments;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.gamerules.GameRules;

import java.util.ArrayList;
import java.util.List;

/** Server-side changes to a player's TIDES slots. */
public final class EquipmentService {

	private EquipmentService() {}

	public static TidesEquipment equipment(Player player) {
		return player.getAttachedOrElse(TidesAttachments.EQUIPMENT, TidesEquipment.EMPTY);
	}

	public static void set(Player player, TidesEquipment equipment) {
		TidesEquipment before = equipment(player);
		player.setAttached(TidesAttachments.EQUIPMENT, equipment);
		if (player instanceof ServerPlayer serverPlayer) {
			TidesMoments.equipmentChanged(serverPlayer, before, equipment);
		}
	}

	/** The Totem is locked in its slot while the player is in active combat. */
	public static boolean canRemoveTotem(Player player) {
		return !CombatTracker.inCombat(player);
	}

	/** The Soul stays in its slot while its cooldown runs. */
	public static boolean canRemoveSoul(Player player) {
		return AbilityService.unlimited(player)
				|| SoulTimers.of(equipment(player).soul()).lockedUntil() <= player.level().getGameTime();
	}

	/**
	 * Replace the equipped Totem. Callers check {@link #canRemoveTotem} where a player is removing it.
	 * A Soul the new contents cannot use returns to the player, unless it is locked: then it stays
	 * in its slot, doing nothing.
	 */
	public static void setTotem(ServerPlayer player, ItemStack totem) {
		TidesEquipment changed = equipment(player).withTotem(totem);
		ItemStack soul = changed.soul();
		if (!soul.isEmpty() && !changed.avatar() && canRemoveSoul(player)) {
			changed = changed.withSoul(ItemStack.EMPTY);
			set(player, changed);
			give(player, soul.copy());
		} else {
			set(player, changed);
		}
	}

	/** True if a Soul may be put into the ascension slot now. */
	public static boolean canAscend(Player player) {
		TidesEquipment equipment = equipment(player);
		return equipment.soul().isEmpty() && equipment.totem().getItem() instanceof TotemItem
				&& TotemItem.stageOf(equipment.totem()) == TotemStage.ACTIVE;
	}

	/** Move one Soul from {@code held} into the ascension slot. */
	public static boolean insertSoul(ServerPlayer player, ItemStack held) {
		if (!held.is(holder -> holder.value() == TidesContent.SOUL_OF_THE_END) || !canAscend(player)) {
			return false;
		}
		set(player, equipment(player).withSoul(held.copyWithCount(1)));
		held.shrink(1);
		return true;
	}

	/** Install the upgrade item that advances the equipped Totem from one stage to the next. */
	public static boolean upgradeTotem(ServerPlayer player, TotemStage from, TotemStage to) {
		TidesEquipment equipment = equipment(player);
		if (!(equipment.totem().getItem() instanceof TotemItem) || TotemItem.stageOf(equipment.totem()) != from) {
			return false;
		}
		ItemStack upgraded = equipment.totem().copy();
		upgraded.set(TidesComponents.TOTEM_STAGE, to);
		set(player, equipment.withTotem(upgraded));
		return true;
	}

	/**
	 * A bearer died. The equipped Totem always stays with them and a wound is counted against it; the
	 * other slots drop like equipment unless the world keeps inventories.
	 */
	public static void onDeath(ServerPlayer player, net.minecraft.world.damagesource.DamageSource source) {
		dev.grimm.tides.patron.Wounds.onDeath(player, source);
		ServerLevel level = player.level();
		TidesEquipment equipment = equipment(player);
		if (level.getGameRules().get(GameRules.KEEP_INVENTORY)) {
			ItemStack soul = equipment.soul();
			if (!soul.isEmpty() && !equipment.avatar() && canRemoveSoul(player)) {
				set(player, equipment.withSoul(ItemStack.EMPTY));
				give(player, soul.copy());
			}
			return;
		}
		List<ItemStack> stacks = new ArrayList<>(equipment.frames().values());
		stacks.add(equipment.soul());
		set(player, TidesEquipment.EMPTY.withTotem(equipment.totem()));
		for (ItemStack stack : stacks) {
			if (!stack.isEmpty()
					&& !EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP)) {
				spawn(player, stack.copy());
			}
		}
	}

	private static void give(ServerPlayer player, ItemStack stack) {
		if (!player.getInventory().add(stack) && !stack.isEmpty()) {
			spawn(player, stack);
		}
	}

	private static void spawn(ServerPlayer player, ItemStack stack) {
		ItemEntity item = new ItemEntity(player.level(), player.getX(), player.getY() + 0.5, player.getZ(), stack);
		item.setDefaultPickUpDelay();
		player.level().addFreshEntity(item);
	}
}
