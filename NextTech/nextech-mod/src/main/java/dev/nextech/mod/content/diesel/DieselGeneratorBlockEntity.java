package dev.nextech.mod.content.diesel;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.feature.DeviceFeatures;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachineTank;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.Locale;

/**
 * The diesel generator: burns as much diesel as the grid takes energy, and idles for free. The weaker of engine and
 * electrical generator sets its output.
 */
public final class DieselGeneratorBlockEntity extends MachineKitBlockEntity {
	/** Energy of a millibucket of diesel, FE. */
	public static final long FE_PER_MB = 1000;
	/** Its tank, millibuckets. */
	public static final int TANK_MB = 8000;

	private final MachineTank fuel = addTank("fuel", TANK_MB, f -> f.getFluid().defaultFluidState().is(DieselContent.FUEL), MachineTank.Flow.IN);
	/** Energy of diesel already taken from the tank, FE: less than a droplet's worth is never lost. */
	private long burning;
	private boolean ran;

	public DieselGeneratorBlockEntity(BlockPos pos, BlockState state) {
		super(pos, state);
	}

	@Override
	protected long maxOutput() {
		return weakest("output");
	}

	/** @return energy left in tank and engine, FE */
	private long left() {
		return burning + fuel.amount() * FE_PER_MB / MachineTank.MB;
	}

	@Override
	protected long output() {
		return Math.min(maxOutput(), left());
	}

	@Override
	protected void delivered(long fe) {
		burning -= fe;
		if (burning < 0) {
			burning = Math.max(0, burning + fuel.take(Math.ceilDiv(-burning * MachineTank.MB, FE_PER_MB)) * FE_PER_MB / MachineTank.MB);
			setChanged();
		}
	}

	@Override
	protected int speed() {
		return left() <= 0 ? 0 : (int) (40 + 60 * energy() / Math.max(1, maxOutput()));
	}

	@Override
	protected void work() {
		boolean runs = left() > 0;
		if (runs && !ran && level != null) {
			level.playSound(null, worldPosition, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.6f, 0.5f);
		}
		ran = runs;
	}

	@Override
	protected String activity() {
		return left() <= 0 ? "No diesel" : energy() == 0 ? "Idling: nobody needs power" : String.format(Locale.ROOT, "Running, %,d FE/t", energy());
	}

	@Override
	protected void buildCapabilities(CapabilityContainer.Builder builder) {
		super.buildCapabilities(builder);
		builder.add(NexTechCapabilities.FEATURES, new DeviceFeatures() {
			@Override
			public int level(String feature) {
				return fuel.percent();
			}

			@Override
			public String state(String feature) {
				return running() ? "running" : "stopped";
			}
		});
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putLong("burning", burning);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		burning = Math.max(0, input.getLongOr("burning", 0));
	}
}
