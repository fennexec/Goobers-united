package dev.nextech.api.energy;

import dev.nextech.api.id.NamespacedId;

/**
 * Something that carries energy between neighbours: a cable, bus bar or distribution block.
 *
 * <p>The transfer capacity limits the <b>total</b> energy passing through the connector per tick,
 * whatever the number of neighbours. The engine never routes more than that through it.
 */
public interface EnergyConnector {
	/** Channel that connects to every other channel. */
	NamespacedId UNIVERSAL = NamespacedId.of("nextech", "universal");

	/** Default channel for ordinary cables. */
	NamespacedId STANDARD = NamespacedId.of("nextech", "standard");

	/**
	 * Most energy that may pass through this connector per tick.
	 *
	 * @return FE/t, {@code > 0}, or {@link EnergyUnits#UNLIMITED}
	 */
	long transferCapacity();

	/**
	 * Optional transfer loss in parts per million of the energy delivered through this connector.
	 * {@code 0} (the default) means lossless. See docs/POWER_SYSTEM.md for exactly how losses apply.
	 *
	 * @return loss in ppm, between 0 and {@link EnergyUnits#PPM}
	 */
	default int lossPpm() {
		return 0;
	}

	/**
	 * Compatibility channel. Two connectors connect only when their channels are equal or one of
	 * them is {@link #UNIVERSAL}. Devices connect to any connector.
	 *
	 * @return the channel id
	 */
	default NamespacedId channel() {
		return STANDARD;
	}

	/**
	 * Whether this connector may connect to another one. The default applies the channel rule.
	 * Both sides must agree.
	 *
	 * @param other the neighbour
	 * @return {@code true} if they may connect
	 */
	default boolean canConnect(EnergyConnector other) {
		return channel().equals(other.channel()) || UNIVERSAL.equals(channel()) || UNIVERSAL.equals(other.channel());
	}
}
