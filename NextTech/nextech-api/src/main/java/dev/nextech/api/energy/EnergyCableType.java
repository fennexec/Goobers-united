package dev.nextech.api.energy;

import dev.nextech.api.id.NamespacedId;

import java.util.Objects;

/**
 * A kind of hidden energy cable with its own capacity (API 0.6). Register it with
 * {@link dev.nextech.api.plugin.NexTechRegistrar#energyCable} and register an item with the same id that lays it
 * ({@code dev.nextech.mod.api.HiddenCableItem}). It works with the cable tool, connects to every other energy cable
 * and device, and loses no energy; a mixed run carries what its weakest cable does.
 *
 * @param id       its permanent id, also its item's; worlds are saved with it. At most {@link #MAX_ID} characters
 * @param name     its short name in the cable tool's messages, such as {@code Gold}; at most {@link #MAX_NAME} characters
 * @param capacity what it carries, FE/t: 1 to {@link EnergyUnits#MAX_RATE}
 * @param colour   its colour when cables are shown, {@code 0xRRGGBB}
 */
public record EnergyCableType(NamespacedId id, String name, long capacity, int colour) {
	/** Longest id, characters. */
	public static final int MAX_ID = 64;
	/** Longest name, characters. */
	public static final int MAX_NAME = 16;
	/** The kinds of cable, of all addons together, that can be laid in one world. */
	public static final int MAX_PER_WORLD = 5;

	/**
	 * Checks the parts.
	 *
	 * @throws IllegalArgumentException if one does not fit
	 */
	public EnergyCableType {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(name, "name");
		if (id.toString().length() > MAX_ID) {
			throw new IllegalArgumentException("Cable id " + id + " is longer than " + MAX_ID + " characters");
		}
		if (name.isBlank() || name.length() > MAX_NAME || name.chars().anyMatch(c -> c < ' ' || c == '\u00a7')) {
			throw new IllegalArgumentException("Cable " + id + ": a name has 1 to " + MAX_NAME + " plain characters");
		}
		if (capacity < 1 || capacity > EnergyUnits.MAX_RATE) {
			throw new IllegalArgumentException("Cable " + id + ": a capacity is 1 to " + EnergyUnits.MAX_RATE + " FE/t, not " + capacity);
		}
		if ((colour & 0xFF00_0000) != 0) {
			throw new IllegalArgumentException("Cable " + id + ": a colour is 0xRRGGBB");
		}
	}
}
