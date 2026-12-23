package dev.nextech.core.service;

import dev.nextech.api.feature.Feature;

import java.util.List;
import java.util.Optional;

/**
 * What an exposed control point lets a laptop with CONTROL access do to one device (M11.3), and the
 * values it accepts. Each maps to an operation the device already has (the hand, the Devices app,
 * the automations): nothing here adds device behaviour, and the device's own rules still apply.
 */
public final class ControlCapability {
	/** A power switch: close (on) or open (off). */
	public static final ControlCapability SWITCH = new ControlCapability("switch", "Switch", List.of("on", "off"));
	/** A generator: enable or disable (it keeps its fuel). */
	public static final ControlCapability GENERATOR = new ControlCapability("generator", "Generator", List.of("enable", "disable"));
	/** A battery's mode: normal, charge only, discharge only, off. */
	public static final ControlCapability BATTERY_MODE = new ControlCapability("battery_mode", "Battery mode", List.of("normal", "charge", "discharge", "off"));
	/** A switch's or generator's redstone control: ignore, on while powered, off while powered. */
	public static final ControlCapability REDSTONE = new ControlCapability("redstone", "Redstone", List.of("ignore", "on_when_powered", "off_when_powered"));
	/** A circuit breaker: reset or trip. */
	public static final ControlCapability BREAKER = new ControlCapability("breaker", "Breaker", List.of("reset", "trip"));
	/** A machine: on or off. */
	public static final ControlCapability MACHINE = new ControlCapability("machine", "Machine", List.of("on", "off"));

	private static final List<ControlCapability> BUILT_IN = List.of(SWITCH, GENERATOR, BATTERY_MODE, REDSTONE, BREAKER, MACHINE);
	/** Starts the wire name of a device feature: {@code f:lock}. */
	private static final String FEATURE = "f:";

	private final String wire;
	private final String label;
	private final List<String> options;

	private ControlCapability(String wire, String label, List<String> values) {
		this.wire = wire;
		this.label = label;
		this.options = values;
	}

	/**
	 * A device's own feature (M14). Its values belong to the device type: a saved control point knows only
	 * the feature's id, so it survives the mod that adds the device being taken out.
	 *
	 * @param feature the feature's id
	 * @param values  its values, or empty if not known here
	 * @return the capability
	 */
	public static ControlCapability feature(String feature, List<String> values) {
		String label = Feature.label(feature);
		return new ControlCapability(FEATURE + feature, Character.toUpperCase(label.charAt(0)) + label.substring(1), List.copyOf(values));
	}

	/** @return the feature's id, or empty for a built-in capability */
	public Optional<String> feature() {
		return wire.startsWith(FEATURE) ? Optional.of(wire.substring(FEATURE.length())) : Optional.empty();
	}

	/** @return its save name */
	public String wire() {
		return wire;
	}

	/** @return its name in a controls reply: a feature's with its values, which the asking laptop does not know */
	String wireWithOptions() {
		return feature().isPresent() ? wire + ":" + String.join(",", options) : wire;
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
	 * A capability by its wire name (untrusted).
	 *
	 * @param wire the name, a feature's with or without its values
	 * @return the capability, if known
	 */
	public static Optional<ControlCapability> of(String wire) {
		if (wire.startsWith(FEATURE)) {
			String[] p = wire.substring(FEATURE.length()).split(":", -1);
			List<String> values = p.length < 2 || p[1].isEmpty() ? List.of() : List.of(p[1].split(",", -1));
			boolean ok = p.length <= 2 && Feature.valid(p[0], Feature.MAX_ID) && values.size() <= Feature.MAX_CONTROL_VALUES
					&& values.stream().allMatch(v -> Feature.valid(v, Feature.MAX_VALUE));
			return ok ? Optional.of(feature(p[0], values)) : Optional.empty();
		}
		return BUILT_IN.stream().filter(c -> c.wire.equals(wire)).findFirst();
	}

	/** Two are the same if they name the same thing; a feature's values are only information. */
	@Override
	public boolean equals(Object o) {
		return o instanceof ControlCapability c && c.wire.equals(wire);
	}

	@Override
	public int hashCode() {
		return wire.hashCode();
	}

	@Override
	public String toString() {
		return wire;
	}
}
