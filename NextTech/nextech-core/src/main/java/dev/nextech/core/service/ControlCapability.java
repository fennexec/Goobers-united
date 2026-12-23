package dev.nextech.core.service;

import java.util.List;
import java.util.Optional;

/**
 * What an exposed control point lets a laptop with CONTROL access do to one device (M11.3), and the
 * values it accepts. Each maps to an operation the device already has (the hand, the Devices app,
 * the automations): nothing here adds device behaviour, and the device's own rules still apply.
 */
public enum ControlCapability {
	/** A power switch: close (on) or open (off). */
	SWITCH("switch", "Switch", List.of("on", "off")),
	/** A generator: enable or disable (it keeps its fuel). */
	GENERATOR("generator", "Generator", List.of("enable", "disable")),
	/** A battery's mode: normal, charge only, discharge only, off. */
	BATTERY_MODE("battery_mode", "Battery mode", List.of("normal", "charge", "discharge", "off")),
	/** A switch's or generator's redstone control: ignore, on while powered, off while powered. */
	REDSTONE("redstone", "Redstone", List.of("ignore", "on_when_powered", "off_when_powered")),
	/** A circuit breaker: reset or trip. */
	BREAKER("breaker", "Breaker", List.of("reset", "trip")),
	/** A machine: on or off. */
	MACHINE("machine", "Machine", List.of("on", "off"));

	private final String wire;
	private final String label;
	private final List<String> options;

	ControlCapability(String wire, String label, List<String> values) {
		this.wire = wire;
		this.label = label;
		this.options = values;
	}

	/** @return its wire and save name */
	public String wire() {
		return wire;
	}

	/** @return a player's name for it */
	public String label() {
		return label;
	}

	/** @return the values it accepts, in display order */
	public List<String> options() {
		return options;
	}

	/**
	 * Whether a value is one this capability accepts (exactly, case included).
	 *
	 * @param value the value
	 * @return whether it is supported
	 */
	public boolean accepts(String value) {
		return options.contains(value);
	}

	/**
	 * A capability by its wire name.
	 *
	 * @param wire the name
	 * @return the capability, if known
	 */
	public static Optional<ControlCapability> of(String wire) {
		for (ControlCapability c : values()) {
			if (c.wire.equals(wire)) {
				return Optional.of(c);
			}
		}
		return Optional.empty();
	}
}
