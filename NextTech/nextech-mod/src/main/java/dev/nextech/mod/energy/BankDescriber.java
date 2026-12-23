package dev.nextech.mod.energy;

import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.energy.EnergyWorld.BankView;
import dev.nextech.mod.energy.EnergyWorld.GroupStatus;

import java.util.Locale;
import java.util.Optional;

/**
 * A battery cell's group in words (docs/BATTERY_BANKS.md §5.2, §9), shared by the laptop apps, in-world
 * inspection and {@code /nextech energy node}, so every number says what it covers. Resolved when asked;
 * reads only, never loads a chunk.
 */
public final class BankDescriber {
	private BankDescriber() {
	}

	/**
	 * A short tag for a list row.
	 *
	 * @param world the energy world
	 * @param id    a battery cell
	 * @return "bank of 6", "partly loaded bank, 4 cells", "oversized group", "ownership unknown", "regrouping",
	 *         or "" for a single battery (or a cell not in the grid)
	 */
	public static String tag(EnergyWorld world, DeviceId id) {
		return switch (world.groupStatus(id)) {
			case COMPLETE -> "bank of " + size(world, id);
			case PARTIAL -> "partly loaded bank, " + size(world, id) + " cells";
			case OVERSIZED -> "oversized group";
			case OWNERSHIP_UNKNOWN -> "ownership unknown";
			case PENDING -> "regrouping";
			case SINGLE, NOT_A_BATTERY -> "";
		};
	}

	private static int size(EnergyWorld world, DeviceId id) {
		return world.bank(id).map(b -> b.members().size()).orElse(1);
	}

	/**
	 * What a bank's totals cover.
	 *
	 * @param bank the bank
	 * @return "bank (6 cells)" or "loaded cells (4; more may be unloaded)"
	 */
	public static String covers(BankView bank) {
		return bank.status() == GroupStatus.PARTIAL ? "loaded cells (" + bank.members().size() + "; more may be unloaded)"
				: "bank (" + bank.members().size() + " cells)";
	}

	/**
	 * One line about a cell's group.
	 *
	 * @param world the energy world
	 * @param id    a battery cell
	 * @return the line, or empty for a single battery (or a cell not in the grid)
	 */
	public static Optional<String> line(EnergyWorld world, DeviceId id) {
		return switch (world.groupStatus(id)) {
			case COMPLETE, PARTIAL -> world.bank(id).map(b -> covers(b) + ": " + String.format(Locale.ROOT, "%d / %d FE (%d%%)", b.stored(),
					b.capacity(), percent(b.stored(), b.capacity())));
			case OVERSIZED -> Optional.of("oversized group: more than " + BatteryBanks.MAX_CELLS + " loaded cells (the limit), so each cell works separately");
			case OWNERSHIP_UNKNOWN -> Optional.of("ownership unknown: works as a single battery until an operator resolves it");
			case PENDING -> Optional.of("regrouping: works as a single battery for now");
			case SINGLE, NOT_A_BATTERY -> Optional.empty();
		};
	}

	/**
	 * @param stored   FE
	 * @param capacity FE
	 * @return whole percent, 0 without capacity
	 */
	public static long percent(long stored, long capacity) {
		return capacity <= 0 ? 0 : stored * 100 / capacity;
	}
}
