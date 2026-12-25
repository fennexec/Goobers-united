package dev.nextech.mod.content.fluid;

import com.mojang.serialization.MapCodec;
import dev.nextech.mod.content.machine.MachineBlock;
import dev.nextech.mod.content.machine.MachineBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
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
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** A pump: takes fluid in below and pushes it out at all other sides. Smaller than a block, with a neck to each side that leads on. */
public final class PumpBlock extends MachineBlock {
	/** Whether a neck reaches to a side; there is none below, where the intake is. */
	public static final Map<Direction, BooleanProperty> NECKS = Map.copyOf(net.minecraft.world.level.block.PipeBlock.PROPERTY_BY_DIRECTION.entrySet().stream()
			.filter(e -> e.getKey() != Direction.DOWN).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
	private static final VoxelShape BODY = Shapes.or(Block.box(3, 0, 3, 13, 2, 13), Block.box(4, 2, 4, 12, 13, 12));
	private static final Map<Direction, VoxelShape> NECK = Map.of(Direction.UP, Block.box(5, 13, 5, 11, 16, 11), Direction.NORTH, Block.box(5, 5, 0, 11, 11, 4),
			Direction.SOUTH, Block.box(5, 5, 12, 11, 11, 16), Direction.WEST, Block.box(0, 5, 5, 4, 11, 11), Direction.EAST, Block.box(12, 5, 5, 16, 11, 11));
	private static final MapCodec<PumpBlock> CODEC = simpleCodec(PumpBlock::new);

	private final Function<BlockState, VoxelShape> shapes;

	@SuppressWarnings("this-escape") // vanilla's default-state pattern
	public PumpBlock(Properties properties) {
		super(properties);
		BlockState state = defaultBlockState();
		for (BooleanProperty neck : NECKS.values()) {
			state = state.setValue(neck, false);
		}
		registerDefaultState(state);
		VoxelShape[] all = new VoxelShape[1 << 6];
		shapes = getShapeForEachState(s -> {
			int which = 0;
			VoxelShape shape = BODY;
			for (Map.Entry<Direction, BooleanProperty> neck : NECKS.entrySet()) {
				if (s.getValue(neck.getValue())) {
					which |= 1 << neck.getKey().ordinal();
					shape = Shapes.or(shape, NECK.get(neck.getKey()));
				}
			}
			all[which] = all[which] == null ? shape : all[which];
			return all[which];
		});
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		NECKS.values().forEach(builder::add);
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new PumpBlockEntity(pos, state);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return shapes.apply(state);
	}

	/** With something in hand it is used as on any block, so that pipes and blocks go beside it without sneaking. */
	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		return stack.isEmpty() ? InteractionResult.TRY_WITH_EMPTY_HAND : InteractionResult.PASS;
	}

	@Override
	protected void open(Player player, MachineBlockEntity machine) {
		player.displayClientMessage(Component.literal(machine.status()), true);
	}

	@Override
	public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
		if (state.getValue(ACTIVE) && random.nextInt(6) == 0) {
			level.playLocalSound(pos, SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.BLOCKS, 0.15f, 0.7f, false);
		}
	}
}
