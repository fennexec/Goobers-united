package dev.nextech.oil;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.feature.DeviceFeatures;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachineSize;
import dev.nextech.mod.api.machine.MachineTank;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Locale;

/**
 * The pumpjack: lifts crude oil out of the field below its wellhead. How much is set by its motor, by how good the place is, and by what the
 * field still gives, which all pumpjacks on it share.
 */
public final class PumpjackBlockEntity extends MachineKitBlockEntity {
	/** Its tank, millibuckets. */
	public static final int TANK_MB = 16_000;
	/** The block with the wellhead: the oil comes up here, and pipes take it at its free sides. */
	public static final BlockPos WELL = new BlockPos(4, 0, 0);
	private static final List<Direction> OUTLETS = List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH);
	private static final long PUSH = 100 * MachineTank.MB;

	private final MachineTank oil = addTank("oil", TANK_MB, f -> f.isOf(NexTechOil.CRUDE_OIL), MachineTank.Flow.OUT);
	private OilFields fields;
	/** What the field below gives; {@code null} if there is none. */
	private OilUse use;
	private double richness;
	/** Droplets lifted in this tick, and in the last whole one. */
	private long lifting;
	private long lifted;

	/**
	 * Made by its block.
	 *
	 * @param pos   where
	 * @param state its state
	 */
	public PumpjackBlockEntity(BlockPos pos, BlockState state) {
		super(pos, state);
	}

	/** Looks once what is below: fields never move. */
	private boolean onField() {
		if (fields == null && level instanceof ServerLevel server) {
			fields = OilFields.of(server);
			BlockPos well = MachineSize.place(worldPosition, facing(), WELL);
			fields.at(well).ifPresent(field -> {
				use = fields.use(field);
				richness = field.richness(well.getX(), well.getZ());
			});
		}
		return use != null;
	}

	@Override
	protected long maxInput() {
		return weakest("power");
	}

	@Override
	protected long input() {
		return onField() && oil.amount() < oil.capacity() ? maxInput() : 0;
	}

	@Override
	protected void powered(long fe) {
		if (level == null || !onField() || maxInput() <= 0) {
			return;
		}
		long can = Math.round(weakest("crude_oil") * MachineTank.MB * richness * fe / maxInput());
		long got = use.take(level.getGameTime(), Math.min(can, oil.capacity() - oil.amount()));
		if (got > 0) {
			oil.add(FluidVariant.of(NexTechOil.CRUDE_OIL), got);
			fields.setDirty();
			lifting += got;
		}
	}

	@Override
	protected void work() {
		lifted = lifting;
		lifting = 0;
		for (Direction side : OUTLETS) {
			push(oil, WELL, side, PUSH);
		}
	}

	@Override
	protected String activity() {
		if (!onField()) {
			return "No oil below it";
		}
		if (energy() == 0) {
			return oil.amount() >= oil.capacity() ? "Its tank is full" : "No power";
		}
		return String.format(Locale.ROOT, "%.1f mB/t, field %d%%", (double) lifted / MachineTank.MB, strength());
	}

	/** @return how strong the field still is, percent */
	private int strength() {
		return onField() ? (int) Math.ceil(100 * use.field().left(use.taken())) : 0;
	}

	@Override
	protected void buildCapabilities(CapabilityContainer.Builder builder) {
		super.buildCapabilities(builder);
		builder.add(NexTechCapabilities.FEATURES, new DeviceFeatures() {
			@Override
			public int level(String feature) {
				return feature.equals("tank") ? oil.percent() : strength();
			}

			@Override
			public String state(String feature) {
				return running() ? "pumping" : "stopped";
			}
		});
	}
}
