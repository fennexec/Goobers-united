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

import java.util.EnumMap;
import java.util.Map;

/**
 * An item that sits in one of a Totem's progression slots and provides one stage. It is not used
 * up: the Totem's stage says which items are installed, and degradation gives them back.
 */
public class UpgradeItem extends Item {

	/** One item per stage above Passive. */
	private static final Map<TotemStage, UpgradeItem> BY_STAGE = new EnumMap<>(TotemStage.class);

	private final TotemStage from;
	private final TotemStage to;

	public UpgradeItem(Properties properties, TotemStage from, TotemStage to) {
		super(properties);
		this.from = from;
		this.to = to;
		if (to.ordinal() != from.ordinal() + 1 || BY_STAGE.putIfAbsent(to, this) != null) {
			throw new IllegalArgumentException("Exactly one upgrade item per stage step: " + from + " to " + to);
		}
	}

	/** The item installed in the slot that provides {@code stage}. */
	public static UpgradeItem providing(TotemStage stage) {
		UpgradeItem item = BY_STAGE.get(stage);
		if (item == null) {
			throw new IllegalStateException("No upgrade item provides " + stage);
		}
		return item;
	}

	public TotemStage from() {
		return from;
	}

	public TotemStage to() {
		return to;
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (player instanceof ServerPlayer serverPlayer) {
			if (CombatTracker.inCombat(serverPlayer)) {
				EquipmentMenu.refuseInCombat(serverPlayer);
				return InteractionResult.FAIL;
			}
			if (!EquipmentService.upgradeTotem(serverPlayer, from, to)) {
				serverPlayer.sendOverlayMessage(
						Component.translatable("message.tides.upgrade_needs", from.displayName()));
				return InteractionResult.FAIL;
			}
			player.getItemInHand(hand).shrink(1);
			serverPlayer.sendOverlayMessage(Component.translatable("message.tides.upgraded", to.displayName()));
		}
		return InteractionResult.SUCCESS;
	}
}
