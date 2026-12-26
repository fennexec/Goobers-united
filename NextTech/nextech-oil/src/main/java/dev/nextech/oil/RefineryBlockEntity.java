package dev.nextech.oil;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.feature.DeviceFeatures;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachineTank;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * The refinery: parts crude oil into diesel, petrol and bitumen, each with a connection of its own. Petrol and bitumen that find no room are
 * burnt in its flare, so that only a full diesel tank stops it.
 */
public final class RefineryBlockEntity extends MachineKitBlockEntity {
	/** The least it works on, droplets: it can be shared out without a rest. */
	static final int PORTION = 10;
	/** Of each portion: diesel, petrol, and the rest is bitumen. */
	static final int DIESEL = 5;
	static final int PETROL = 3;

	/** Where a product comes out. */
	private record Outlet(MachineTank tank, BlockPos cell, Direction side) {
	}

	private static final long PUSH = 200 * MachineTank.MB;

	private final MachineTank crude = addTank("crude_oil", 16_000, f -> f.isOf(NexTechOil.CRUDE_OIL), MachineTank.Flow.IN);
	private final MachineTank diesel = addTank("diesel", 16_000, f -> f.isOf(NexTechOil.diesel()), MachineTank.Flow.OUT);
	private final MachineTank petrol = addTank("petrol", 8_000, f -> f.isOf(NexTechOil.PETROL), MachineTank.Flow.OUT);
	private final MachineTank bitumen = addTank("bitumen", 8_000, f -> f.isOf(NexTechOil.BITUMEN), MachineTank.Flow.OUT);
	/** No two are side by side: the pipes on them would join. */
	private final List<Outlet> outlets = List.of(new Outlet(diesel, new BlockPos(1, 0, 1), Direction.SOUTH), new Outlet(petrol, new BlockPos(3, 0, 1), Direction.SOUTH),
			new Outlet(bitumen, new BlockPos(0, 0, 1), Direction.WEST));
	/** Droplets of crude oil used, and burnt in the flare, in this tick and in the last whole one. */
	private long refining;
	private long refined;
	private long flaring;
	private long flared;

	/**
	 * Made by its block.
	 *
	 * @param pos   where
	 * @param state its state
	 */
	public RefineryBlockEntity(BlockPos pos, BlockState state) {
		super(pos, state);
	}

	/** @return the most crude oil it can use in a tick, droplets */
	private long most() {
		return weakest("crude_oil") * MachineTank.MB;
	}

	/** @return how much crude oil it can use now, droplets: what is there and what there is room for */
	private long ready() {
		long room = (diesel.capacity() - diesel.amount()) / DIESEL * PORTION;
		return Math.min(most(), Math.min(crude.amount(), room)) / PORTION * PORTION;
	}

	@Override
	protected long maxInput() {
		return weakest("power");
	}

	/** With little oil it takes little power. */
	@Override
	protected long input() {
		return most() <= 0 ? 0 : Math.ceilDiv(maxInput() * ready(), most());
	}

	@Override
	protected void powered(long fe) {
		if (maxInput() <= 0) {
			return;
		}
		long portions = Math.min(ready(), most() * fe / maxInput()) / PORTION;
		if (portions <= 0) {
			return;
		}
		crude.take(portions * PORTION);
		diesel.add(FluidVariant.of(NexTechOil.diesel()), portions * DIESEL);
		long gas = portions * PETROL;
		long tar = portions * (PORTION - DIESEL - PETROL);
		flaring += gas - petrol.add(FluidVariant.of(NexTechOil.PETROL), gas);
		flaring += tar - bitumen.add(FluidVariant.of(NexTechOil.BITUMEN), tar);
		refining += portions * PORTION;
	}

	@Override
	protected void work() {
		refined = refining;
		refining = 0;
		flared = flaring;
		flaring = 0;
		for (Outlet out : outlets) {
			push(out.tank, out.cell, out.side, PUSH);
		}
	}

	/** At a product's block pumps find that product, everywhere else crude oil goes in. Buckets reach everything. */
	@Override
	protected @Nullable Storage<FluidVariant> fluids(BlockPos cell, @Nullable Direction side) {
		if (side == null) {
			return super.fluids(cell, null);
		}
		return outlets.stream().filter(o -> o.cell.equals(cell)).findFirst().map(Outlet::tank).orElse(crude).outside();
	}

	@Override
	protected String activity() {
		if (refined == 0) {
			return diesel.capacity() - diesel.amount() < DIESEL ? "Diesel tank is full" : crude.amount() < PORTION ? "No crude oil" : "No power";
		}
		return String.format(Locale.ROOT, "%.1f mB/t%s", (double) refined / MachineTank.MB, flared > 0 ? ", flaring" : "");
	}

	@Override
	protected void buildCapabilities(CapabilityContainer.Builder builder) {
		super.buildCapabilities(builder);
		builder.add(NexTechCapabilities.FEATURES, new DeviceFeatures() {
			@Override
			public int level(String feature) {
				return tanks().stream().filter(t -> t.id().equals(feature)).findFirst().map(MachineTank::percent).orElse(0);
			}

			@Override
			public String state(String feature) {
				return refined == 0 ? "stopped" : flared > 0 ? "flaring" : "refining";
			}
		});
	}
}
