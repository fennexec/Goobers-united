package dev.malady.device;

import com.mojang.serialization.MapCodec;
import dev.nextech.mod.device.DeviceHostBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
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

import java.util.Map;

/** Every device of Malady: it faces the one who placed it and shows whether it works. The rest is in its {@link DeviceBlockEntity}. */
public class DeviceBlock extends DeviceHostBlock {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	/** At work, or for a monitor and a fridge: switched on and supplied. */
	public static final BooleanProperty LIT = BlockStateProperties.LIT;

	interface Factory {
		DeviceBlockEntity create(BlockPos pos, BlockState state);
	}

	private final Factory factory;
	private final Map<Direction, VoxelShape> shapes;
	private final boolean onWall;

	/**
	 * @param shape  facing south
	 * @param onWall hangs on a wall behind it
	 */
	DeviceBlock(Properties properties, VoxelShape shape, boolean onWall, Factory factory) {
		super(properties);
		this.factory = factory;
		this.shapes = Map.of(Direction.SOUTH, shape, Direction.WEST, turned(shape, 1), Direction.NORTH, turned(shape, 2), Direction.EAST, turned(shape, 3));
		this.onWall = onWall;
		registerDefaultState(defaultBlockState().setValue(FACING, Direction.SOUTH).setValue(LIT, false));
	}

	private static VoxelShape turned(VoxelShape shape, int quarters) {
		VoxelShape next = shape;
		for (int i = 0; i < quarters; i++) {
			VoxelShape[] sum = {Shapes.empty()};
			next.forAllBoxes((x0, y0, z0, x1, y1, z1) -> sum[0] = Shapes.or(sum[0], Shapes.box(1 - z1, y0, x0, 1 - z0, y1, x1)));
			next = sum[0];
		}
		return next;
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return MapCodec.unit(this);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, LIT);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return shapes.get(state.getValue(FACING));
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		if (!onWall) {
			return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
		}
		for (Direction towards : context.getNearestLookingDirections()) {
			BlockPos wall = context.getClickedPos().relative(towards);
			if (towards.getAxis().isHorizontal() && context.getLevel().getBlockState(wall).isFaceSturdy(context.getLevel(), wall, towards.getOpposite())) {
				return defaultBlockState().setValue(FACING, towards.getOpposite());
			}
		}
		return null;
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
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return factory.create(pos, state);
	}

	@Override
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		return (l, pos, s, entity) -> {
			if (entity instanceof DeviceBlockEntity device) {
				if (l instanceof ServerLevel server) {
					device.tick(server);
				} else {
					device.clientTick(l);
				}
			}
		};
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		if (stack.isEmpty() || !(level.getBlockEntity(pos) instanceof DeviceBlockEntity device) || !device.accepts(stack)) {
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}
		if (player instanceof ServerPlayer user) {
			device.put(user, hand, stack);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (player instanceof ServerPlayer user && level.getBlockEntity(pos) instanceof DeviceBlockEntity device) {
			if (player.isSecondaryUseActive()) {
				device.press(user);
			} else {
				device.use(user);
			}
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected boolean hasAnalogOutputSignal(BlockState state) {
		return true;
	}

	@Override
	protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos, Direction side) {
		return level.getBlockEntity(pos) instanceof DeviceBlockEntity device ? device.signal() : 0;
	}
}
