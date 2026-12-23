package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.api.energy.EnergyUnits;

/**
 * Reference battery implementation of {@link EnergyStorage}.
 *
 * <p>Rates are network-side (energy crossing the connection). Efficiencies are in ppm:
 * <ul>
 *   <li><b>Charging</b> {@code x} FE adds {@code x * chargeEfficiency} to the store. The fractional
 *       part is carried in {@link #chargeRemainder()} (micro-FE), so small inputs are not rounded
 *       away tick after tick.</li>
 *   <li><b>Discharging</b> {@code y} FE removes {@code ceil(y / dischargeEfficiency)} from the store.
 *       Rounding is always against the storage, so energy is never created.</li>
 * </ul>
 * The stored amount never goes below 0 or above the capacity.
 */
public final class SimpleEnergyStorage implements EnergyStorage {
	private final long capacity;
	private final long maxCharge;
	private final long maxDischarge;
	private final int chargeEfficiencyPpm;
	private final int dischargeEfficiencyPpm;
	private StorageMode mode;
	private long stored;
	private long chargeRemainder;

	/**
	 * Creates an empty, lossless storage that charges and discharges.
	 *
	 * @param capacity     capacity in FE
	 * @param maxCharge    maximum input in FE/t
	 * @param maxDischarge maximum output in FE/t
	 */
	public SimpleEnergyStorage(long capacity, long maxCharge, long maxDischarge) {
		this(capacity, maxCharge, maxDischarge, EnergyUnits.PPM, EnergyUnits.PPM, StorageMode.BOTH);
	}

	/**
	 * Creates an empty storage.
	 *
	 * @param capacity               capacity in FE, between 0 and {@link EnergyUnits#MAX_ENERGY}
	 * @param maxCharge              maximum input in FE/t, between 0 and {@link EnergyUnits#MAX_RATE}
	 * @param maxDischarge           maximum output in FE/t, between 0 and {@link EnergyUnits#MAX_RATE}
	 * @param chargeEfficiencyPpm    charging efficiency, between 1 and {@link EnergyUnits#PPM}
	 * @param dischargeEfficiencyPpm discharging efficiency, between 1 and {@link EnergyUnits#PPM}
	 * @param mode                   input/output restriction
	 */
	public SimpleEnergyStorage(long capacity, long maxCharge, long maxDischarge,
							   int chargeEfficiencyPpm, int dischargeEfficiencyPpm, StorageMode mode) {
		check(capacity, 0, EnergyUnits.MAX_ENERGY, "capacity");
		check(maxCharge, 0, EnergyUnits.MAX_RATE, "maxCharge");
		check(maxDischarge, 0, EnergyUnits.MAX_RATE, "maxDischarge");
		check(chargeEfficiencyPpm, 1, EnergyUnits.PPM, "chargeEfficiencyPpm");
		check(dischargeEfficiencyPpm, 1, EnergyUnits.PPM, "dischargeEfficiencyPpm");
		this.capacity = capacity;
		this.maxCharge = maxCharge;
		this.maxDischarge = maxDischarge;
		this.chargeEfficiencyPpm = chargeEfficiencyPpm;
		this.dischargeEfficiencyPpm = dischargeEfficiencyPpm;
		this.mode = java.util.Objects.requireNonNull(mode, "mode");
	}

	private static void check(long v, long min, long max, String name) {
		if (v < min || v > max) {
			throw new IllegalArgumentException(name + " must be in [" + min + ", " + max + "]: " + v);
		}
	}

	@Override
	public long stored() {
		return stored;
	}

	@Override
	public long capacity() {
		return capacity;
	}

	/**
	 * Fractional stored energy carried between charges, in micro-FE ({@code [0, PPM)}).
	 * Part of the persistent state.
	 *
	 * @return the remainder
	 */
	public long chargeRemainder() {
		return chargeRemainder;
	}

	/** @return maximum input in FE/t (network side) */
	public long maxCharge() {
		return maxCharge;
	}

	/** @return maximum output in FE/t (network side) */
	public long maxDischarge() {
		return maxDischarge;
	}

	/** @return charging efficiency in ppm ({@link EnergyUnits#PPM} = lossless) */
	public int chargeEfficiencyPpm() {
		return chargeEfficiencyPpm;
	}

	/** @return discharging efficiency in ppm ({@link EnergyUnits#PPM} = lossless) */
	public int dischargeEfficiencyPpm() {
		return dischargeEfficiencyPpm;
	}

	/** @return whether charging and discharging are both lossless */
	public boolean lossless() {
		return chargeEfficiencyPpm == EnergyUnits.PPM && dischargeEfficiencyPpm == EnergyUnits.PPM;
	}

	/**
	 * Current input/output restriction.
	 *
	 * @return the mode
	 */
	public StorageMode mode() {
		return mode;
	}

	/**
	 * Changes the input/output restriction. Takes effect on the next tick.
	 *
	 * @param mode the new mode
	 */
	public void setMode(StorageMode mode) {
		this.mode = java.util.Objects.requireNonNull(mode, "mode");
	}

	@Override
	public long chargeLimit() {
		if (!mode.allowsInput() || stored >= capacity) {
			return 0;
		}
		long room = capacity - stored;
		// floor(x * eff / PPM) <= room for every x <= floor(room * PPM / eff), so the store never overflows.
		long byRoom = EnergyMath.mulDivFloor(room, EnergyUnits.PPM, chargeEfficiencyPpm);
		return Math.min(maxCharge, byRoom);
	}

	@Override
	public long dischargeLimit() {
		if (!mode.allowsOutput() || stored == 0) {
			return 0;
		}
		// ceil(y * PPM / eff) <= stored for every y <= floor(stored * eff / PPM).
		long byStore = EnergyMath.mulDivFloor(stored, dischargeEfficiencyPpm, EnergyUnits.PPM);
		return Math.min(maxDischarge, byStore);
	}

	@Override
	public void charge(long amount) {
		if (amount <= 0 || amount > chargeLimit()) {
			throw new IllegalArgumentException("charge(" + amount + ") outside [1, " + chargeLimit() + "]");
		}
		// amount <= MAX_RATE (2^40) and eff <= 2^20, so the product fits in a long.
		long micro = amount * chargeEfficiencyPpm + chargeRemainder;
		long gain = micro / EnergyUnits.PPM;
		chargeRemainder = micro % EnergyUnits.PPM;
		stored = Math.min(capacity, stored + gain);
		if (stored == capacity) {
			chargeRemainder = 0;
		}
	}

	@Override
	public void discharge(long amount) {
		if (amount <= 0 || amount > dischargeLimit()) {
			throw new IllegalArgumentException("discharge(" + amount + ") outside [1, " + dischargeLimit() + "]");
		}
		long cost = EnergyMath.mulDivCeil(amount, EnergyUnits.PPM, dischargeEfficiencyPpm);
		stored -= cost;
	}

	/**
	 * Restores persisted state. Values outside the valid range are clamped, and the energy removed
	 * by clamping is returned so the caller can log it. Nothing is discarded silently.
	 *
	 * @param stored    persisted stored energy
	 * @param remainder persisted charge remainder in micro-FE
	 * @return energy (FE) removed because it did not fit, {@code 0} normally
	 */
	public long restore(long stored, long remainder) {
		long clamped = Math.max(0, Math.min(capacity, stored));
		this.stored = clamped;
		this.chargeRemainder = remainder >= 0 && remainder < EnergyUnits.PPM && clamped < capacity ? remainder : 0;
		return Math.max(0, stored - clamped);
	}
}
