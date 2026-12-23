package dev.nextech.mod.content.machine;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Electric furnace and crusher: a use opens their screen ({@link ProcessorMenu}). */
public final class ProcessorBlock extends MachineBlock {
	/** Which of the two. */
	public enum Kind {
		/** Electric furnace. */
		FURNACE,
		/** Crusher. */
		CRUSHER
	}

	private final Kind kind;

	public ProcessorBlock(Kind kind, Properties properties) {
		super(properties);
		this.kind = kind;
	}

	/** @return which of the two it is */
	public Kind kind() {
		return kind;
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return kind == Kind.FURNACE ? MachineContent.FURNACE_CODEC : MachineContent.CRUSHER_CODEC;
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return kind == Kind.FURNACE ? new ElectricFurnaceBlockEntity(pos, state) : new CrusherBlockEntity(pos, state);
	}

	@Override
	protected void open(Player player, MachineBlockEntity machine) {
		if (machine instanceof ProcessorBlockEntity processor) {
			player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new ProcessorMenu(kind, id, inventory, processor), getName()));
		}
	}

	@Override
	public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
		if (!state.getValue(ACTIVE)) {
			return;
		}
		if (kind == Kind.FURNACE) {
			if (random.nextInt(8) == 0) {
				level.playLocalSound(pos, SoundEvents.FURNACE_FIRE_CRACKLE, SoundSource.BLOCKS, 0.25f, 1.6f, false);
			}
			if (random.nextInt(3) == 0) {
				level.addParticle(ParticleTypes.SMOKE, pos.getX() + 0.3 + random.nextDouble() * 0.4, pos.getY() + 1.02, pos.getZ() + 0.3 + random.nextDouble() * 0.4, 0, 0.01, 0);
			}
			return;
		}
		if (random.nextInt(4) == 0) {
			level.playLocalSound(pos, SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS, 0.12f, 0.5f + random.nextFloat() * 0.15f, false);
		}
		Direction front = state.getValue(FACING);
		level.addParticle(ParticleTypes.WHITE_ASH, pos.getX() + 0.5 + front.getStepX() * 0.55 + (random.nextDouble() - 0.5) * 0.5, pos.getY() + 0.45,
				pos.getZ() + 0.5 + front.getStepZ() * 0.55 + (random.nextDouble() - 0.5) * 0.5, 0, 0, 0);
	}
}
