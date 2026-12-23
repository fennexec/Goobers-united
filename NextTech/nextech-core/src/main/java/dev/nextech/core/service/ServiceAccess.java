package dev.nextech.core.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A server's access table (M11): which laptops may use its services, and which asked to. It is
 * immutable; every change returns a new table, kept by the server in its device state.
 *
 * <p>Laptops are identified only by their device UUID, as the network engine authenticates it on
 * every message ({@code Message.source()}), never by a name or a player id in a payload. Access is
 * deny by default. A laptop owned by the server's owner (by the device registry, never by a claim)
 * may VIEW without a grant ({@link #level}); nothing ever gets CONTROL without an explicit grant. A
 * replaced laptop has a new UUID, so it inherits nothing.
 *
 * @param grants   laptops allowed in, in the order granted, at most {@link #MAX_GRANTS}, one per laptop
 * @param requests laptops that asked for access, oldest first, at most {@link #MAX_REQUESTS}, one per
 *                 laptop, none of them granted
 */
public record ServiceAccess(List<Grant> grants, List<AccessRequest> requests) {
	/** Most grants. */
	public static final int MAX_GRANTS = 16;
	/** Most pending access requests. */
	public static final int MAX_REQUESTS = 8;
	/** Longest laptop name kept with a grant or request, characters. */
	public static final int MAX_NAME = 24;
	/** How long an access request waits for the owner, ticks (an hour of play, as the M9.3 message lifetime). */
	public static final long REQUEST_LIFETIME = 72_000;
	/** An empty table. */
	public static final ServiceAccess EMPTY = new ServiceAccess(List.of(), List.of());

	/**
	 * A laptop allowed in.
	 *
	 * @param laptop its device UUID
	 * @param name   its name when granted (display only, never used to decide anything)
	 * @param level  VIEW or CONTROL
	 */
	public record Grant(UUID laptop, String name, AccessLevel level) {
		public Grant {
			Objects.requireNonNull(laptop, "laptop");
			Objects.requireNonNull(level, "level");
			if (level == AccessLevel.NONE) {
				throw new IllegalArgumentException("a grant gives VIEW or CONTROL");
			}
			name = ServiceText.clean(name, MAX_NAME);
		}
	}

	/**
	 * A laptop that asked for access.
	 *
	 * @param laptop its device UUID (authenticated sender of the request)
	 * @param name   its name as the server looked it up (display only)
	 * @param asked  game time of the request
	 */
	public record AccessRequest(UUID laptop, String name, long asked) {
		public AccessRequest {
			Objects.requireNonNull(laptop, "laptop");
			name = ServiceText.clean(name, MAX_NAME);
		}
	}

	/** What a request for access did. */
	public enum RequestResult {
		/** Recorded for the owner to answer. */
		RECORDED,
		/** It was already waiting (its time is not renewed). */
		ALREADY_PENDING,
		/** The laptop already has access. */
		ALREADY_GRANTED,
		/** {@link #MAX_REQUESTS} requests are waiting: not recorded. */
		FULL
	}

	/**
	 * A table after a change, and what the change did.
	 *
	 * @param access the new table (the same one if nothing changed)
	 * @param result what happened
	 */
	public record Change<R>(ServiceAccess access, R result) {
	}

	public ServiceAccess {
		grants = List.copyOf(grants);
		requests = List.copyOf(requests);
		if (grants.size() > MAX_GRANTS || requests.size() > MAX_REQUESTS) {
			throw new IllegalArgumentException("access table over its limits");
		}
		Set<UUID> seen = new HashSet<>();
		for (Grant g : grants) {
			if (!seen.add(g.laptop())) {
				throw new IllegalArgumentException("a laptop is granted twice");
			}
		}
		for (AccessRequest r : requests) {
			if (!seen.add(r.laptop())) {
				throw new IllegalArgumentException("a laptop is both granted and waiting, or waiting twice");
			}
		}
	}

	/**
	 * Builds a table from saved lists, dropping what breaks the rules (repeated laptops, a request of a
	 * granted laptop, entries over the limits): the first ones are kept.
	 *
	 * @param grants   saved grants
	 * @param requests saved requests
	 * @return the table
	 */
	public static ServiceAccess load(List<Grant> grants, List<AccessRequest> requests) {
		Set<UUID> seen = new HashSet<>();
		List<Grant> g = new ArrayList<>();
		for (Grant x : grants) {
			if (g.size() < MAX_GRANTS && seen.add(x.laptop())) {
				g.add(x);
			}
		}
		List<AccessRequest> r = new ArrayList<>();
		for (AccessRequest x : requests) {
			if (r.size() < MAX_REQUESTS && seen.add(x.laptop())) {
				r.add(x);
			}
		}
		return new ServiceAccess(g, r);
	}

	/**
	 * How many saved entries {@link #load} drops.
	 *
	 * @param grants   saved grants
	 * @param requests saved requests
	 * @return the number dropped
	 */
	public static int dropped(List<Grant> grants, List<AccessRequest> requests) {
		ServiceAccess kept = load(grants, requests);
		return grants.size() + requests.size() - kept.grants().size() - kept.requests().size();
	}

	/**
	 * A laptop's access now.
	 *
	 * @param laptop        its authenticated device UUID
	 * @param ownersLaptop  whether the device registry records it as owned by the server's owner
	 * @return its level: its grant, or VIEW for the owner's own laptops, or NONE
	 */
	public AccessLevel level(UUID laptop, boolean ownersLaptop) {
		AccessLevel granted = grant(laptop).map(Grant::level).orElse(AccessLevel.NONE);
		AccessLevel automatic = ownersLaptop ? AccessLevel.VIEW : AccessLevel.NONE;
		return granted.compareTo(automatic) >= 0 ? granted : automatic;
	}

	/** @return the laptop's grant, if it has one */
	public Optional<Grant> grant(UUID laptop) {
		return grants.stream().filter(g -> g.laptop().equals(laptop)).findFirst();
	}

	/** @return the laptop's waiting request, if any */
	public Optional<AccessRequest> request(UUID laptop) {
		return requests.stream().filter(r -> r.laptop().equals(laptop)).findFirst();
	}

	/**
	 * The table without the requests that waited longer than {@link #REQUEST_LIFETIME} (a request
	 * from the future, after a clock change, is treated as new).
	 *
	 * @param now game time
	 * @return the table (the same one if none expired)
	 */
	public ServiceAccess expire(long now) {
		List<AccessRequest> kept = requests.stream().filter(r -> now < r.asked() || now - r.asked() < REQUEST_LIFETIME).toList();
		return kept.size() == requests.size() ? this : new ServiceAccess(grants, kept);
	}

	/**
	 * Records a laptop's request for access (expired requests are removed first).
	 *
	 * @param laptop       its authenticated device UUID
	 * @param name         its name as the server knows it
	 * @param ownersLaptop whether it is the server owner's own laptop
	 * @param now          game time
	 * @return the table and what happened
	 */
	public Change<RequestResult> ask(UUID laptop, String name, boolean ownersLaptop, long now) {
		ServiceAccess t = expire(now);
		if (t.level(laptop, ownersLaptop) != AccessLevel.NONE) {
			return new Change<>(t, RequestResult.ALREADY_GRANTED);
		}
		if (t.request(laptop).isPresent()) {
			return new Change<>(t, RequestResult.ALREADY_PENDING);
		}
		if (t.requests.size() >= MAX_REQUESTS) {
			return new Change<>(t, RequestResult.FULL);
		}
		List<AccessRequest> r = new ArrayList<>(t.requests);
		r.add(new AccessRequest(laptop, name, now));
		return new Change<>(new ServiceAccess(t.grants, r), RequestResult.RECORDED);
	}

	/**
	 * Grants a waiting request.
	 *
	 * @param laptop the laptop that asked
	 * @param level  VIEW or CONTROL
	 * @return the new table, or empty if it is not waiting or {@link #MAX_GRANTS} are used
	 */
	public Optional<ServiceAccess> approve(UUID laptop, AccessLevel level) {
		Optional<AccessRequest> r = request(laptop);
		if (r.isEmpty() || grants.size() >= MAX_GRANTS || level == AccessLevel.NONE) {
			return Optional.empty();
		}
		List<Grant> g = new ArrayList<>(grants);
		g.add(new Grant(laptop, r.get().name(), level));
		return Optional.of(new ServiceAccess(g, requests.stream().filter(x -> !x.laptop().equals(laptop)).toList()));
	}

	/**
	 * Refuses a waiting request.
	 *
	 * @param laptop the laptop that asked
	 * @return the new table, or empty if it is not waiting
	 */
	public Optional<ServiceAccess> deny(UUID laptop) {
		if (request(laptop).isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(new ServiceAccess(grants, requests.stream().filter(x -> !x.laptop().equals(laptop)).toList()));
	}

	/**
	 * Changes a grant's level (M11.3: VIEW or CONTROL, the owner's choice).
	 *
	 * @param laptop the laptop
	 * @param level  VIEW or CONTROL
	 * @return the new table, or empty if it has no grant or the level is NONE
	 */
	public Optional<ServiceAccess> setLevel(UUID laptop, AccessLevel level) {
		if (grant(laptop).isEmpty() || level == AccessLevel.NONE) {
			return Optional.empty();
		}
		return Optional.of(new ServiceAccess(grants.stream().map(g -> g.laptop().equals(laptop) ? new Grant(laptop, g.name(), level) : g).toList(),
				requests));
	}

	/**
	 * Removes a grant: the laptop is refused from its next request on.
	 *
	 * @param laptop the laptop
	 * @return the new table, or empty if it has no grant
	 */
	public Optional<ServiceAccess> revoke(UUID laptop) {
		if (grant(laptop).isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(new ServiceAccess(grants.stream().filter(x -> !x.laptop().equals(laptop)).toList(), requests));
	}
}
