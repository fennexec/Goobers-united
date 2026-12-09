package dev.nextech.mod.content.energy;

import com.mojang.serialization.MapCodec;
import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.energy.EnergyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * Circuit breaker. Use: resets it when tripped, otherwise shows its state. Sneak-use with an empty
 * hand: trips it by hand. {@link #TRIPPED} only <b>mirrors</b> the persisted trip state (device
 * state store) for clients; editing the block state does not trip or reset the breaker.
 */
public final class CircuitBreakerBlock extends EnergyDeviceBlock {
	/** Codec required by vanilla block serialization. */
	public static final MapCodec<CircuitBreakerBlock> CODEC = simpleCodec(CircuitBreakerBlock::new);
	/** Client-visible mirror of the trip state. */
	public static final BooleanProperty TRIPPED = BooleanProperty.create("tripped");

	public CircuitBreakerBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(TRIPPED, false));
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		Optional<EnergyWorld> world = NexTechRuntime.energy();
		Optional<DeviceId> id = level.getBlockEntity(pos) instanceof CircuitBreakerBlockEntity host ? host.deviceId() : Optional.empty();
		if (world.isEmpty() || id.isEmpty()) {
			return InteractionResult.PASS;
		}
		boolean tripped = world.get().breakerState(id.get(), CircuitBreakerBlockEntity.STATE).tripped();
		EnergyWorld.ActionResult result;
		String message;
		if (player.isShiftKeyDown() && !tripped) {
			result = world.get().tripBreaker(id.get());
			message = "Breaker tripped";
		} else if (tripped) {
			result = world.get().resetBreaker(id.get());
			message = "Breaker reset";
		} else {
			if (player instanceof ServerPlayer serverPlayer) {
				EnergyInspection.inspect(serverPlayer, level, pos);
			}
			return InteractionResult.SUCCESS_SERVER;
		}
		if (result == EnergyWorld.ActionResult.DONE) {
			level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4f, tripped ? 0.6f : 0.4f);
			player.displayClientMessage(Component.literal(message), true);
		} else {
			player.displayClientMessage(Component.literal("Breaker not active yet; try again next tick"), true);
		}
		return InteractionResult.SUCCESS_SERVER;
	}

	@Override
	protected MapCodec<? extends CircuitBreakerBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(TRIPPED);
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new CircuitBreakerBlockEntity(pos, state);
	}
}
