package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.AddressMode;
import dev.nextech.api.network.Ipv4Address;

import java.util.Objects;
import java.util.Optional;

/**
 * One piece of configuration a reconfiguration could not keep (docs/NETWORK_SYSTEM.md §17.3 S2). It
 * names the device, what kind of setting it was and where it was, and carries the original value as
 * the snapshot record it was saved as, so the world save can quarantine it exactly as it would have
 * been written. Nothing is discarded silently.
 *
 * @param device   the reconfigured device
 * @param scope    what kind of setting
 * @param index    the interface index, or the LAN group number for {@link Scope#LAN_GROUP}, or
 *                 {@code -1} for {@link Scope#ADDRESSING}
 * @param original the original value: {@link NetworkSnapshot.InterfaceEntry},
 *                 {@link NetworkSnapshot.GroupEntry}, {@link NetworkSnapshot.WiredEntry},
 *                 {@link NetworkSnapshot.AssociationEntry} or {@link Addressing}
 */
public record QuarantinedSetting(DeviceId device, Scope scope, int index, Object original) {

	/** What kind of setting was set aside. */
	public enum Scope {
		/** The device's address configuration (only when the role changes to or from a router). */
		ADDRESSING,
		/** A router LAN group that is no longer declared (mode and subnet). */
		LAN_GROUP,
		/** An interface that is no longer declared, with non-default settings (disabled, or hosting a wireless network). */
		INTERFACE,
		/** A cable on an interface that is no longer declared. */
		WIRED,
		/** A wireless association on an interface that is no longer declared (as client or as access point). */
		ASSOCIATION
	}

	/**
	 * A device's address configuration, as stored in its snapshot entry.
	 *
	 * @param mode          the mode
	 * @param staticAddress the static address
	 * @param sequence      the static-address sequence number
	 * @param reserved      the reserved (held) address
	 * @param remembered    the remembered automatic address
	 */
	public record Addressing(AddressMode mode, Optional<Ipv4Address> staticAddress, long sequence, Optional<Ipv4Address> reserved,
			Optional<Ipv4Address> remembered) {
		/**
		 * Validates the value.
		 *
		 * @throws NullPointerException if a component is null
		 */
		public Addressing {
			Objects.requireNonNull(mode, "mode");
			Objects.requireNonNull(staticAddress, "staticAddress");
			Objects.requireNonNull(reserved, "reserved");
			Objects.requireNonNull(remembered, "remembered");
		}
	}

	/**
	 * Validates the value.
	 *
	 * @throws NullPointerException     if a component is null
	 * @throws IllegalArgumentException if the original is not one of the documented types
	 */
	public QuarantinedSetting {
		Objects.requireNonNull(device, "device");
		Objects.requireNonNull(scope, "scope");
		Objects.requireNonNull(original, "original");
		boolean typed = switch (scope) {
			case ADDRESSING -> original instanceof Addressing && index == -1;
			case LAN_GROUP -> original instanceof NetworkSnapshot.GroupEntry && index >= 0;
			case INTERFACE -> original instanceof NetworkSnapshot.InterfaceEntry && index >= 0;
			case WIRED -> original instanceof NetworkSnapshot.WiredEntry && index >= 0;
			case ASSOCIATION -> original instanceof NetworkSnapshot.AssociationEntry && index >= 0;
		};
		if (!typed) {
			throw new IllegalArgumentException("Original " + original.getClass().getSimpleName() + " does not fit scope " + scope + " at " + index);
		}
	}
}
