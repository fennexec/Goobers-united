package dev.malady.hearth;

import com.mojang.serialization.MapCodec;
import net.fabricmc.fabric.api.blockview.v2.RenderDataBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/** A flue inside of a block over a fireplace, or over another chimney. */
public final class Chimney extends Masonry {
	private static final MapCodec<Chimney> CODEC = simpleCodec(Chimney::new);
	/** The uppermost one, with a rim. */
	public static final BooleanProperty TOP = BooleanProperty.create("top");
	public static final BooleanProperty SMOKING = BooleanProperty.create("smoking");
	private static final int HIGHEST = 128;

	Chimney(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(TOP, true).setValue(SMOKING, false));
	}

	public static final class Entity extends Masonry.Entity implements RenderDataBlockEntity {
		private long smokedAt;

		public Entity(BlockPos pos, BlockState state) {
			super(Hearths.CHIMNEY_ENTITY, pos, state);
		}

		@Override
		public Object getRenderData() {
			return material();
		}
	}

	/** The ends of all flues of a fireplace that lead outside: over it, and over the block behind it. */
	static List<BlockPos> outlets(Level level, BlockPos fireplace, Direction facing) {
		return Stream.of(fireplace.above(), fireplace.relative(facing.getOpposite())).map(start -> outlet(level, start)).filter(Objects::nonNull).toList();
	}

	/** @param start the lowest block of the flue */
	@Nullable
	private static BlockPos outlet(Level level, BlockPos start) {
		BlockPos.MutableBlockPos pos = start.mutable();
		int blocks = 0;
		while (blocks < HIGHEST && level.getBlockState(pos).is(Hearths.CHIMNEY)) {
			pos.move(Direction.UP);
			blocks++;
		}
		if (blocks == 0 || !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty() || !level.getFluidState(pos).isEmpty()) {
			return null;
		}
		boolean outside = !level.dimensionType().hasCeiling() ? pos.getY() >= level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ())
				: dev.malady.climate.Room.at(level, pos) == null;
		return outside ? pos.move(Direction.DOWN).immutable() : null;
	}

	/** Called as long as something burns below. */
	static void smoke(Level level, BlockPos top) {
		if (level.getBlockEntity(top) instanceof Entity chimney) {
			chimney.smokedAt = level.getGameTime();
			if (!chimney.getBlockState().getValue(SMOKING)) {
				level.setBlockAndUpdate(top, chimney.getBlockState().setValue(SMOKING, true));
			}
		}
	}

	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos other, BlockState there, RandomSource random) {
		return side == Direction.UP ? state.setValue(TOP, !there.is(this)) : state;
	}

	@Override
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		if (!state.getValue(SMOKING) || type != Hearths.CHIMNEY_ENTITY) {
			return null;
		}
		if (!level.isClientSide()) {
			return (ticked, pos, now, entity) -> {
				if (ticked.getGameTime() - ((Entity) (Object) entity).smokedAt > 50) {
					ticked.setBlockAndUpdate(pos, now.setValue(SMOKING, false));
				}
			};
		}
		return (ticked, pos, now, entity) -> {
			RandomSource random = ticked.random;
			if (random.nextFloat() < 0.3f) {
				ticked.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, pos.getX() + 0.35 + 0.3 * random.nextDouble(), pos.getY() + 0.95, pos.getZ() + 0.35 + 0.3 * random.nextDouble(),
						0, 0.05 + 0.03 * random.nextDouble(), 0);
			}
			if (random.nextInt(4) == 0) {
				ticked.addParticle(ParticleTypes.SMOKE, pos.getX() + 0.35 + 0.3 * random.nextDouble(), pos.getY() + 0.9, pos.getZ() + 0.35 + 0.3 * random.nextDouble(), 0, 0.04, 0);
			}
			if (random.nextInt(30) == 0) {
				Hearths.spark(ticked, pos.getX() + 0.4 + 0.2 * random.nextDouble(), pos.getY() + 0.9, pos.getZ() + 0.4 + 0.2 * random.nextDouble(), 1.6f);
			}
		};
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new Entity(pos, state);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(TOP, SMOKING);
	}

	@Override
	protected MapCodec<Chimney> codec() {
		return CODEC;
	}
}
