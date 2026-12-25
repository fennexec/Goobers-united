package dev.nextech.mod.content.fluid;

import com.mojang.serialization.MapCodec;
import dev.nextech.mod.content.machine.MachineBlock;
import dev.nextech.mod.content.machine.MachineBlockEntity;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorageUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** Melter, mixer and bottler: a use opens their screen, a use with a bucket fills or empties their tanks. */
public final class FluidMachineBlock extends MachineBlock {
	/** Which of the three. */
	public enum Kind {
		/** An item becomes a fluid. */
		MELTER(64),
		/** Two fluids become one. */
		MIXER(64),
		/** A fluid, with an item or without, becomes an item. */
		BOTTLER(32);

		private final long rate;

		Kind(long rate) {
			this.rate = rate;
		}

		/** @return the most it takes, FE/t */
		public long rate() {
			return rate;
		}

		/** @return its recipes */
		public RecipeType<FluidRecipe> recipes() {
			return switch (this) {
				case MELTER -> FluidContent.MELTING;
				case MIXER -> FluidContent.MIXING;
				case BOTTLER -> FluidContent.BOTTLING;
			};
		}

		FluidRecipe.Serializer serializer() {
			return switch (this) {
				case MELTER -> FluidContent.MELTING_SERIALIZER;
				case MIXER -> FluidContent.MIXING_SERIALIZER;
				case BOTTLER -> FluidContent.BOTTLING_SERIALIZER;
			};
		}
	}

	private final Kind kind;
	private final MapCodec<FluidMachineBlock> codec;

	public FluidMachineBlock(Kind kind, Properties properties) {
		super(properties);
		this.kind = kind;
		this.codec = simpleCodec(p -> new FluidMachineBlock(kind, p));
	}

	/** @return which of the three it is */
	public Kind kind() {
		return kind;
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return codec;
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new FluidMachineBlockEntity(pos, state);
	}

	@Override
	protected void open(Player player, MachineBlockEntity machine) {
		if (machine instanceof FluidMachineBlockEntity m) {
			player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new FluidMachineMenu(kind, id, inventory, m), getName()));
		}
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
		if (ContainerItemContext.withConstant(stack).find(FluidStorage.ITEM) == null) {
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}
		if (!level.isClientSide() && level.getBlockEntity(pos) instanceof FluidMachineBlockEntity machine
				&& !FluidStorageUtil.interactWithFluidStorage(machine.everything(), player, hand)) {
			return InteractionResult.TRY_WITH_EMPTY_HAND; // nothing to pour or fill: open the screen
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
		if (state.getValue(ACTIVE) && random.nextInt(8) == 0) {
			level.playLocalSound(pos, kind == Kind.BOTTLER ? SoundEvents.BOTTLE_FILL : SoundEvents.LAVA_POP, SoundSource.BLOCKS, 0.2f, 0.8f, false);
		}
	}
}
