package dev.nextech.mod.content.energy;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.energy.EnergyConsumer;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import dev.nextech.mod.NexTechRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * Host of the presence sensor. Needs {@link #CONSUMPTION} FE/t; while fully served it reads, every
 * {@link #INTERVAL} ticks, how many players are within its radius.
 *
 * <p><b>Detection</b> reads the dimension's own player list ({@link ServerLevel#players()}), the
 * players' server positions, and nothing else: no chunk is scanned or loaded, mobs and other entities
 * are never looked at, spectators are not counted, and other dimensions are not seen. A player always
 * stands in a loaded chunk, so a detection area that is partly unloaded simply has nobody in its
 * unloaded part. The radius is a sphere around the block's centre, its boundary included.
 *
 * <p><b>Transitions.</b> The first reading after the sensor is placed, loaded, or powered again is a
 * baseline and starts nothing; after that, a change between "nobody" and "someone" sets the block
 * state (the redstone output, with the usual neighbour updates, only then) and reports the change
 * to the automations. Losing power clears the output and the baseline without an event. Nothing about
 * players is stored: the reading is memory only.
 */
public final class PresenceSensorBlockEntity extends EnergyDeviceBlockEntity {
	/** Demand in FE/t (a small sensor: twice a terminal). */
	public static final long CONSUMPTION = 2;
	/** Ticks between readings. */
	public static final int INTERVAL = 10;

	/** Game time it was last fully served, -1 for never. */
	private long servedAt = -1;
	private boolean baseline;
	private boolean present;
	private int count;
	private int outputChanges;

	public PresenceSensorBlockEntity(BlockPos pos, BlockState state) {
		super(EnergyContent.PRESENCE_SENSOR_BLOCK_ENTITY, pos, state);
	}

	@Override
	public DeviceType deviceType() {
		return EnergyDeviceTypes.PRESENCE_SENSOR;
	}

	@Override
	protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
		builder.add(NexTechCapabilities.ENERGY_CONSUMER, new EnergyConsumer() {
			@Override
			public long maxConsumption() {
				return CONSUMPTION;
			}

			@Override
			public long request() {
				return CONSUMPTION;
			}

			@Override
			public void onReceived(long received, long requested) {
				if (requested > 0 && received >= requested && level != null) {
					servedAt = level.getGameTime();
				}
			}
		});
	}

	/** @return whether it was fully served by the grid in the last two ticks */
	public boolean powered() {
		return level != null && servedAt >= 0 && level.getGameTime() - servedAt <= 2;
	}

	/** @return whether someone is present now (false while unpowered or before the first reading) */
	public boolean present() {
		return baseline && present;
	}

	/**
	 * What it reads now, for a condition: empty while unpowered or before its first reading (it cannot
	 * tell), otherwise whether someone is there. Read only.
	 *
	 * @return someone, nobody, or unknown
	 */
	public Optional<Boolean> reading() {
		return powered() && baseline ? Optional.of(present) : Optional.empty();
	}

	/** @return how many players it saw at its last reading (0 while unpowered) */
	public int count() {
		return baseline ? count : 0;
	}

	/** @return how often the redstone output changed (with neighbour updates) since it was loaded */
	public int outputChanges() {
		return outputChanges;
	}

	/** @return its radius, blocks (stored; the default before it is bound) */
	public int radius() {
		Optional<DeviceId> id = deviceId();
		return id.flatMap(i -> NexTechRuntime.devices().map(d -> d.states().get(i, PresenceSensorState.SPEC).radius()))
				.orElse(PresenceSensorState.DEFAULT_RADIUS);
	}

	/**
	 * The radius changed: the area moved, nobody did, so the next reading is a fresh baseline (no event;
	 * the output follows that reading).
	 */
	public void radiusChanged() {
		baseline = false;
	}

	/** Server tick: a reading every {@link #INTERVAL} ticks. */
	void serverTick(ServerLevel level) {
		if ((level.getGameTime() + getBlockPos().asLong()) % INTERVAL != 0) {
			return;
		}
		Optional<DeviceId> id = deviceId();
		if (id.isEmpty()) {
			return;
		}
		if (!powered()) {
			// off: no output, no reading; when power returns the next reading is a fresh baseline
			baseline = false;
			present = false;
			count = 0;
			show(level, false, false);
			return;
		}
		int seen = count(level, Vec3.atCenterOf(getBlockPos()), radius());
		boolean now = seen > 0;
		count = seen;
		if (!baseline) {
			baseline = true; // placed, loaded or powered again: what is there now is the starting point
			present = now;
			show(level, true, now);
			return;
		}
		if (now != present) {
			present = now;
			show(level, true, now);
			dev.nextech.mod.automation.Automations.get().ifPresent(a -> a.presenceChanged(id.get(), now));
		} else {
			show(level, true, now);
		}
	}

	/** Writes the block state only when it differs: neighbours are told only when the output changes. */
	private void show(ServerLevel level, boolean active, boolean someone) {
		BlockState state = getBlockState();
		if (!(state.getBlock() instanceof PresenceSensorBlock)) {
			return;
		}
		BlockState next = state.setValue(PresenceSensorBlock.ACTIVE, active).setValue(PresenceSensorBlock.PRESENT, someone);
		if (next != state) {
			boolean output = state.getValue(PresenceSensorBlock.PRESENT) != someone;
			if (output) {
				outputChanges++;
			}
			level.setBlock(getBlockPos(), next, output ? Block.UPDATE_ALL : Block.UPDATE_CLIENTS);
		}
	}

	/**
	 * Players within a radius of a point, in that level only: its player list, never its chunks;
	 * spectators are not counted.
	 *
	 * @param level  the level
	 * @param centre the centre
	 * @param radius blocks (the boundary counts)
	 * @return how many
	 */
	public static int count(ServerLevel level, Vec3 centre, int radius) {
		double limit = (double) radius * radius;
		int n = 0;
		for (ServerPlayer player : level.players()) {
			if (!player.isSpectator() && player.isAlive() && player.position().distanceToSqr(centre) <= limit) {
				n++;
			}
		}
		return n;
	}
}
