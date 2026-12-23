package dev.nextech.core.energy;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.energy.EnergyStorage;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Several lossless storage cells seen by the energy engine as one storage (docs/BATTERY_BANKS.md §6).
 *
 * <p>The bank holds no energy of its own: every member's {@link SimpleEnergyStorage} stays the only
 * authority for its charge (and keeps being persisted per device, as today). The bank sums the
 * members' stored energy and capacity, offers {@code min(Σ member limits, bankMaxRate)} each way, and
 * splits each net charge or discharge the engine hands it over the members with
 * {@link #allocate(long, long[], long[])}: proportional to free room (charging) or stored energy
 * (discharging), capped at each member's own limit, rounded by largest remainder with ties to the
 * lower device id. The split depends only on the members' (id, limit, weight), never on the order the
 * members were given in. Members are lossless, so a member's stored energy changes by exactly its
 * share: the bank neither creates nor loses energy.
 *
 * <p>Not thread-safe; the energy engine's thread.
 */
public final class StorageBank implements EnergyStorage {
	/**
	 * One cell of the bank.
	 *
	 * @param id      its device id (orders the members)
	 * @param storage its storage, which stays authoritative
	 */
	public record Member(DeviceId id, SimpleEnergyStorage storage) {
		/**
		 * Validates.
		 *
		 * @throws NullPointerException if a field is null
		 */
		public Member {
			Objects.requireNonNull(id, "id");
			Objects.requireNonNull(storage, "storage");
		}
	}

	private final StorageBankFamily family;
	private final List<Member> members;
	private long operations;

	/**
	 * Creates a bank.
	 *
	 * @param family  the family whose limits apply
	 * @param members the cells, in any order
	 * @throws IllegalArgumentException if there are no members or more than the family allows, a device id
	 *                                  repeats, a storage is given twice, a member is not lossless, or a
	 *                                  member's capacity or rate exceeds the family's
	 */
	public StorageBank(StorageBankFamily family, List<Member> members) {
		this.family = Objects.requireNonNull(family, "family");
		if (members.isEmpty() || members.size() > family.maxCells()) {
			throw new IllegalArgumentException("a " + family.id() + " bank has 1 to " + family.maxCells() + " cells, not " + members.size());
		}
		Set<DeviceId> ids = new HashSet<>();
		Set<SimpleEnergyStorage> storages = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		for (Member m : members) {
			if (!ids.add(m.id())) {
				throw new IllegalArgumentException("device " + m.id() + " is in the bank twice");
			}
			if (!storages.add(m.storage())) {
				throw new IllegalArgumentException("the storage of " + m.id() + " is in the bank twice");
			}
			SimpleEnergyStorage s = m.storage();
			if (!s.lossless()) {
				throw new IllegalArgumentException("device " + m.id() + " is not lossless (" + s.chargeEfficiencyPpm() + " / "
						+ s.dischargeEfficiencyPpm() + " ppm); lossy cells cannot join a bank");
			}
			if (s.capacity() > family.maxCellCapacity() || s.maxCharge() > family.cellRate() || s.maxDischarge() > family.cellRate()) {
				throw new IllegalArgumentException("device " + m.id() + " exceeds the " + family.id() + " cell limits");
			}
		}
		List<Member> sorted = new ArrayList<>(members);
		sorted.sort(Comparator.comparing(Member::id));
		this.members = List.copyOf(sorted);
	}

	/** @return the members, ordered by device id */
	public List<Member> members() {
		return members;
	}

	/** @return the family */
	public StorageBankFamily family() {
		return family;
	}

	@Override
	public long stored() {
		long sum = 0;
		for (Member m : members) {
			sum += m.storage().stored(); // ≤ maxCells × maxCellCapacity ≤ MAX_ENERGY (family check)
		}
		return sum;
	}

	@Override
	public long capacity() {
		long sum = 0;
		for (Member m : members) {
			sum += m.storage().capacity();
		}
		return sum;
	}

	@Override
	public long chargeLimit() {
		long sum = 0;
		for (Member m : members) {
			sum += m.storage().chargeLimit(); // each ≤ cellRate, so the sum ≤ bankMaxRate ≤ MAX_RATE
		}
		return Math.min(sum, family.bankMaxRate());
	}

	@Override
	public long dischargeLimit() {
		long sum = 0;
		for (Member m : members) {
			sum += m.storage().dischargeLimit();
		}
		return Math.min(sum, family.bankMaxRate());
	}

	@Override
	public void charge(long amount) {
		apply(amount, true);
	}

	@Override
	public void discharge(long amount) {
		apply(amount, false);
	}

	/**
	 * The split a charge or discharge would make, without applying it.
	 *
	 * @param amount the net amount, {@code 1 <= amount <=} the limit for that direction
	 * @param charge {@code true} for charging, {@code false} for discharging
	 * @return each member's share, in member order
	 * @throws IllegalArgumentException if the amount is outside {@code [1, limit]}
	 */
	public long[] plan(long amount, boolean charge) {
		long limit = charge ? chargeLimit() : dischargeLimit();
		if (amount <= 0 || amount > limit) {
			throw new IllegalArgumentException((charge ? "charge(" : "discharge(") + amount + ") outside [1, " + limit + "]");
		}
		int n = members.size();
		long[] limits = new long[n];
		long[] weights = new long[n];
		for (int i = 0; i < n; i++) {
			SimpleEnergyStorage s = members.get(i).storage();
			limits[i] = charge ? s.chargeLimit() : s.dischargeLimit();
			weights[i] = charge ? s.capacity() - s.stored() : s.stored();
		}
		return allocate(amount, limits, weights);
	}

	/** @return charge and discharge calls applied so far (the engine makes at most one per tick) */
	public long operations() {
		return operations;
	}

	private void apply(long amount, boolean charge) {
		long[] shares = plan(amount, charge);
		operations++;
		for (int i = 0; i < shares.length; i++) {
			if (shares[i] > 0) {
				if (charge) {
					members.get(i).storage().charge(shares[i]);
				} else {
					members.get(i).storage().discharge(shares[i]);
				}
			}
		}
	}

	/**
	 * Splits an amount over members in a fixed order (docs/BATTERY_BANKS.md §6.2). Members with a limit
	 * of 0 take no part. Each round gives every active member {@code floor(rem × w / W)}; members whose
	 * share reaches their limit get exactly the limit and leave, and the round repeats over the rest;
	 * when no share reaches a limit, the few FE left by rounding go one each to the members with the
	 * largest remainders, ties to the earlier member. Exact: the shares sum to {@code amount}, and no
	 * share exceeds its limit. Pure and overflow-safe ({@link EnergyMath#mulDivFloorRem}).
	 *
	 * @param amount  the amount, {@code 0 <= amount <= Σ limits}
	 * @param limits  each member's limit, {@code >= 0}
	 * @param weights each member's weight, {@code >= 0}; the active weights must sum to at most {@code Long.MAX_VALUE}
	 * @return each member's share
	 * @throws IllegalArgumentException if the arrays differ in length, a value is negative or the amount exceeds Σ limits
	 */
	public static long[] allocate(long amount, long[] limits, long[] weights) {
		int n = limits.length;
		if (weights.length != n) {
			throw new IllegalArgumentException("limits and weights differ in length");
		}
		long total = 0;
		for (int i = 0; i < n; i++) {
			if (limits[i] < 0 || weights[i] < 0) {
				throw new IllegalArgumentException("negative limit or weight at " + i);
			}
			total = Math.addExact(total, limits[i]);
		}
		if (amount < 0 || amount > total) {
			throw new IllegalArgumentException("amount " + amount + " outside [0, " + total + "]");
		}
		long[] shares = new long[n];
		boolean[] active = new boolean[n];
		int count = 0;
		for (int i = 0; i < n; i++) {
			active[i] = limits[i] > 0;
			if (active[i]) {
				count++;
			}
		}
		long rem = amount;
		long[] q = new long[n];
		long[] r = new long[n];
		while (rem > 0 && count > 0) {
			long w = 0;
			for (int i = 0; i < n; i++) {
				if (active[i]) {
					w = Math.addExact(w, weights[i]);
				}
			}
			boolean equal = w == 0; // no weight at all: equal shares
			long divisor = equal ? count : w;
			boolean capped = false;
			for (int i = 0; i < n; i++) {
				if (!active[i]) {
					continue;
				}
				EnergyMath.QuotientRemainder qr = EnergyMath.mulDivFloorRem(rem, equal ? 1 : weights[i], divisor);
				q[i] = qr.quotient();
				r[i] = qr.remainder();
				if (q[i] >= limits[i]) {
					capped = true;
				}
			}
			if (capped) {
				long given = 0;
				for (int i = 0; i < n; i++) {
					if (active[i] && q[i] >= limits[i]) {
						shares[i] = limits[i];
						given += limits[i];
						active[i] = false;
						count--;
					}
				}
				rem -= given;
				continue;
			}
			long sum = 0;
			for (int i = 0; i < n; i++) {
				if (active[i]) {
					shares[i] = q[i];
					sum += q[i];
				}
			}
			long left = rem - sum; // 0 <= left < count
			while (left > 0) {
				int best = -1;
				for (int i = 0; i < n; i++) {
					if (active[i] && (best < 0 || r[i] > r[best])) {
						best = i; // strict >: ties go to the earlier member
					}
				}
				shares[best]++;
				active[best] = false; // at most one extra each
				left--;
			}
			rem = 0;
		}
		return shares;
	}
}
