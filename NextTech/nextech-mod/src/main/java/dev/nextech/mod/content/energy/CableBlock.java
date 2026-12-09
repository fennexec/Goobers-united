package dev.nextech.mod.content.energy;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.function.Function;

/**
 * An energy cable of one {@link CableTier}. The six connection properties are <b>visual only</b>
 * (computed from neighbouring {@link EnergyBlock}s like a fence); grid connections are decided by
 * the energy world from active devices.
 */
public final class CableBlock extends EnergyDeviceBlock {
	/** Codec required by vanilla block serialization. */
	public static final MapCodec<CableBlock> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			CableTier.CODEC.fieldOf("tier").forGetter(CableBlock::tier),
			propertiesCodec()
	).apply(i, CableBlock::new));

	private static final Map<Direction, BooleanProperty> SIDES = PipeBlock.PROPERTY_BY_DIRECTION;
	private static final double CORE = 6.0;

	private final CableTier tier;
	private final Function<BlockState, VoxelShape> shapes;

	public CableBlock(CableTier tier, Properties properties) {
		super(properties);
		this.tier = tier;
		BlockState state = stateDefinition.any();
		for (BooleanProperty p : SIDES.values()) {
			state = state.setValue(p, false);
		}
		registerDefaultState(state);
		VoxelShape core = Block.cube(CORE);
		Map<Direction, VoxelShape> arms = Shapes.rotateAll(Block.boxZ(CORE, 0.0, 8.0));
		this.shapes = getShapeForEachState(s -> {
			VoxelShape shape = core;
			for (Map.Entry<Direction, BooleanProperty> e : SIDES.entrySet()) {
				if (s.getValue(e.getValue())) {
					shape = Shapes.or(shape, arms.get(e.getKey()));
				}
			}
			return shape;
		});
	}

	/**
	 * Returns this cable's tier.
	 *
	 * @return the tier
	 */
	public CableTier tier() {
		return tier;
	}

	@Override
	protected MapCodec<? extends CableBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(PipeBlock.NORTH, PipeBlock.EAST, PipeBlock.SOUTH, PipeBlock.WEST, PipeBlock.UP, PipeBlock.DOWN);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return shapes.apply(state);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState state = defaultBlockState();
		for (Direction d : Direction.values()) {
			state = state.setValue(SIDES.get(d), attaches(context.getLevel().getBlockState(context.getClickedPos().relative(d)), d));
		}
		return state;
	}

	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction direction,
									 BlockPos neighbourPos, BlockState neighbourState, RandomSource random) {
		return state.setValue(SIDES.get(direction), attaches(neighbourState, direction));
	}

	private static boolean attaches(BlockState neighbour, Direction towards) {
		return neighbour.getBlock() instanceof EnergyBlock block && block.connectsVisually(neighbour, towards.getOpposite());
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new CableBlockEntity(pos, state);
	}
}
