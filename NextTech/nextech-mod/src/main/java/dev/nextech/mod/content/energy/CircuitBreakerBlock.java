package dev.nextech.mod.content.energy;

import dev.nextech.mod.device.DeviceMounting;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.item.context.BlockPlaceContext;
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
public final class CircuitBreakerBlock extends EnergyDeviceBlock implements DeviceMounting.MountedDevice {
	/** Codec required by vanilla block serialization. */
	public static final MapCodec<CircuitBreakerBlock> CODEC = simpleCodec(CircuitBreakerBlock::new);
	/** Client-visible mirror of the trip state. */
	public static final BooleanProperty TRIPPED = BooleanProperty.create("tripped");

	/** Floor, wall mounting (H3); shapes in pixels, facing north. */
	static final DeviceMounting MOUNTING = new DeviceMounting(DeviceMounting.FLOOR_OR_WALL,
			new double[][] {{2, 0, 6, 14, 12, 10}}, new double[][] {{2, 2, 12, 14, 14, 16}});

	public CircuitBreakerBlock(Properties properties) {
		super(properties);
		registerDefaultState(MOUNTING.defaults(stateDefinition.any().setValue(TRIPPED, false)));
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) {
			if (state.getValue(TRIPPED) || player.isShiftKeyDown()) {
				dev.nextech.mod.device.DeviceTouch.listener.touched(pos);
			}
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
		MOUNTING.addProperties(builder);
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new CircuitBreakerBlockEntity(pos, state);
	}

	@Override
	public DeviceMounting mounting() {
		return MOUNTING;
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return MOUNTING.placement(defaultBlockState(), context);
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		return MOUNTING.rotate(state, rotation);
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		return MOUNTING.mirror(state, mirror);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return MOUNTING.shape(state);
	}
}
