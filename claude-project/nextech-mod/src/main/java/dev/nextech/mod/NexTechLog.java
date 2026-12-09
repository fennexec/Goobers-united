package dev.nextech.mod;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Shared loggers. Use {@link #DEVICES} for identity and lifecycle messages. */
public final class NexTechLog {
	/** General mod messages. */
	public static final Logger MAIN = LoggerFactory.getLogger("NexTech");
	/** Device identity, lifecycle and registry messages. */
	public static final Logger DEVICES = LoggerFactory.getLogger("NexTech/Devices");
	/** Persistence, migration and quarantine messages. */
	public static final Logger DATA = LoggerFactory.getLogger("NexTech/Data");
	/** Energy grid integration messages. */
	public static final Logger ENERGY = LoggerFactory.getLogger("NexTech/Energy");

	private NexTechLog() {
	}
}
