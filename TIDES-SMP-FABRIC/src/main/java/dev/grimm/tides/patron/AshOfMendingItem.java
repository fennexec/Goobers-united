package dev.grimm.tides.patron;

import net.minecraft.ChatFormatting;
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
import java.util.function.Consumer;
import net.minecraft.world.level.Level;

/** Used, it closes one wound and is used up. With no wound it does nothing. */
public class AshOfMendingItem extends Item {

	public AshOfMendingItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		ItemStack held = player.getItemInHand(hand);
		// Both sides see the same synchronised wound count.
		if (Wounds.get(player) <= 0) {
			if (player instanceof ServerPlayer serverPlayer) {
				serverPlayer.displayClientMessage(Component.translatable("message.tides.mend.unwounded"), true);
			}
			return InteractionResult.FAIL;
		}
		if (player instanceof ServerPlayer serverPlayer && Wounds.mend(serverPlayer)) {
			serverPlayer.displayClientMessage(Component.translatable("message.tides.mend.healed", Wounds.get(serverPlayer)), true);
			level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.AMETHYST_BLOCK_RESONATE,
					SoundSource.PLAYERS, 1.0F, 1.2F);
			dev.grimm.tides.vfx.Vfx.play(dev.grimm.tides.TidesSMP.id("common/mending"), player, player);
			held.consume(1, player);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	@SuppressWarnings("deprecation")
	public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
			Consumer<Component> lines, TooltipFlag flag) {
		lines.accept(Component.translatable("tooltip.tides.ash_of_mending").withStyle(ChatFormatting.GRAY));
	}
}
