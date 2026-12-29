package dev.grimm.tides.lifesteal;

import dev.grimm.tides.config.TidesConfig;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** A heart that fell because the killer was full. Anyone below the maximum can take it in. */
public class StolenHeartItem extends Item {

	public StolenHeartItem(Properties properties) {
		super(properties);
	}

	@Override
	public net.minecraft.world.InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
		if (player instanceof ServerPlayer serverPlayer) {
			TidesConfig.Lifesteal rules = TidesConfig.get().lifesteal;
			int hearts = LifestealService.hearts(serverPlayer);
			if (!LifestealService.on(serverPlayer.serverLevel()) || hearts >= rules.maxHearts) {
				serverPlayer.displayClientMessage(Component.translatable("message.tides.lifesteal.full"), true);
				return net.minecraft.world.InteractionResultHolder.fail(player.getItemInHand(hand));
			}
			LifestealService.setHearts(serverPlayer, hearts + 1);
			player.getItemInHand(hand).shrink(1);
			serverPlayer.displayClientMessage(Component.translatable("message.tides.lifesteal.used", hearts + 1), true);
		}
		return net.minecraft.world.InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
	}
}
