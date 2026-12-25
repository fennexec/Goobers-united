package dev.grimm.tides.patron;

import dev.grimm.tides.combat.CombatTracker;
import dev.grimm.tides.equipment.EquipmentMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/** Using it rerolls the equipped Totem's patron. It is spent. */
public class RuneOfFateItem extends Item {

	public RuneOfFateItem(Properties properties) {
		super(properties);
	}

	@Override
	@SuppressWarnings("deprecation")
	public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
			Consumer<Component> lines, TooltipFlag flag) {
		lines.accept(Component.translatable("tooltip.tides.rune_of_fate").withStyle(net.minecraft.ChatFormatting.GRAY));
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (player instanceof ServerPlayer serverPlayer) {
			if (CombatTracker.inCombat(serverPlayer)) {
				EquipmentMenu.refuseInCombat(serverPlayer);
				return InteractionResult.FAIL;
			}
			if (!Fate.reroll(serverPlayer)) {
				return InteractionResult.FAIL;
			}
			player.getItemInHand(hand).consume(1, player);
			level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ENCHANTMENT_TABLE_USE,
					SoundSource.PLAYERS, 1, 0.8F);
		}
		return InteractionResult.SUCCESS;
	}
}
