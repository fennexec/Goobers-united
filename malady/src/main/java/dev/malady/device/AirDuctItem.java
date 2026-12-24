package dev.malady.device;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;

/** Placed like any block; sneaking, it goes into the block that is used. */
final class AirDuctItem extends BlockItem {
	AirDuctItem(Block block, Properties properties) {
		super(block, properties);
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		Player player = context.getPlayer();
		BlockPos pos = context.getClickedPos();
		if (player == null || !context.isSecondaryUseActive() || !HiddenDucts.hides(context.getLevel().getBlockState(pos))) {
			return super.useOn(context);
		}
		if (!player.mayUseItemAt(pos, context.getClickedFace(), context.getItemInHand())) {
			return InteractionResult.FAIL;
		}
		if (context.getLevel() instanceof ServerLevel level) {
			if (!level.mayInteract(player, pos)) {
				return InteractionResult.FAIL;
			}
			boolean there = HiddenDucts.at(level, pos);
			boolean done = HiddenDucts.put(level, pos);
			player.displayClientMessage(Component.translatable("malady.duct." + (done ? "hidden" : there ? "there" : "full")), true);
			if (!done) {
				return InteractionResult.FAIL;
			}
			context.getItemInHand().consume(1, player);
			level.playSound(null, pos, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 0.6f, 0.9f);
		}
		return InteractionResult.SUCCESS;
	}
}
