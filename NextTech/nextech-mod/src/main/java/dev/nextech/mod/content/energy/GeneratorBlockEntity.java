package dev.nextech.mod.content.energy;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.energy.EnergyProducer;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.energy.EnergyMirrorHost;
import dev.nextech.mod.energy.EnergyWorld;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.base.InsertionOnlyStorage;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.fabricmc.fabric.api.transfer.v1.transaction.base.SnapshotParticipant;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Optional;

/**
 * Host of the generator: burns vanilla furnace fuel into up to {@link #OUTPUT} FE/t.
 *
 * <p>Fuel is kept as energy: an item adds its furnace burn time × {@link #FE_PER_BURN_TICK} FE
 * (coal: 1600 × 80 = 128,000 FE, 1000 ticks at full output), up to {@link #MAX_FUEL}. The
 * generator offers at most what it has, and only the energy the grid actually takes is burned,
 * so an idle generator keeps its fuel. Fuel goes in by hand (use the generator with a fuel item)
 * or through a hopper (Fabric's item transfer API; items that leave something behind, such as a
 * lava bucket, only by hand).
 *
 * <p>The fuel is kept in the device state ({@link GeneratorState}), written once a second while it
 * burns, when fuel is added and when the host unloads: a crash loses at most a second of burning.
 * Before the host is bound nothing is offered and nothing accepted.
 *
 * <p>As a cell of a twin or quad generator ({@link GeneratorGroup}) it speaks for the whole: fuel, output,
 * switch and redstone are the generator's, whichever cell is asked. A bigger generator must be started by
 * hand ({@link GeneratorStarter}) and runs until its fuel is used up or a cell is added or removed. A cell
 * whose other cells are not loaded gives nothing until they are.
 */
public final class GeneratorBlockEntity extends EnergyDeviceBlockEntity implements EnergyMirrorHost {
	/** Output of a single generator in FE/t while fuelled. */
	public static final long OUTPUT = 128;
	/** Output of a twin generator, FE/t: a quarter more than two single ones. */
	public static final long TWIN_OUTPUT = 320;
	/** Output of a quad generator, FE/t: a quarter more than two twin ones. */
	public static final long QUAD_OUTPUT = 800;
	/** Energy per furnace burn tick of fuel, FE. */
	public static final long FE_PER_BURN_TICK = 80;
	/** Most fuel held by one block, FE (20 coal). */
	public static final long MAX_FUEL = 20 * 1600 * FE_PER_BURN_TICK;
	private static final int SAVE_INTERVAL = 20;

	private boolean loaded;
	private boolean enabled = true;
	private long fuel;
	/** Fuel given before binding (placed and fuelled in the same tick); added when it binds. */
	private long pendingFuel;
	private long savedFuel = -1;
	private int saveTimer;
	private boolean started;
	private Optional<java.util.UUID> leadId = Optional.empty();
	private @org.jetbrains.annotations.Nullable GeneratorGroup group;
	private final FuelInput input = new FuelInput();

	public GeneratorBlockEntity(BlockPos pos, BlockState state) {
		super(EnergyContent.GENERATOR_BLOCK_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return EnergyDeviceTypes.GENERATOR;
	}

	@Override
	protected void buildCapabilities(CapabilityContainer.Builder builder) {
		builder.add(NexTechCapabilities.ENERGY_PRODUCER, new EnergyProducer() {
			@Override
			public long maxProduction() {
				return OUTPUT;
			}

			@Override
			public long offer() {
				return loaded && enabled && !waiting() ? Math.min(OUTPUT, fuel) : 0; // disabled: offers nothing, so burns nothing
			}

			@Override
			public void onProduced(long accepted) {
				if (accepted > 0) {
					fuel = Math.max(0, fuel - accepted);
				}
				saveSometimes();
			}
		});
	}

	private void saveSometimes() {
		if (++saveTimer >= SAVE_INTERVAL) {
			saveTimer = 0;
			if (group != null) {
				group.cells().stream().filter(c -> c.fuel != c.savedFuel).forEach(GeneratorBlockEntity::save);
			} else if (fuel != savedFuel) {
				save();
			}
		}
	}

	// ------------------------------------------------------------------ twin and quad generators

	/**
	 * The output of a generator of this many blocks.
	 *
	 * @param size 1, 2 or 4
	 * @return FE/t
	 */
	public static long output(int size) {
		return size >= 4 ? QUAD_OUTPUT : size >= 2 ? TWIN_OUTPUT : OUTPUT;
	}

	/**
	 * A generator's name by its size.
	 *
	 * @param size 1, 2 or 4
	 * @return "Generator", "Twin Generator" or "Quad Generator"
	 */
	public static String name(int size) {
		return size >= 4 ? "Quad Generator" : size >= 2 ? "Twin Generator" : "Generator";
	}

	/** @return the twin or quad generator it is part of, or {@code null} */
	public @org.jetbrains.annotations.Nullable GeneratorGroup group() {
		return group;
	}

	/** @return how many blocks the generator has: 1, 2 or 4 */
	public int size() {
		return group == null ? 1 : group.size();
	}

	/** @return its output at full load, FE/t */
	public long maxOutput() {
		return output(size());
	}

	/** @return the most fuel it holds, FE */
	public long capacity() {
		return MAX_FUEL * size();
	}

	/** @return whether it is part of a bigger generator whose other blocks are not loaded */
	public boolean waiting() {
		return group == null && getBlockState().getValue(GeneratorPart.PROPERTY) != GeneratorPart.SINGLE;
	}

	/** @return whether its engine runs or may run: always for a single generator, after starting it for a bigger one */
	public boolean started() {
		return group == null ? !waiting() : group.lead().started;
	}

	/**
	 * Starts the engine of a twin or quad generator.
	 *
	 * @return whether it was started now
	 */
	public boolean start() {
		if (group == null || started() || fuel() <= 0) {
			return false;
		}
		group.cells().forEach(c -> c.started = true);
		group.save();
		return true;
	}

	/** The grid took energy from the whole generator, whose lead this is. */
	void produced(long left) {
		if (left <= 0 && started && group != null) {
			group.cells().forEach(c -> c.started = false);
			group.save();
			if (level != null) {
				level.playSound(null, worldPosition, net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH, net.minecraft.sounds.SoundSource.BLOCKS, 0.4f, 0.7f);
			}
			return;
		}
		saveSometimes();
	}

	/**
	 * Makes this block a cell of a bigger generator, or a block of its own again. Called by
	 * {@link EnergyWorld} only.
	 *
	 * @param to    the generator, or {@code null}
	 * @param built whether it was put together or taken apart now; false when it only loads or unloads,
	 *              which leaves the saved state as it is
	 */
	public void setGroup(@org.jetbrains.annotations.Nullable GeneratorGroup to, boolean built) {
		if (group != null) {
			save(); // the fuel burned since the last save, before this block goes its own way
		}
		group = to;
		if (!built) {
			return;
		}
		started = false;
		if (to != null) {
			enabled = to.lead().enabled;
			leadId = to.lead() == this ? Optional.empty() : Optional.of(to.leadId().uuid());
		} else {
			leadId = Optional.empty();
		}
		save();
	}

	long ownFuel() {
		return fuel;
	}

	void setOwnFuel(long value) {
		fuel = value;
	}

	/** @return whether any of its blocks has a redstone signal */
	public boolean powered() {
		if (group == null) {
			return getBlockState().getValue(GeneratorBlock.POWERED);
		}
		return group.cells().stream().anyMatch(c -> c.getBlockState().getValue(GeneratorBlock.POWERED));
	}

	@Override
	protected void onBound(DeviceId id, boolean idChanged) {
		GeneratorState state = state();
		fuel = state.fuel();
		enabled = state.enabled();
		started = state.started();
		leadId = state.lead();
		savedFuel = fuel;
		loaded = true;
		if (pendingFuel > 0) {
			long pending = pendingFuel;
			pendingFuel = 0;
			addFuel(pending);
		}
	}

	@Override
	public BlockState mirror(BlockState current, NodeStatus status, EnergyWorld world) {
		comparators.update(this, signal());
		produced = status.produced();
		long fuel = fuel();
		int gauge = fuel <= 0 ? 0 : (int) Math.min(4, 1 + fuel * 4 / capacity());
		return current.setValue(GeneratorBlock.ACTIVE, produced > 0).setValue(GeneratorBlock.FUEL, gauge);
	}

	private long produced;

	/** @return what the grid took last tick, FE */
	public long produced() {
		return produced;
	}

	private final ComparatorOutput comparators = new ComparatorOutput();

	/** @return a comparator's reading of the fuel, 0 (empty or not ready) to 15 (full) */
	public int signal() {
		return loaded ? EnergyDeviceBlock.comparatorSignal(fuel(), capacity()) : 0;
	}

	// ------------------------------------------------------------------ fuel

	/** @return remaining fuel, FE */
	public long fuel() {
		return group == null ? fuel : group.fuel();
	}

	/** @return whether it may run (a disabled generator keeps its fuel and accepts more) */
	public boolean isEnabled() {
		return group == null ? enabled : group.lead().enabled;
	}

	/**
	 * Enables or disables it, stored at once with its fuel (device state). It takes effect at the next
	 * POWER phase: the grid asks every tick what it offers.
	 *
	 * @param value enabled or not
	 * @return whether it changed (false: it already was, or it is not bound yet)
	 */
	public boolean setEnabled(boolean value) {
		if (!loaded || isEnabled() == value) {
			return false;
		}
		if (group != null) {
			group.cells().forEach(c -> c.enabled = value);
			group.save();
		} else {
			enabled = value;
			save();
		}
		return true;
	}

	/** @return whether the host is bound and its fuel loaded */
	public boolean ready() {
		return loaded;
	}

	/**
	 * Fuel an item would add, FE.
	 *
	 * @param stack the item
	 * @return the energy, 0 if it is no fuel
	 */
	public long fuelValue(ItemStack stack) {
		if (level == null || stack.isEmpty()) {
			return 0;
		}
		return (long) level.fuelValues().burnDuration(stack) * FE_PER_BURN_TICK;
	}

	/**
	 * How many of this item fit.
	 *
	 * @param stack the item (its count is ignored)
	 * @return 0 if none fit, it is no fuel, or the generator is not ready
	 */
	public int room(ItemStack stack) {
		long each = fuelValue(stack);
		if (!loaded || each <= 0) {
			return 0;
		}
		return (int) Math.min(Integer.MAX_VALUE, (capacity() - fuel()) / each);
	}

	/**
	 * Adds fuel and stores it at once (items, tests, operator command). Before the host is bound
	 * the fuel is held and added when it binds.
	 *
	 * @param fe the energy, clamped to the space left
	 * @return what was added (or is held)
	 */
	public long addFuel(long fe) {
		if (fe <= 0) {
			return 0;
		}
		if (!loaded) {
			long held = Math.min(fe, MAX_FUEL - pendingFuel);
			pendingFuel += held;
			return held;
		}
		long added = Math.min(fe, capacity() - fuel());
		putFuel(fuel() + added);
		saveAll();
		return added;
	}

	private void putFuel(long total) {
		if (group != null) {
			group.setFuel(total);
		} else {
			fuel = total;
		}
	}

	private void saveAll() {
		if (group != null) {
			group.save();
		} else {
			save();
		}
	}

	/** @return the hopper-facing fuel input (insert only) */
	public InsertionOnlyStorage<ItemVariant> fuelInput() {
		return group == null ? input : group.lead().input; // one store, so one transaction participant
	}

	private GeneratorState state() {
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		Optional<DeviceId> id = deviceId();
		if (devices.isEmpty() || id.isEmpty()) {
			return GeneratorState.SPEC.defaults().get();
		}
		return devices.get().states().get(id.get(), GeneratorState.SPEC);
	}

	void save() {
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		Optional<DeviceId> id = deviceId();
		if (!loaded || devices.isEmpty() || id.isEmpty() || devices.get().find(id.get()).isEmpty()) {
			return; // a removed device's state was deleted with it and must not come back
		}
		devices.get().states().put(id.get(), GeneratorState.SPEC, new GeneratorState(fuel, enabled, started, leadId));
		savedFuel = fuel;
	}

	@Override
	public void setRemoved() {
		if (level != null && !level.isClientSide() && loaded && fuel != savedFuel) {
			save();
		}
		super.setRemoved();
	}

	/** Hopper input: converts fuel items straight into fuel energy, transactionally. */
	private final class FuelInput extends SnapshotParticipant<Long> implements InsertionOnlyStorage<ItemVariant> {
		@Override
		public long insert(ItemVariant resource, long maxAmount, TransactionContext transaction) {
			if (resource.isBlank() || maxAmount <= 0 || !resource.getItem().getCraftingRemainder().isEmpty()) {
				return 0;
			}
			ItemStack stack = resource.toStack();
			long each = fuelValue(stack);
			long count = Math.min(maxAmount, room(stack));
			if (count <= 0) {
				return 0;
			}
			updateSnapshots(transaction);
			putFuel(fuel() + count * each);
			return count;
		}

		@Override
		protected Long createSnapshot() {
			return fuel();
		}

		@Override
		protected void readSnapshot(Long snapshot) {
			putFuel(snapshot);
		}

		@Override
		protected void onFinalCommit() {
			saveAll();
		}
	}
}
