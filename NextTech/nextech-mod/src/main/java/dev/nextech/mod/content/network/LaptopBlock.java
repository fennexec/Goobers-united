package dev.nextech.mod.content.network;

import com.mojang.serialization.MapCodec;
import dev.nextech.mod.content.energy.EnergyBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.Map;

/**
 * The laptop. Use it to switch it on and open its screen; sneak-use to switch it on or off. A
 * renamed Paper sets the key it presents to secured wireless networks. Energy cables connect to
 * every face; network cables attach like on a terminal.
 */
public final class LaptopBlock extends NetworkBlock implements EnergyBlock {
	/** Which way the keyboard faces (towards the player who placed it). */
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	/** Switched on: the lid is open and the screen lit (server mirror of the laptop's state). */
	public static final BooleanProperty ON = BooleanProperty.create("on");

	private static final Map<Direction, VoxelShape> CLOSED = shapes(false);
	private static final Map<Direction, VoxelShape> OPEN = shapes(true);

	public LaptopBlock(Properties properties) {
		super(NetworkKind.LAPTOP, properties);
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(ON, false));
	}

	@Override
	protected MapCodec<? extends NetworkBlock> codec() {
		return NetworkContent.LAPTOP_CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, ON);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		return state.rotate(mirror.getRotation(state.getValue(FACING)));
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return (state.getValue(ON) ? OPEN : CLOSED).get(state.getValue(FACING));
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new LaptopBlockEntity(pos, state);
	}

	@Override
	public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		if (level.isClientSide()) {
			return null;
		}
		return createTickerHelper(type, NetworkContent.LAPTOP_BLOCK_ENTITY, (l, pos, s, laptop) -> laptop.serverTick((ServerLevel) l));
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) {
			if (!state.getValue(ON) || player.isShiftKeyDown()) {
				dev.nextech.mod.device.DeviceTouch.listener.touched(pos);
			}
			return InteractionResult.SUCCESS;
		}
		if (!(player instanceof ServerPlayer serverPlayer) || !(level.getBlockEntity(pos) instanceof LaptopBlockEntity laptop)) {
			return InteractionResult.PASS;
		}
		if (player.isShiftKeyDown() && laptop.isOn()) {
			laptop.switchOff("Shut down by " + player.getName().getString());
			level.playSound(null, pos, SoundEvents.WOODEN_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.5f, 1.6f);
			return InteractionResult.SUCCESS_SERVER;
		}
		if (!laptop.isOn()) {
			if (!laptop.switchOn()) {
				serverPlayer.displayClientMessage(Component.literal("No power: the battery is empty. Connect the laptop to a powered energy cable.")
						.withStyle(ChatFormatting.RED), true);
				return InteractionResult.SUCCESS_SERVER;
			}
			level.playSound(null, pos, SoundEvents.WOODEN_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.5f, 1.6f);
			if (player.isShiftKeyDown()) {
				return InteractionResult.SUCCESS_SERVER;
			}
		}
		dev.nextech.mod.sync.LaptopActions.open(serverPlayer, laptop);
		return InteractionResult.SUCCESS_SERVER;
	}

	// ------------------------------------------------------------------ carrying (docs/COMPUTER_SYSTEM.md §2.13)

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.@Nullable LivingEntity placer,
			net.minecraft.world.item.ItemStack stack) {
		super.setPlacedBy(level, pos, state, placer, stack);
		if (!level.isClientSide() && level.getBlockEntity(pos) instanceof LaptopBlockEntity laptop) {
			laptop.placedFrom(stack.get(NetworkContent.CARRIED_LAPTOP), placer == null ? null : placer.getUUID());
		}
	}

	/** Breaking in creative mode drops nothing, but a used laptop is handed over anyway (as a filled shulker box is). */
	@Override
	public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
		if (!level.isClientSide() && player.preventsBlockDrops() && level.getBlockEntity(pos) instanceof LaptopBlockEntity laptop) {
			laptop.carry().ifPresent(c -> {
				net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(this);
				stack.set(NetworkContent.CARRIED_LAPTOP, c);
				popResource(level, pos, stack);
			});
		}
		return super.playerWillDestroy(level, pos, state, player);
	}

	// ------------------------------------------------------------------ shapes

	private static Map<Direction, VoxelShape> shapes(boolean open) {
		Map<Direction, VoxelShape> out = new EnumMap<>(Direction.class);
		for (Direction facing : Direction.Plane.HORIZONTAL) {
			VoxelShape base = box(facing, 2, 0, 2, 14, 1, 12);
			VoxelShape lid = open ? box(facing, 2, 1, 11, 14, 10, 16) : box(facing, 2, 1, 2, 14, 2, 12);
			out.put(facing, Shapes.or(base, lid));
		}
		return out;
	}

	/** A box given for a laptop facing north, turned to face {@code facing}. */
	private static VoxelShape box(Direction facing, double x1, double y1, double z1, double x2, double y2, double z2) {
		return switch (facing) {
			case EAST -> Block.box(16 - z2, y1, x1, 16 - z1, y2, x2);
			case SOUTH -> Block.box(16 - x2, y1, 16 - z2, 16 - x1, y2, 16 - z1);
			case WEST -> Block.box(z1, y1, 16 - x2, z2, y2, 16 - x1);
			default -> Block.box(x1, y1, z1, x2, y2, z2);
		};
	}
}
