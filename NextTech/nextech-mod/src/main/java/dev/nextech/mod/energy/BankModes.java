package dev.nextech.mod.energy;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.device.DeviceManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Sets the mode of every cell of a battery bank: the one path of the {@code BATTERY_BANK} automation action
 * and the Device Manager's "Set whole bank" (docs/BATTERY_BANKS.md §9). The bank is resolved now from one
 * member cell; it must be COMPLETE (a lone cell is a bank of one) and the actor must be allowed to configure
 * every member, or nothing changes. Modes only: no energy moves.
 */
public final class BankModes {
	private BankModes() {
	}

	/**
	 * The outcome.
	 *
	 * @param done whether the bank has the mode now ({@code false}: refused, nothing changed)
	 * @param text "bank of 6 cells set to charge only", "bank already charge only", or why it was refused
	 */
	public record Result(boolean done, String text) {
	}

	/**
	 * Sets the mode.
	 *
	 * @param world   the energy world
	 * @param devices the device manager
	 * @param member  one cell of the bank
	 * @param mode    the mode
	 * @param may     whether the actor may configure a device
	 * @return the outcome
	 */
	public static Result set(EnergyWorld world, DeviceManager devices, DeviceId member, StorageMode mode, Predicate<DeviceInfo> may) {
		EnergyWorld.BankTarget bank = world.bankForAction(member);
		if (bank.refusal() != null) {
			return new Result(false, bank.refusal());
		}
		List<BatteryBlockEntity> cells = new ArrayList<>();
		for (DeviceId id : bank.members()) {
			Optional<DeviceInfo> info = devices.find(id);
			if (info.isEmpty() || !(devices.liveHost(id).orElse(null) instanceof BatteryBlockEntity cell) || cell.isRemoved()) {
				return new Result(false, "bank membership is being updated");
			}
			if (!may.test(info.get())) {
				return new Result(false, "its owner may not configure every cell of the bank");
			}
			cells.add(cell);
		}
		int changed = 0;
		for (BatteryBlockEntity cell : cells) {
			changed += cell.setMode(mode) ? 1 : 0;
		}
		String label = BatteryBlockEntity.label(mode);
		return new Result(true, changed > 0 ? "bank of " + cells.size() + (cells.size() == 1 ? " cell" : " cells") + " set to " + label
				: "bank already " + label);
	}

	/**
	 * A fingerprint of a bank's members, for a view to say which bank it showed. Only ever used to refuse an
	 * action when the bank has changed since; never to decide membership or rights.
	 *
	 * @param members the members, in id order
	 * @return the fingerprint
	 */
	public static String fingerprint(List<DeviceId> members) {
		return members.size() + "-" + Integer.toHexString(members.hashCode());
	}
}
