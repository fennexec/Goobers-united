package dev.nextech.mod.content.energy;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import org.jetbrains.annotations.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

import java.util.Locale;

/**
 * Generator block. {@link #ACTIVE} mirrors whether the grid took energy from it last tick. Use it
 * with a furnace fuel to put one in (sneak: as many as fit); otherwise its screen opens ({@link GeneratorMenu}).
 * {@link #FUEL} is the gauge on its front. Two side by side become a twin generator and two by two a quad
 * generator ({@link GeneratorPart}, {@link GeneratorGroup}).
 */
public final class GeneratorBlock extends EnergyDeviceBlock {
	/** Codec required by vanilla block serialization. */
	public static final MapCodec<GeneratorBlock> CODEC = simpleCodec(GeneratorBlock::new);
	/** Client-visible mirror: energy was taken last tick. */
	public static final BooleanProperty ACTIVE = BooleanProperty.create("active");
	/** Where its front faces (towards the player who placed it). */
	public static final net.minecraft.world.level.block.state.properties.EnumProperty<net.minecraft.core.Direction> FACING =
			net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
	/** Client-visible mirror: lit segments of the fuel gauge; 0 only when empty. */
	public static final net.minecraft.world.level.block.state.properties.IntegerProperty FUEL =
			net.minecraft.world.level.block.state.properties.IntegerProperty.create("fuel", 0, 4);
	/** Whether its redstone input was on at the last check. */
	public static final BooleanProperty POWERED = net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED;

	/**
	 * A change of the redstone input: remembered; unless redstone is ignored ({@link RedstoneControl},
	 * the default), it enables or disables the generator (stored at once, like the Device Manager's
	 * switch). Only a change acts, so the last change, by hand, app, automation or redstone, wins.
	 */
	private static void follow(BlockState state, Level level, BlockPos pos) {
		if (!(state.getBlock() instanceof GeneratorBlock)) {
			return;
		}
		boolean powered = level.hasNeighborSignal(pos);
		if (powered == state.getValue(POWERED)) {
			return;
		}
		GeneratorBlockEntity generator = level.getBlockEntity(pos) instanceof GeneratorBlockEntity g ? g : null;
		boolean before = generator != null && generator.powered();
		level.setBlock(pos, state.setValue(POWERED, powered), Block.UPDATE_CLIENTS);
		RedstoneControl mode = state.getValue(RedstoneControl.PROPERTY);
		// a bigger generator is powered while any of its blocks is: only a change of that acts
		if (mode != RedstoneControl.IGNORE && generator != null && generator.powered() != before) {
			generator.setEnabled(mode.wants(generator.powered()));
		}
	}

	/**
	 * Sets how it follows redstone; the current input applies at once.
	 *
	 * @param level the level (server)
	 * @param pos   the generator
	 * @param mode  the mode
	 * @return whether it changed
	 */
	public static boolean setRedstone(Level level, BlockPos pos, RedstoneControl mode) {
		BlockState state = level.getBlockState(pos);
		if (!(state.getBlock() instanceof GeneratorBlock) || state.getValue(RedstoneControl.PROPERTY) == mode) {
			return false;
		}
		GeneratorBlockEntity generator = level.getBlockEntity(pos) instanceof GeneratorBlockEntity g ? g : null;
		java.util.List<BlockPos> cells = generator == null || generator.group() == null ? java.util.List.of(pos)
				: generator.group().cells().stream().map(BlockEntity::getBlockPos).toList();
		for (BlockPos cell : cells) {
			BlockState there = level.getBlockState(cell);
			if (there.getBlock() instanceof GeneratorBlock) {
				level.setBlock(cell, there.setValue(RedstoneControl.PROPERTY, mode).setValue(POWERED, level.hasNeighborSignal(cell)), Block.UPDATE_ALL);
			}
		}
		if (mode != RedstoneControl.IGNORE && generator != null) {
			generator.setEnabled(mode.wants(generator.powered()));
		}
		return true;
	}

	/** Sneak-use with an empty hand: how it follows redstone; a plain use opens its screen. */
	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (!player.isShiftKeyDown()) {
			if (level.isClientSide()) {
				return InteractionResult.SUCCESS;
			}
			if (level.getBlockEntity(pos) instanceof GeneratorBlockEntity generator) {
				player.openMenu(new net.minecraft.world.SimpleMenuProvider((id, inventory, p) -> new GeneratorMenu(id, inventory, generator),
						Component.literal(GeneratorBlockEntity.name(generator.size()))));
			}
			return InteractionResult.SUCCESS_SERVER;
		}
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		RedstoneControl next = state.getValue(RedstoneControl.PROPERTY).next();
		setRedstone(level, pos, next);
		level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3f, 0.7f);
		player.displayClientMessage(Component.literal("Generator: redstone " + next.label()), true);
		return InteractionResult.SUCCESS_SERVER;
	}

	/** Called when a neighbour changes: follows a change of the redstone input. */
	@Override
	protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, @Nullable net.minecraft.world.level.redstone.Orientation orientation,
			boolean movedByPiston) {
		if (!level.isClientSide()) {
			follow(state, level, pos);
		}
	}

	/** Placed (by hand, command or structure): checks its input next tick, when it may change its state. */
	@Override
	protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean movedByPiston) {
		super.onPlace(state, level, pos, old, movedByPiston);
		if (!level.isClientSide() && !old.is(this)) {
			level.scheduleTick(pos, this, 1);
		}
	}

	@Override
	protected void tick(BlockState state, net.minecraft.server.level.ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource random) {
		follow(state, level, pos);
	}


	public GeneratorBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(FACING, net.minecraft.core.Direction.NORTH).setValue(FUEL, 0).setValue(ACTIVE, false).setValue(GeneratorPart.PROPERTY, GeneratorPart.SINGLE).setValue(POWERED, false).setValue(RedstoneControl.PROPERTY, RedstoneControl.IGNORE));
	}

	@Override
	protected MapCodec<? extends GeneratorBlock> codec() {
		return CODEC;
	}

	/** A comparator reads its fuel: 0 empty, 15 full ({@link EnergyDeviceBlock#comparatorSignal}). */
	@Override
	protected boolean hasAnalogOutputSignal(BlockState state) {
		return true;
	}

	@Override
	protected int getAnalogOutputSignal(BlockState state, net.minecraft.world.level.Level level, BlockPos pos, net.minecraft.core.Direction direction) {
		return level.getBlockEntity(pos) instanceof GeneratorBlockEntity generator ? generator.signal() : 0;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, FUEL, ACTIVE, GeneratorPart.PROPERTY, POWERED, RedstoneControl.PROPERTY);
	}

	/**
	 * Faces the player, unless it is put against the side, top or bottom of another generator: then it faces
	 * the way that one does, so the two can become one ({@link GeneratorPart}).
	 */
	@Override
	public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
		net.minecraft.core.Direction clicked = context.getClickedFace();
		BlockState against = context.getLevel().getBlockState(context.getClickedPos().relative(clicked.getOpposite()));
		if (!context.replacingClickedOnBlock() && against.getBlock() instanceof GeneratorBlock && against.getValue(FACING).getAxis() != clicked.getAxis()) {
			return defaultBlockState().setValue(FACING, against.getValue(FACING));
		}
		return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
	}

	@Override
	protected BlockState rotate(BlockState state, net.minecraft.world.level.block.Rotation rotation) {
		return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
	}

	@Override
	protected BlockState mirror(BlockState state, net.minecraft.world.level.block.Mirror mirror) {
		return state.rotate(mirror.getRotation(state.getValue(FACING)));
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand,
			BlockHitResult hit) {
		if (!level.fuelValues().isFuel(stack) || !(level.getBlockEntity(pos) instanceof GeneratorBlockEntity generator)) {
			return super.useItemOn(stack, state, level, pos, player, hand, hit);
		}
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		int fit = Math.min(generator.room(stack), player.isShiftKeyDown() ? stack.getCount() : 1);
		if (fit <= 0) {
			player.displayClientMessage(Component.literal(generator.ready() ? "The generator is full: " + describe(generator)
					: "The generator is starting; try again").withStyle(ChatFormatting.YELLOW), true);
			return InteractionResult.SUCCESS_SERVER;
		}
		long added = generator.addFuel(fit * generator.fuelValue(stack));
		ItemStack remainder = stack.getItem().getCraftingRemainder();
		if (!player.hasInfiniteMaterials()) {
			stack.shrink(fit);
			if (!remainder.isEmpty()) {
				ItemStack back = remainder.copyWithCount(fit);
				if (stack.isEmpty()) {
					player.setItemInHand(hand, back);
				} else if (!player.getInventory().add(back)) {
					player.drop(back, false);
				}
			}
		}
		level.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.4f, 1.2f);
		if (player instanceof ServerPlayer serverPlayer) {
			serverPlayer.displayClientMessage(Component.literal("+" + String.format(Locale.ROOT, "%,d", added) + " FE of fuel: "
					+ describe(generator)).withStyle(ChatFormatting.GOLD), true);
		}
		return InteractionResult.SUCCESS_SERVER;
	}

	/**
	 * A short fuel summary.
	 *
	 * @param generator the generator
	 * @return for example "fuel 128,000 FE (50 s at full output)"
	 */
	public static String describe(GeneratorBlockEntity generator) {
		if (!generator.isEnabled()) {
			return String.format(Locale.ROOT, "DISABLED, fuel %,d FE kept", generator.fuel());
		}
		if (generator.waiting()) {
			return "part of a bigger generator that is not loaded completely";
		}
		long seconds = generator.fuel() / generator.maxOutput() / 20;
		String time = seconds >= 120 ? seconds / 60 + " min" : seconds + " s";
		return String.format(Locale.ROOT, "fuel %,d FE (%s at full output)%s", generator.fuel(), time, generator.started() ? "" : ", start it on its screen");
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new GeneratorBlockEntity(pos, state);
	}
}
