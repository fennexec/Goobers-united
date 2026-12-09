package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyConsumer;
import dev.nextech.api.energy.EnergyProducer;
import dev.nextech.api.energy.EnergyStorage;

/**
 * The energy roles of one device node. Any of them may be {@code null}, but not all.
 *
 * @param producer the producer endpoint, or {@code null}
 * @param consumer the consumer endpoint, or {@code null}
 * @param storage  the storage endpoint, or {@code null}
 */
public record DeviceEndpoints(EnergyProducer producer, EnergyConsumer consumer, EnergyStorage storage) {
	/**
	 * Validates that at least one role is present.
	 *
	 * @throws IllegalArgumentException if all roles are {@code null}
	 */
	public DeviceEndpoints {
		if (producer == null && consumer == null && storage == null) {
			throw new IllegalArgumentException("A device needs at least one energy role");
		}
	}

	/**
	 * A producer-only device.
	 *
	 * @param producer the producer
	 * @return the endpoints
	 */
	public static DeviceEndpoints of(EnergyProducer producer) {
		return new DeviceEndpoints(producer, null, null);
	}

	/**
	 * A consumer-only device.
	 *
	 * @param consumer the consumer
	 * @return the endpoints
	 */
	public static DeviceEndpoints of(EnergyConsumer consumer) {
		return new DeviceEndpoints(null, consumer, null);
	}

	/**
	 * A storage-only device.
	 *
	 * @param storage the storage
	 * @return the endpoints
	 */
	public static DeviceEndpoints of(EnergyStorage storage) {
		return new DeviceEndpoints(null, null, storage);
	}
}
