package dev.nextech.mod.platform.tick;

import dev.nextech.mod.NexTechLog;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Runs registered work in {@link TickPhase} order once per server tick. */
public final class ServerTickPipeline {
	private final Map<TickPhase, List<Consumer<MinecraftServer>>> phases = new EnumMap<>(TickPhase.class);

	/**
	 * Registers work for a phase. Work in one phase runs in registration order.
	 *
	 * @param phase the phase
	 * @param work  the work
	 */
	public void register(TickPhase phase, Consumer<MinecraftServer> work) {
		phases.computeIfAbsent(phase, p -> new ArrayList<>()).add(work);
	}

	/**
	 * Runs all phases. An exception in one task is logged and does not stop later phases.
	 *
	 * @param server the server
	 */
	public void run(MinecraftServer server) {
		for (TickPhase phase : TickPhase.values()) {
			List<Consumer<MinecraftServer>> work = phases.get(phase);
			if (work == null) {
				continue;
			}
			for (Consumer<MinecraftServer> task : work) {
				try {
					task.accept(server);
				} catch (RuntimeException e) {
					NexTechLog.MAIN.error("Tick phase {} failed", phase, e);
				}
			}
		}
	}
}
