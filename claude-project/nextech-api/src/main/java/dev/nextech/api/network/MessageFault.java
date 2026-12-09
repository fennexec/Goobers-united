package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;

import java.util.Objects;
import java.util.Optional;

/**
 * Third-party code that threw while the engine handled a message. The engine catches it and goes on;
 * the host decides how to log it.
 *
 * @param messageId the message id, or 0 for a policy called while a send was being checked
 * @param kind      what threw
 * @param device    the device whose handler threw, or the receiver (for callbacks: the sender)
 * @param policy    for {@link Kind#POLICY}, the policy id
 * @param error     the exception's class name
 */
public record MessageFault(long messageId, Kind kind, DeviceId device, Optional<NamespacedId> policy, String error) {

	/** What threw. */
	public enum Kind {
		/** A {@link MessageHandler}; the message gets {@link DeliveryResult#HANDLER_FAILED}. */
		HANDLER,
		/** A {@link DeliveryCallback}; the result stands. */
		CALLBACK,
		/** An {@link AccessPolicy}; counted as a deny (fail-closed). */
		POLICY
	}

	/**
	 * Validates the fault.
	 *
	 * @throws NullPointerException     if any component is null
	 * @throws IllegalArgumentException if a policy id is given only for, and always for, {@code POLICY}
	 */
	public MessageFault {
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(device, "device");
		Objects.requireNonNull(policy, "policy");
		Objects.requireNonNull(error, "error");
		if ((kind == Kind.POLICY) != policy.isPresent()) {
			throw new IllegalArgumentException("A policy id belongs to POLICY faults only");
		}
	}
}
