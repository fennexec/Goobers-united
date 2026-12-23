package dev.nextech.mod.device.state;

import dev.nextech.api.device.DeviceId;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.core.device.PlacementClaim;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The incremental ownership read-back (docs/BATTERY_BANKS.md §8.3 rule 3, §16.4): what the server
 * thread wants confirmed ({@link Request}, immutable, built on the server thread), the pure
 * computation over the files as read from disk ({@link #compute}, run on the IO pool: it touches
 * nothing but its arguments), and what was found ({@link Result}, immutable, applied on the server
 * thread, which validates it against the current state first).
 *
 * <p>Only pending work is indexed: unconfirmed placement claims, pending unknown states and
 * unconfirmed conflict entries. Everything else in the files is skipped after a string comparison
 * of its id.
 */
public final class OwnershipReadBack {
	private OwnershipReadBack() {
	}

	/**
	 * A claim to confirm.
	 *
	 * @param id              the device
	 * @param claim           the claim as held by the host when the request was made
	 * @param snapshotVersion the store's change counter for the device at that time
	 */
	public record ClaimItem(DeviceId id, PlacementClaim claim, long snapshotVersion) {
	}

	/**
	 * What to look for. All collections are immutable copies.
	 *
	 * @param generation     the request's number; results of older requests are discarded
	 * @param claims         claims to confirm
	 * @param pendingUnknown devices whose unknown state is not yet confirmed in R on disk
	 * @param entryKeys      conflict entries not yet confirmed on disk
	 * @param snapshotKeys   content keys of snapshots whose on-disk state is reported (device id → key)
	 */
	public record Request(long generation, List<ClaimItem> claims, Set<DeviceId> pendingUnknown, Set<String> entryKeys,
						  Map<DeviceId, String> snapshotKeys) {
		/** Copies everything. */
		public Request {
			claims = List.copyOf(claims);
			pendingUnknown = Set.copyOf(pendingUnknown);
			entryKeys = Set.copyOf(entryKeys);
			snapshotKeys = Map.copyOf(snapshotKeys);
		}

		/** @return whether there is nothing to confirm */
		public boolean isEmpty() {
			return claims.isEmpty() && pendingUnknown.isEmpty() && entryKeys.isEmpty() && snapshotKeys.isEmpty();
		}
	}

	/** What the file says about a claim. */
	public enum ClaimOutcome {
		/** The on-disk snapshot is the requested one and equals the claim exactly. */
		MATCH,
		/** The on-disk snapshot is the requested one and differs from the claim. */
		MISMATCH,
		/** The on-disk snapshot is not the one in memory at request time (an older or other file): no conclusion. */
		STALE,
		/** No (decodable) on-disk snapshot: nothing confirmed. */
		ABSENT
	}

	/**
	 * The result for one claim.
	 *
	 * @param item         the request item
	 * @param outcome      what was found in F
	 * @param diskSnapshot the on-disk snapshot (a private copy), or null
	 * @param rOnDisk      the device's ownership state in R as read, or null if R was not read or has no entry
	 */
	public record ClaimResult(ClaimItem item, ClaimOutcome outcome, CompoundTag diskSnapshot, OwnershipState rOnDisk) {
	}

	/**
	 * What a read-back found. Built only by {@link #compute}.
	 *
	 * @param generation    the request's number
	 * @param fRead         whether F was read and decoded completely
	 * @param rRead         whether R was read and decoded completely
	 * @param claims        per-claim results (empty if F was not read)
	 * @param unknownOnDisk pending devices whose R entry on disk is OWNERSHIP_UNKNOWN
	 * @param confirmedKeys snapshot and entry keys found on disk
	 */
	public record Result(long generation, boolean fRead, boolean rRead, List<ClaimResult> claims, Set<DeviceId> unknownOnDisk,
						 Set<String> confirmedKeys) {
		/** Copies everything. */
		public Result {
			claims = List.copyOf(claims);
			unknownOnDisk = Set.copyOf(unknownOnDisk);
			confirmedKeys = Set.copyOf(confirmedKeys);
		}

		/**
		 * A result that confirms nothing (failed or skipped read).
		 *
		 * @param generation the request's number
		 * @return the result
		 */
		public static Result nothing(long generation) {
			return new Result(generation, false, false, List.of(), Set.of(), Set.of());
		}
	}

	/**
	 * Computes a result from the {@code data} compounds of F and R as read from disk. Pure: safe on
	 * any thread; it only reads its arguments (which nobody else holds).
	 *
	 * @param request the request
	 * @param f       F's data compound, or empty if it could not be read completely
	 * @param r       R's data compound, or empty if it could not be read completely
	 * @return the result
	 */
	public static Result compute(Request request, Optional<CompoundTag> f, Optional<CompoundTag> r) {
		Map<String, ClaimItem> claims = new HashMap<>();
		request.claims().forEach(c -> claims.put(c.id().toString(), c));
		Map<String, String> snapKeys = new HashMap<>();
		request.snapshotKeys().forEach((id, key) -> snapKeys.put(id.toString(), key));
		Set<String> entryDevices = new HashSet<>();
		for (String key : request.entryKeys()) {
			entryDevices.add(key.substring("entry:".length(), key.indexOf('#')));
		}
		List<ClaimResult> claimResults = new ArrayList<>();
		Set<String> confirmed = new HashSet<>();
		Set<String> seenClaims = new HashSet<>();
		if (f.isPresent()) {
			for (Tag t : f.get().getListOrEmpty("provenance")) {
				if (!(t instanceof CompoundTag c)) {
					continue;
				}
				String id = c.getStringOr("id", "");
				ClaimItem item = claims.get(id);
				String expected = snapKeys.get(id);
				if (item == null && expected == null) {
					continue; // not pending: skipped without decoding
				}
				if (expected != null && expected.equals("snapshot:" + id + ":" + c.hashCode())) {
					confirmed.add(expected);
				}
				if (item != null) {
					seenClaims.add(id);
					try {
						OwnershipStore.Snapshot disk = OwnershipStore.Snapshot.decode(c);
						// compared only if the file holds exactly the snapshot that was in memory at request time:
						// an older file (not yet rewritten) is no evidence either way
						ClaimOutcome outcome = expected == null || !expected.equals("snapshot:" + id + ":" + c.hashCode()) ? ClaimOutcome.STALE
								: disk.matchesClaim(item.claim()) ? ClaimOutcome.MATCH : ClaimOutcome.MISMATCH;
						claimResults.add(new ClaimResult(item, outcome, c.copy(), null));
					} catch (RuntimeException e) {
						claimResults.add(new ClaimResult(item, ClaimOutcome.ABSENT, null, null)); // malformed on disk confirms nothing
					}
				}
			}
			for (ClaimItem item : request.claims()) {
				if (!seenClaims.contains(item.id().toString())) {
					claimResults.add(new ClaimResult(item, ClaimOutcome.ABSENT, null, null));
				}
			}
			if (!entryDevices.isEmpty()) {
				for (Tag t : f.get().getListOrEmpty("ownership_conflicts")) {
					if (t instanceof CompoundTag c && entryDevices.contains(c.getStringOr("id", ""))) {
						String id = c.getStringOr("id", "");
						for (Tag e : c.getListOrEmpty("conflicts")) {
							e.asCompound().flatMap(x -> x.getInt("seq")).ifPresent(seq -> {
								String key = OwnershipStore.entryKey(new DeviceId(java.util.UUID.fromString(id)), seq);
								if (request.entryKeys().contains(key)) {
									confirmed.add(key);
								}
							});
						}
					}
				}
			}
		}
		Set<DeviceId> unknownOnDisk = new HashSet<>();
		Map<String, OwnershipState> rStates = new HashMap<>();
		if (r.isPresent() && (!request.pendingUnknown().isEmpty() || !claims.isEmpty())) {
			Map<String, DeviceId> pending = new HashMap<>();
			request.pendingUnknown().forEach(id -> pending.put(id.toString(), id));
			for (Tag t : r.get().getListOrEmpty("devices")) {
				if (t instanceof CompoundTag c) {
					String id = c.getStringOr("id", "");
					DeviceId pendingId = pending.get(id);
					if (pendingId == null && !claims.containsKey(id)) {
						continue;
					}
					// schema 1 entries without owner_state: an owner means KNOWN_OWNER, none means unknown (§8.9)
					String raw = c.getStringOr("owner_state", c.contains("owner") ? "KNOWN_OWNER" : "OWNERSHIP_UNKNOWN");
					OwnershipState state;
					try {
						state = OwnershipState.valueOf(raw);
					} catch (IllegalArgumentException e) {
						state = OwnershipState.OWNERSHIP_UNKNOWN; // malformed: never treated as known
					}
					rStates.put(id, state);
					if (pendingId != null && state == OwnershipState.OWNERSHIP_UNKNOWN) {
						unknownOnDisk.add(pendingId);
					}
				}
			}
		}
		List<ClaimResult> withR = new ArrayList<>();
		for (ClaimResult c : claimResults) {
			withR.add(new ClaimResult(c.item(), c.outcome(), c.diskSnapshot(), rStates.get(c.item().id().toString())));
		}
		return new Result(request.generation(), f.isPresent(), r.isPresent(), f.isPresent() ? withR : List.of(), unknownOnDisk, confirmed);
	}
}
