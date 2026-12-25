package dev.grimm.tides.patron;

import dev.grimm.tides.combat.CombatTracker;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.equipment.EquipmentService;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

/** The Soul of the End. Using it puts it into the ascension slot; it is never consumed. */
public class SoulItem extends Item {

	public SoulItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (player instanceof ServerPlayer serverPlayer) {
			if (CombatTracker.inCombat(serverPlayer)) {
				EquipmentMenu.refuseInCombat(serverPlayer);
				return InteractionResult.FAIL;
			}
			if (!EquipmentService.insertSoul(serverPlayer, player.getItemInHand(hand))) {
				serverPlayer.sendOverlayMessage(Component.translatable("message.tides.soul_needs_active"));
				return InteractionResult.FAIL;
			}
			serverPlayer.sendOverlayMessage(Component.translatable("message.tides.avatar"));
		}
		return InteractionResult.SUCCESS;
	}
}
