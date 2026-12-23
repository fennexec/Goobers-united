package dev.nextech.mod.content.machine;

import dev.nextech.mod.api.ItemCharging;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Charging pad: put a laptop (or any item with a {@link Charger}) on it with a use, take it off with an empty hand. */
public final class ChargingPadBlock extends MachineBlock {
	private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 3, 15);

	public ChargingPadBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return MachineContent.PAD_CODEC;
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new ChargingPadBlockEntity(pos, state);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		if (!ItemCharging.knows(stack) || !(level.getBlockEntity(pos) instanceof ChargingPadBlockEntity pad)) {
			return super.useItemOn(stack, state, level, pos, player, hand, hit);
		}
		if (!(level instanceof ServerLevel server)) {
			return InteractionResult.SUCCESS;
		}
		if (!pad.isEmpty()) {
			tell(player, Component.literal("There is something on it already: " + pad.status()));
		} else if (ItemCharging.read(server, stack.copyWithCount(1)) == null) {
			tell(player, Component.literal("This one cannot be charged"));
		} else {
			pad.put(stack.split(1), player); // in creative too: a laptop is one device, not a supply
			level.playSound(null, pos, SoundEvents.METAL_PLACE, SoundSource.BLOCKS, 0.5f, 1.4f);
			tell(player, Component.literal(pad.getItem(0).getHoverName().getString() + " " + pad.percent() + "%" + (pad.isEnabled() ? "" : ", but the pad is switched off")));
		}
		return InteractionResult.SUCCESS_SERVER;
	}

	@Override
	protected void open(Player player, MachineBlockEntity machine) {
		if (!(machine instanceof ChargingPadBlockEntity pad)) {
			return;
		}
		if (pad.isEmpty()) {
			tell(player, Component.literal(pad.isEnabled() ? "Use it with a laptop or another item with a battery to charge it" : "The charging pad is switched off"));
			return;
		}
		String was = pad.status();
		ItemStack taken = pad.take();
		if (player.getMainHandItem().isEmpty()) {
			player.setItemInHand(InteractionHand.MAIN_HAND, taken);
		} else if (!player.getInventory().add(taken)) {
			player.drop(taken, false);
		}
		player.level().playSound(null, pad.getBlockPos(), SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.3f, 1.2f);
		tell(player, Component.literal(was));
	}
}
