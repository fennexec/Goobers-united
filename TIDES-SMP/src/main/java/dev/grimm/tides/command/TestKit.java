package dev.grimm.tides.command;

import dev.grimm.tides.ability.AbilityState;
import dev.grimm.tides.content.TidesBlocks;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.patron.Wounds;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.Map;

/** Items and resets for testing by hand. Used by {@code /totem kit} and {@code /totem reset}. */
final class TestKit {

	private TestKit() {}

	static void give(ServerPlayer player) {
		var enchantments = player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
		ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
		sword.enchant(enchantments.getOrThrow(Enchantments.SHARPNESS), 5);
		stacks(player, sword, new ItemStack(Items.SHIELD), new ItemStack(Items.BOW), new ItemStack(Items.ARROW, 64),
				new ItemStack(TidesContent.ARBITER_TOTEM), new ItemStack(TidesContent.BULWARK_TOTEM),
				new ItemStack(TidesContent.DRIFTER_TOTEM), new ItemStack(TidesContent.MIRAGE_TOTEM),
				new ItemStack(TidesContent.MARAUDER_TOTEM), new ItemStack(TidesContent.FARSIGHT_TOTEM),
				new ItemStack(TidesContent.HERMIT_TOTEM), new ItemStack(TidesContent.WRAITH_TOTEM),
				new ItemStack(TidesContent.SEED_OF_LIFE, 8), new ItemStack(TidesContent.DEMON_HEART, 8),
				new ItemStack(TidesContent.SOUL_OF_THE_END), new ItemStack(TidesContent.RUNE_OF_FATE, 8),
				new ItemStack(TidesContent.ASH_OF_MENDING, 16),
				new ItemStack(TidesContent.RESONANCE_IN_A_BOTTLE, 4), new ItemStack(TidesContent.ATTUNED_SOUL, 4), new ItemStack(TidesBlocks.TOTEM_SHRINE_ITEM, 4),
				new ItemStack(TidesContent.STOLEN_HEART, 4),
				new ItemStack(Items.GOLDEN_APPLE, 16), new ItemStack(Items.COOKED_BEEF, 32),
				new ItemStack(Items.ENDER_PEARL, 16), new ItemStack(Items.WIND_CHARGE, 16),
				new ItemStack(Items.FIREWORK_ROCKET, 16), new ItemStack(Items.ELYTRA),
				new ItemStack(Items.TOTEM_OF_UNDYING, 2), new ItemStack(Items.WATER_BUCKET));
		for (var slot : new Object[][] {{EquipmentSlot.HEAD, Items.NETHERITE_HELMET},
				{EquipmentSlot.CHEST, Items.NETHERITE_CHESTPLATE}, {EquipmentSlot.LEGS, Items.NETHERITE_LEGGINGS},
				{EquipmentSlot.FEET, Items.NETHERITE_BOOTS}}) {
			ItemStack piece = new ItemStack((Item) slot[1]);
			piece.enchant(enchantments.getOrThrow(Enchantments.PROTECTION), 4);
			stacks(player, piece);
		}
		TidesContent.FRAMES.values().forEach(frame -> stacks(player, new ItemStack(frame)));
		player.sendSystemMessage(Component.literal("Test items added to your inventory. Wear the armour yourself."));
	}

	private static void stacks(ServerPlayer player, ItemStack... stacks) {
		for (ItemStack stack : stacks) {
			if (!player.getInventory().add(stack)) {
				net.minecraft.world.level.block.Block.popResource(player.level(), player.blockPosition(), stack);
			}
		}
	}

	/** Clear cooldowns, running abilities, Resonance, wounds and effects; heal. */
	static void reset(ServerPlayer player) {
		player.setAttached(TidesAttachments.COOLDOWNS, Map.of());
		AbilityState.set(player, dev.grimm.tides.ability.Windows.NONE);
		player.setAttached(TidesAttachments.RESONANCE, 0);
		Wounds.set(player, 0);
		player.removeAllEffects();
		player.clearFire();
		player.setHealth(player.getMaxHealth());
		player.getFoodData().setFoodLevel(20);
		player.removeAttached(TidesAttachments.COMBAT_UNTIL);
		player.sendSystemMessage(Component.literal("Timers, wounds, Resonance and effects cleared."));
	}

}
