package dev.nextech.mod.content.network;

import com.mojang.serialization.MapCodec;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.device.DeviceHostBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * A router, switch or access point block. Use it to see its network status. The owner or an
 * operator configures an access point with a renamed Name Tag (open network with that name) or a
 * renamed Paper (key), and a terminal with a renamed Paper (the key it presents).
 */
public class NetworkBlock extends DeviceHostBlock {
	private final NetworkKind kind;

	public NetworkBlock(NetworkKind kind, Properties properties) {
		super(properties);
		this.kind = kind;
	}

	/** @return what this block is */
	public NetworkKind kind() {
		return kind;
	}

	@Override
	protected MapCodec<? extends NetworkBlock> codec() {
		return switch (kind) {
			case ROUTER -> NetworkContent.ROUTER_CODEC;
			case SWITCH -> NetworkContent.SWITCH_CODEC;
			case ACCESS_POINT -> NetworkContent.ACCESS_POINT_CODEC;
			case TERMINAL -> throw new IllegalStateException("terminals are TerminalBlocks");
		};
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new NetworkBlockEntity(pos, state);
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand,
			BlockHitResult hit) {
		if (stack.is(NexTechContent.NETWORK_CABLE) || stack.is(NexTechContent.NETWORK_ANALYZER)) {
			return InteractionResult.PASS; // the item acts (lay a cable next to the device, analyze), not the block
		}
		Component name = stack.get(DataComponents.CUSTOM_NAME);
		boolean tag = stack.is(Items.NAME_TAG);
		boolean paper = stack.is(Items.PAPER);
		if (name == null || !(tag || paper) || (kind != NetworkKind.ACCESS_POINT && kind != NetworkKind.TERMINAL)
				|| (kind == NetworkKind.TERMINAL && !paper)) {
			return super.useItemOn(stack, state, level, pos, player, hand, hit);
		}
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (player instanceof ServerPlayer serverPlayer && level.getBlockEntity(pos) instanceof NetworkBlockEntity host) {
			serverPlayer.displayClientMessage(Component.literal(host.configure(serverPlayer, tag, name.getString())), true);
			return InteractionResult.SUCCESS_SERVER;
		}
		return InteractionResult.PASS;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (player instanceof ServerPlayer serverPlayer && level.getBlockEntity(pos) instanceof NetworkBlockEntity host) {
			host.showStatus(serverPlayer);
			return InteractionResult.SUCCESS_SERVER;
		}
		return InteractionResult.PASS;
	}
}
