package dev.nextech.core.network.cable;

import dev.nextech.api.network.InterfaceRef;

import java.util.Objects;

/**
 * What a trace observed about one wired port: the three-state safeguard of M5-Q3/Q4 and S1.
 * {@link Connected}, {@link Empty} and {@link Invalid} are positive observations and may change the
 * M4 link; {@link Unknown} never does.
 */
public sealed interface CableObservation {
	/** @return whether this observation may change a saved link */
	default boolean positive() {
		return !(this instanceof Unknown);
	}

	/**
	 * The whole run and both end ports were observed: the port is cabled to {@code far}.
	 *
	 * @param far    the interface at the other end
	 * @param length the run length in cells
	 */
	record Connected(InterfaceRef far, int length) implements CableObservation {
		/** Rejects nulls. */
		public Connected {
			Objects.requireNonNull(far, "far");
		}
	}

	/** Every face of the port is known and no cable points at it. */
	record Empty() implements CableObservation {
	}

	/**
	 * A monotone proof that the port has no valid cable: true however the unknown positions turn out.
	 *
	 * @param reason why
	 * @param at     where (the position that proves it)
	 */
	record Invalid(InvalidReason reason, CablePos at) implements CableObservation {
		/** Rejects nulls. */
		public Invalid {
			Objects.requireNonNull(reason, "reason");
			Objects.requireNonNull(at, "at");
		}
	}

	/**
	 * Something needed was not observable; the saved link is kept.
	 *
	 * @param reason why
	 * @param at     the blocking position, or {@code null} when no position is involved
	 */
	record Unknown(UnknownReason reason, CablePos at) implements CableObservation {
		/** Rejects a null reason. */
		public Unknown {
			Objects.requireNonNull(reason, "reason");
		}
	}

	/** Proofs of invalidity. */
	enum InvalidReason {
		/** Two known cables on the traced interface. */
		TWO_CABLES,
		/** Two known cables on the far interface. */
		TWO_CABLES_FAR,
		/** A device host stands on a cell. */
		OBSTRUCTED,
		/** A cell has more than two link bits (only possible in data not made by placement). */
		OVERLINKED,
		/** The run ends at a cell with no onward bit. */
		DEAD_END,
		/** A cell's bit points at a known cell that does not point back. */
		ONE_SIDED,
		/** A cell's bit points at a known position with neither a cell nor a device host. */
		DANGLING,
		/** A cell's bit points at a device face that is no wired port. */
		NO_PORT,
		/** The run would be longer than {@link CableLimits#MAX_RUN}. */
		TOO_LONG,
		/** The run revisits a cell. */
		LOOP,
		/** Both ends are the same device. */
		SAME_DEVICE
	}

	/** Reasons a trace could not decide. */
	enum UnknownReason {
		/** A needed position is in an unloaded, inaccessible, damaged or missing chunk. */
		POSITION,
		/** A device host on the path is not bound yet. */
		HOST_PENDING,
		/** A device's face table is not cached yet. */
		MAPPING_PENDING,
		/** The far device is not registered in the network engine yet. */
		DEVICE_PENDING,
		/** The traced device is not live (its host is not bound). */
		HOST_NOT_LIVE,
		/** No face of the device maps to the traced interface: not a cable port. */
		NOT_A_PORT,
		/** The trace hit its unit cap (impossible by construction; reported, never acted on). */
		INCOMPLETE
	}
}
