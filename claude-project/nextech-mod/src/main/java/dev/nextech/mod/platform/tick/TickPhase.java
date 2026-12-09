package dev.nextech.mod.platform.tick;

/**
 * Fixed order of NexTech's server tick work (ARCHITECTURE.md §11.2). Phases run once per server
 * tick, after vanilla's tick, in declaration order. Phases without registered work are skipped.
 */
public enum TickPhase {
	/** Device identity: pending hosts, chunk validation, liveness sweep. Implemented (M1). */
	LIFECYCLE,
	/** Energy topology: dirty devices join, leave or reconnect; switch and breaker states applied (M3). */
	TOPOLOGY,
	/** One energy engine tick, then automatic breaker trips persisted (M3). */
	POWER,
	/** Device network: lifecycle changes, message delivery, then network events (M4.5). */
	NETWORK,
	/** Automation rules. Reserved for M7+. */
	AUTOMATION,
	/** Client-visible energy block-state mirrors (M3). Device identity syncs through block-entity updates directly. */
	SYNC
}
