package dev.nextech.core.network;

import dev.nextech.api.device.DeviceId;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What {@link NetworkEngine#restore} did with a snapshot. Nothing is dropped silently: every entry
 * it could not use as it was is listed here, with the original value, so the caller can quarantine
 * it (the world save keeps quarantined data in the same file).
 *
 * @param devices      devices restored
 * @param wired        cables restored
 * @param associations wireless associations restored
 * @param issues       everything rejected or repaired, in the order it was found
 */
public record RestoreReport(int devices, int wired, int associations, List<Issue> issues) {
	/** Copies the list. */
	public RestoreReport {
		issues = List.copyOf(issues);
	}

	/** What happened to an entry. */
	public enum Action {
		/** The entry was not restored at all. */
		REJECTED,
		/** The entry was restored with a value changed or dropped; the original value is in the issue. */
		REPAIRED
	}

	/**
	 * One rejected or repaired entry.
	 *
	 * @param action   what happened
	 * @param device   the device the entry belongs to, if any
	 * @param reason   a human-readable reason
	 * @param original the original snapshot record ({@link NetworkSnapshot.DeviceEntry}, {@link NetworkSnapshot.GroupEntry},
	 *                 {@link NetworkSnapshot.InterfaceEntry}, {@link NetworkSnapshot.WiredEntry} or
	 *                 {@link NetworkSnapshot.AssociationEntry}), or the original value that was dropped
	 */
	public record Issue(Action action, Optional<DeviceId> device, String reason, Object original) {
		/** Rejects nulls. */
		public Issue {
			Objects.requireNonNull(action, "action");
			Objects.requireNonNull(device, "device");
			Objects.requireNonNull(reason, "reason");
			Objects.requireNonNull(original, "original");
		}
	}

	/**
	 * Returns the issues with one action.
	 *
	 * @param action the action
	 * @return the matching issues
	 */
	public List<Issue> issues(Action action) {
		return issues.stream().filter(i -> i.action() == action).toList();
	}
}
