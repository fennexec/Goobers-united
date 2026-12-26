package dev.nextech.mod.api.machine;

import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.base.FilteringStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.base.SingleVariantStorage;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.function.Predicate;

/**
 * A tank inside a machine, made by {@link MachineKitBlockEntity#addTank}. Amounts are in droplets: 81 a millibucket,
 * 81,000 a bucket. The machine itself may put in and take out anything; pipes and buckets only what the tank is for.
 */
public final class MachineTank {
	/** Droplets in a millibucket. */
	public static final long MB = FluidConstants.BUCKET / 1000;

	/** What the world outside may do with a tank. */
	public enum Flow {
		/** Pipes and buckets fill it. */
		IN,
		/** Pipes and buckets empty it. */
		OUT,
		/** Both. */
		BOTH
	}

	private final String id;
	private final long capacity;
	private final Predicate<FluidVariant> fluids;
	private final MachineKitBlockEntity machine;
	private final Storage<FluidVariant> outside;
	private final SingleVariantStorage<FluidVariant> inside = new SingleVariantStorage<>() {
		@Override
		protected FluidVariant getBlankVariant() {
			return FluidVariant.blank();
		}

		@Override
		protected long getCapacity(FluidVariant variant) {
			return capacity;
		}

		@Override
		protected void onFinalCommit() {
			machine.setChanged();
		}
	};

	MachineTank(MachineKitBlockEntity machine, String id, long capacityMb, Predicate<FluidVariant> fluids, Flow flow) {
		this.machine = machine;
		this.id = id;
		this.capacity = capacityMb * MB;
		this.fluids = fluids;
		this.outside = new FilteringStorage<>(inside) {
			@Override
			protected boolean canInsert(FluidVariant fluid) {
				return flow != Flow.OUT && MachineTank.this.machine.finished() && accepts(fluid);
			}

			@Override
			protected boolean canExtract(FluidVariant fluid) {
				return flow != Flow.IN;
			}

			@Override
			public boolean supportsInsertion() {
				return flow != Flow.OUT;
			}

			@Override
			public boolean supportsExtraction() {
				return flow != Flow.IN;
			}
		};
	}

	/** @return its permanent name within the machine */
	public String id() {
		return id;
	}

	/** @return what is in it; blank if empty */
	public FluidVariant fluid() {
		return inside.variant;
	}

	/** @return how much, droplets */
	public long amount() {
		return inside.amount;
	}

	/** @return how much fits, droplets */
	public long capacity() {
		return capacity;
	}

	/** @return how full it is, 0 to 100 */
	public int percent() {
		return (int) (inside.amount * 100 / capacity);
	}

	/**
	 * Whether it is for a fluid.
	 *
	 * @param fluid the fluid
	 * @return whether pipes and buckets may put it in
	 */
	public boolean accepts(FluidVariant fluid) {
		return !fluid.isBlank() && fluids.test(fluid);
	}

	/**
	 * Takes fluid out, for the machine's work.
	 *
	 * @param droplets how much
	 * @return how much there was, at most that
	 */
	public long take(long droplets) {
		long taken = Math.clamp(droplets, 0, inside.amount);
		if (taken > 0) {
			inside.amount -= taken;
			if (inside.amount == 0) {
				inside.variant = FluidVariant.blank();
			}
			machine.setChanged();
		}
		return taken;
	}

	/**
	 * Puts in what the machine made.
	 *
	 * @param fluid    the fluid
	 * @param droplets how much
	 * @return how much went in: 0 if another fluid is in it
	 */
	public long add(FluidVariant fluid, long droplets) {
		if (fluid.isBlank() || droplets <= 0 || inside.amount > 0 && !inside.variant.equals(fluid)) {
			return 0;
		}
		long added = Math.min(droplets, capacity - inside.amount);
		if (added > 0) {
			inside.variant = fluid;
			inside.amount += added;
			machine.setChanged();
		}
		return added;
	}

	/** @return the tank as the machine itself sees it */
	Storage<FluidVariant> inside() {
		return inside;
	}

	/** @return the tank as pipes and buckets see it, for {@link MachineKitBlockEntity#fluids} */
	public Storage<FluidVariant> outside() {
		return outside;
	}

	void save(ValueOutput out) {
		if (inside.amount > 0) {
			out.store("fluid", FluidVariant.CODEC, inside.variant);
			out.putLong("amount", inside.amount);
		}
	}

	void load(ValueInput in) {
		inside.variant = in.read("fluid", FluidVariant.CODEC).orElse(FluidVariant.blank());
		inside.amount = inside.variant.isBlank() ? 0 : Math.clamp(in.getLongOr("amount", 0), 0, capacity);
		if (inside.amount == 0) {
			inside.variant = FluidVariant.blank();
		}
	}
}
