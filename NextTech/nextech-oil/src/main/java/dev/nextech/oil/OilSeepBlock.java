package dev.nextech.oil;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/** Oil that came to the surface: a sticky puddle. A bucket takes it, once; it is a sign of what is below. */
public final class OilSeepBlock extends Block implements BucketPickup {
	private static final MapCodec<OilSeepBlock> CODEC = simpleCodec(OilSeepBlock::new);
	private static final VoxelShape SHAPE = Block.column(16, 0, 14);
	private static final DustParticleOptions DROP = new DustParticleOptions(0x120D08, 1.1f);

	/**
	 * The block.
	 *
	 * @param properties its properties
	 */
	public OilSeepBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected MapCodec<OilSeepBlock> codec() {
		return CODEC;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
		if (random.nextInt(14) == 0 && level.getBlockState(pos.above()).isAir()) {
			double x = pos.getX() + 0.2 + 0.6 * random.nextDouble();
			double z = pos.getZ() + 0.2 + 0.6 * random.nextDouble();
			for (int i = 0; i < 4; i++) {
				level.addParticle(DROP, x, pos.getY() + 0.92, z, 0, 0.02, 0);
			}
			level.playLocalSound(x, pos.getY() + 0.9, z, SoundEvents.BUBBLE_POP, SoundSource.BLOCKS, 0.25f, 0.5f + 0.2f * random.nextFloat(), false);
		}
	}

	@Override
	public ItemStack pickupBlock(@Nullable LivingEntity entity, LevelAccessor level, BlockPos pos, BlockState state) {
		level.setBlock(pos, Blocks.DIRT.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_IMMEDIATE);
		return new ItemStack(NexTechOil.CRUDE_OIL.getBucket());
	}

	@Override
	public Optional<SoundEvent> getPickupSound() {
		return Optional.of(SoundEvents.BUCKET_FILL_LAVA);
	}
}
