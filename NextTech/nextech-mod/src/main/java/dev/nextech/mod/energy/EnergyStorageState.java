package dev.nextech.mod.energy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.api.energy.EnergyUnits;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.nbt.Tag;

/**
 * Persistent state of a {@link SimpleEnergyStorage}: the stored energy and the charge remainder.
 *
 * <p>Storages keep this in the world-level device state store (docs/DATA_SYSTEM.md §7), keyed by
 * device UUID, never in block-entity NBT. Capacity, rates and efficiencies are properties of the
 * device type and are not saved. Invalid stored values (negative, remainder out of range) fail to
 * decode, so the store keeps the raw data and the device starts from {@link #EMPTY}. A stored
 * amount above the capacity (for example after a capacity change) is clamped when applied and the
 * difference is logged, never silently dropped.
 *
 * @param stored    stored energy in FE, {@code >= 0}
 * @param remainder charge remainder in micro-FE, in {@code [0, 1_000_000)}
 */
public record EnergyStorageState(long stored, long remainder) {
	/** An empty storage. */
	public static final EnergyStorageState EMPTY = new EnergyStorageState(0, 0);

	/** Codec (schema version 1), with validation. */
	public static final Codec<EnergyStorageState> CODEC = RecordCodecBuilder.<EnergyStorageState>create(i -> i.group(
			Codec.LONG.fieldOf("stored").forGetter(EnergyStorageState::stored),
			Codec.LONG.optionalFieldOf("remainder", 0L).forGetter(EnergyStorageState::remainder)
	).apply(i, EnergyStorageState::new)).validate(EnergyStorageState::validate);

	private static DataResult<EnergyStorageState> validate(EnergyStorageState s) {
		if (s.stored < 0 || s.stored > EnergyUnits.MAX_ENERGY) {
			return DataResult.error(() -> "stored energy out of range: " + s.stored);
		}
		if (s.remainder < 0 || s.remainder >= EnergyUnits.PPM) {
			return DataResult.error(() -> "charge remainder out of range: " + s.remainder);
		}
		return DataResult.success(s);
	}

	/**
	 * Creates the state spec for a storage device type.
	 *
	 * @param deviceType the device type
	 * @return the spec (schema version 1)
	 */
	public static DeviceStateSpec<EnergyStorageState> spec(NamespacedId deviceType) {
		return new DeviceStateSpec<>(deviceType, CODEC, () -> EMPTY,
				MigrationChain.<Tag>builder(deviceType + "/energy_storage", 1).build());
	}

	/**
	 * Captures a storage's current state.
	 *
	 * @param storage the storage
	 * @return its state
	 */
	public static EnergyStorageState of(SimpleEnergyStorage storage) {
		return new EnergyStorageState(storage.stored(), storage.chargeRemainder());
	}

	/**
	 * Applies this state to a storage, logging any energy that did not fit.
	 *
	 * @param storage the storage
	 * @param what    description for the log (for example the device id)
	 * @return energy (FE) that did not fit, {@code 0} normally
	 */
	public long applyTo(SimpleEnergyStorage storage, String what) {
		long lost = storage.restore(stored, remainder);
		if (lost > 0) {
			NexTechLog.DATA.warn("{}: stored energy {} FE exceeds capacity {} FE; {} FE were removed",
					what, stored, storage.capacity(), lost);
		}
		return lost;
	}
}
