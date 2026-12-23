package dev.nextech.mod.content.energy;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * Battery block. Its whole block state is a display mirror (docs/BATTERY_BANKS.md §9), written by the
 * SYNC phase and never read back: {@link #CHARGE} is this cell's part of the gauge that spans the whole
 * height of its bank (the energy stands level across the bank, like a liquid in a tank),
 * the six {@link #JOINED} flags say which faces touch a cell of the same bank, and {@link #FAULT} marks
 * a cell of a group over the limit. Saved states without the flags load with all faces open.
 */
public final class BatteryBlock extends EnergyDeviceBlock {
	/** Codec required by vanilla block serialization. */
	public static final MapCodec<BatteryBlock> CODEC = simpleCodec(BatteryBlock::new);
	/** Gauge steps per cell. */
	public static final int STEPS = 8;
	/** How far this cell's part of the gauge is filled, 0 to {@link #STEPS}. Display only; the charge itself is never stored here. */
	public static final IntegerProperty CHARGE = IntegerProperty.create("charge", 0, STEPS);
	/** Per direction ({@code down} … {@code east}): this face is joined to a member of the same bank. */
	public static final Map<Direction, BooleanProperty> JOINED = PipeBlock.PROPERTY_BY_DIRECTION;
	/** In a group of more than 64 loaded cells: every cell works separately (red light). */
	public static final BooleanProperty FAULT = BooleanProperty.create("fault");

	public BatteryBlock(Properties properties) {
		super(properties);
		registerDefaultState(display(stateDefinition.any(), 0, 0, false));
	}

	/**
	 * The state that shows the given values.
	 *
	 * @param state  a battery state
	 * @param charge the cell's part of the gauge, 0 to {@link #STEPS}
	 * @param joined joined faces, one bit per {@link Direction} ordinal
	 * @param fault  whether the fault light is on
	 * @return the state ({@code state} itself if nothing differs)
	 */
	static BlockState display(BlockState state, int charge, int joined, boolean fault) {
		BlockState out = state.setValue(CHARGE, charge).setValue(FAULT, fault);
		for (Direction d : Direction.values()) {
			out = out.setValue(JOINED.get(d), (joined & 1 << d.ordinal()) != 0);
		}
		return out;
	}

	/**
	 * A cell's part of its bank's gauge. The gauge has {@link #STEPS} steps per layer of cells; the first and
	 * the last lie behind the casing's frame, so any charge shows and only a full bank looks full.
	 *
	 * @param stored   FE in the bank (or the single cell)
	 * @param capacity its capacity
	 * @param row      the cell's layer in the bank, 0 at the bottom
	 * @param height   the bank's layers, 1 for a single cell
	 * @return 0 to {@link #STEPS}
	 */
	public static int level(long stored, long capacity, int row, int height) {
		int steps = STEPS * height;
		long filled = stored <= 0 || capacity <= 0 ? 0 : stored >= capacity ? steps : Math.clamp(1 + stored * (steps - 2) / capacity, 2, steps - 2);
		return Math.clamp(filled - (long) STEPS * row, 0, STEPS);
	}

	/**
	 * Sneak-use with an empty hand: the next mode (normal, charge only, discharge only, off), like
	 * flicking a power switch; a plain use inspects it.
	 */
	@Override
	protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, net.minecraft.world.level.Level level, BlockPos pos,
			net.minecraft.world.entity.player.Player player, net.minecraft.world.phys.BlockHitResult hit) {
		if (!player.isShiftKeyDown()) {
			return super.useWithoutItem(state, level, pos, player, hit);
		}
		if (level.isClientSide()) {
			return net.minecraft.world.InteractionResult.SUCCESS;
		}
		if (level.getBlockEntity(pos) instanceof BatteryBlockEntity battery) {
			dev.nextech.core.energy.StorageMode next = switch (battery.mode()) {
				case BOTH -> dev.nextech.core.energy.StorageMode.INPUT_ONLY;
				case INPUT_ONLY -> dev.nextech.core.energy.StorageMode.OUTPUT_ONLY;
				case OUTPUT_ONLY -> dev.nextech.core.energy.StorageMode.DISABLED;
				case DISABLED -> dev.nextech.core.energy.StorageMode.BOTH;
			};
			if (battery.setMode(next)) {
				level.playSound(null, pos, net.minecraft.sounds.SoundEvents.LEVER_CLICK, net.minecraft.sounds.SoundSource.BLOCKS, 0.3f, 0.7f);
				player.displayClientMessage(net.minecraft.network.chat.Component.literal("Battery: " + BatteryBlockEntity.label(next)), true);
			}
		}
		return net.minecraft.world.InteractionResult.SUCCESS_SERVER;
	}

	/**
	 * Refuses a real player's placement that would make a battery bank of more than 64 known loaded
	 * cells, or extend an OVERSIZED group (docs/BATTERY_BANKS.md §5.3). Server side only: the client
	 * has no group index, so after a refusal the server resends the player's inventory to correct the
	 * client's prediction. Non-player placements are not checked (§5.4).
	 */
	@Override
	public @Nullable BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
		BlockState state = super.getStateForPlacement(context);
		if (state == null || !(context.getLevel() instanceof net.minecraft.server.level.ServerLevel level)
				|| !(context.getPlayer() instanceof net.minecraft.server.level.ServerPlayer player)
				|| player instanceof net.fabricmc.fabric.api.entity.FakePlayer) {
			return state;
		}
		boolean refused = dev.nextech.mod.NexTechRuntime.energy()
				.map(w -> w.bankLimitReached(level, context.getClickedPos(), player.getUUID())).orElse(false);
		if (refused) {
			player.displayClientMessage(net.minecraft.network.chat.Component.literal("This battery bank is at its limit (64 cells)"), true);
			player.containerMenu.sendAllDataToRemote(); // the client predicted the placement
			return null;
		}
		return state;
	}

	/** A comparator reads its bank's charge (a single cell's own): 0 empty, 15 full ({@link EnergyDeviceBlock#comparatorSignal}). */
	@Override
	protected boolean hasAnalogOutputSignal(BlockState state) {
		return true;
	}

	@Override
	protected int getAnalogOutputSignal(BlockState state, net.minecraft.world.level.Level level, BlockPos pos, net.minecraft.core.Direction direction) {
		return level.getBlockEntity(pos) instanceof BatteryBlockEntity battery ? battery.signal() : 0;
	}

	@Override
	public void setPlacedBy(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos, BlockState state,
							@org.jetbrains.annotations.Nullable net.minecraft.world.entity.LivingEntity placer, net.minecraft.world.item.ItemStack stack) {
		super.setPlacedBy(level, pos, state, placer, stack);
		if (!level.isClientSide() && level.getBlockEntity(pos) instanceof BatteryBlockEntity battery) {
			battery.prepareClaimPlacement(stack.get(EnergyContent.BATTERY_CLAIM), placer == null ? null : placer.getUUID());
		}
	}

	@Override
	protected MapCodec<? extends BatteryBlock> codec() {
		return CODEC;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(CHARGE, FAULT);
		JOINED.values().forEach(builder::add);
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new BatteryBlockEntity(pos, state);
	}
}
