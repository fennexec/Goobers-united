package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyUnits;
import dev.nextech.api.id.NamespacedId;

import java.util.Objects;

/**
 * A family of storage cells that may form one {@link StorageBank} (docs/BATTERY_BANKS.md §6.1): the
 * largest cell capacity and cell rate the family allows, and the most cells a bank may have. The
 * bank-wide transfer limit is derived from them ({@link #bankMaxRate()}); construction checks that a
 * full bank stays within {@link EnergyUnits#MAX_ENERGY} and {@link EnergyUnits#MAX_RATE}, so every
 * sum a bank computes fits in a {@code long}.
 *
 * @param id              the family id (for logs)
 * @param maxCellCapacity largest capacity of one cell, FE
 * @param cellRate        largest charge and discharge rate of one cell, FE/t
 * @param maxCells        most cells in one bank
 */
public record StorageBankFamily(NamespacedId id, long maxCellCapacity, long cellRate, int maxCells) {
	/**
	 * NexTech's battery: 100,000 FE and 512 FE/t per cell, 64 cells, so a bank holds at most
	 * 6,400,000 FE and moves at most 32,768 FE/t each way. The values mirror
	 * {@code BatteryBlockEntity.CAPACITY} and {@code RATE} (checked by a mod test).
	 */
	public static final StorageBankFamily BATTERY = new StorageBankFamily(NamespacedId.of("nextech", "battery"), 100_000, 512, 64);

	/**
	 * Validates the family.
	 *
	 * @throws IllegalArgumentException if a value is not positive or a full bank exceeds the energy limits
	 */
	public StorageBankFamily {
		Objects.requireNonNull(id, "id");
		if (maxCellCapacity <= 0 || cellRate <= 0 || maxCells <= 0) {
			throw new IllegalArgumentException("family " + id + ": capacity, rate and cell count must be positive");
		}
		if (maxCellCapacity > EnergyUnits.MAX_ENERGY / maxCells) {
			throw new IllegalArgumentException("family " + id + ": " + maxCells + " x " + maxCellCapacity + " FE exceeds MAX_ENERGY");
		}
		if (cellRate > EnergyUnits.MAX_RATE / maxCells) {
			throw new IllegalArgumentException("family " + id + ": " + maxCells + " x " + cellRate + " FE/t exceeds MAX_RATE");
		}
	}

	/** @return the bank-wide limit each way: {@code maxCells × cellRate} FE/t */
	public long bankMaxRate() {
		return (long) maxCells * cellRate;
	}

	/** @return the largest capacity of a full bank: {@code maxCells × maxCellCapacity} FE */
	public long bankMaxCapacity() {
		return (long) maxCells * maxCellCapacity;
	}
}
