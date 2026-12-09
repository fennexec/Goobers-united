package dev.nextech.api.network;

/** Limits and defaults of the simulated network (docs/NETWORK_SYSTEM.md). */
public final class NetworkLimits {
	/** Shortest prefix a router subnet may have: a /16 holds 65 534 hosts. */
	public static final int MIN_ROUTER_PREFIX = 16;
	/** Longest prefix a router subnet may have: a /30 holds the router and one device. */
	public static final int MAX_ROUTER_PREFIX = 30;
	/** Prefix length of automatically allocated router subnets. */
	public static final int DEFAULT_ROUTER_PREFIX = 24;
	/** Number of LAN groups a router may have (numbered 0 to 63). */
	public static final int MAX_LAN_GROUPS = 64;
	/** Largest number of interfaces one device may declare. */
	public static final int MAX_INTERFACES = 64;
	/** Largest number of clients associated with one access-point interface. */
	public static final int MAX_ACCESS_POINT_CLIENTS = 256;
	/** Longest route, counted in routers. */
	public static final int MAX_ROUTER_HOPS = 32;
	/** Default number of cached routes (least recently used are evicted). */
	public static final int DEFAULT_ROUTE_CACHE_ENTRIES = 16_384;
	/** Largest payload any engine accepts, in bytes. */
	public static final int MAX_PAYLOAD_BYTES = 65_536;
	/** Upper bound for an engine's message queue. */
	public static final int MAX_QUEUED_MESSAGES = 1 << 20;
	/** Upper bound for message expiry: one hour of ticks. */
	public static final int MAX_EXPIRY_TICKS = 72_000;
	/** Largest number of channels one device may listen on. */
	public static final int MAX_HANDLERS_PER_DEVICE = 64;
	/** Largest number of rules in one device's access list. */
	public static final int MAX_ACCESS_RULES = 64;
	/** Largest number of global access policies. */
	public static final int MAX_ACCESS_POLICIES = 64;
	/** Largest number of faults listed in one tick report; further ones are only counted. */
	public static final int MAX_FAULTS_PER_REPORT = 64;
	/** Largest number of network devices one engine accepts. */
	public static final int MAX_DEVICES = 1 << 20;

	private NetworkLimits() {
	}
}
