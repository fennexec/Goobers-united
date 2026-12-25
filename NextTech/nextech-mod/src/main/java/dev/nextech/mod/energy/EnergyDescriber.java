package dev.nextech.mod.energy;

import dev.nextech.api.energy.EnergyConnector;
import dev.nextech.api.energy.EnergyConsumer;
import dev.nextech.api.energy.EnergyProducer;
import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.api.energy.EnergyUnits;
import dev.nextech.core.energy.BreakerSettings;
import dev.nextech.core.energy.DeviceEndpoints;
import dev.nextech.core.energy.NetworkReport;
import dev.nextech.core.energy.NodeKind;
import dev.nextech.core.energy.NodeStatus;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Read-only text views of the energy grid, shared by {@code /nextech energy} and in-world
 * inspection. Nothing here changes any state. Line prefixes ("kind:", "battery:", ...) are stable
 * because scripts/server-integration-test.sh parses them.
 */
public final class EnergyDescriber {
	private EnergyDescriber() {
	}

	/**
	 * Formats a rate or capacity.
	 *
	 * @param fePerTick the value
	 * @return e.g. {@code "256 FE/t"} or {@code "unlimited"}
	 */
	public static String rate(long fePerTick) {
		return fePerTick >= EnergyUnits.MAX_RATE ? "unlimited" : fePerTick + " FE/t";
	}

	/**
	 * Describes one node.
	 *
	 * @param world the energy world
	 * @param node  the node
	 * @return "label: value" lines
	 */
	public static List<String> node(EnergyWorld world, EnergyWorld.Node node) {
		List<String> lines = new ArrayList<>();
		NodeStatus status = world.status(node);
		int network = world.networkOf(node);
		lines.add("kind: " + node.kind() + (status.active() ? "" : " (not conducting)"));
		lines.add("network: " + (network < 0 ? "none" : "#" + network));
		StringBuilder links = new StringBuilder("connections:");
		int count = 0;
		for (Direction d : Direction.values()) {
			Optional<EnergyWorld.Node> other = node.link(d);
			if (other.isPresent()) {
				links.append(' ').append(d.getSerializedName()).append('=').append(other.get().kind().name().toLowerCase(java.util.Locale.ROOT));
				count++;
			}
		}
		lines.add(count == 0 ? "connections: none" : links.toString());
		node.connector().ifPresent(c -> lines.add("transfer limit: " + rate(c.transferCapacity())
				+ (c.lossPpm() > 0 ? ", loss " + c.lossPpm() + " ppm" : "") + ", channel " + c.channel()));
		if (node.kind() == NodeKind.SWITCH) {
			lines.add("switch: " + (status.active() ? "closed" : "open"));
		}
		if (node.kind() == NodeKind.BREAKER) {
			BreakerState state = world.breakerState(node);
			BreakerSettings settings = world.breakerSettings(node);
			BreakerConfig config = state.settings();
			lines.add("breaker: " + (state.tripped()
					? "TRIPPED (" + state.reason().getSerializedName() + ", at tick " + state.trippedAt()
					+ (state.reason() == BreakerState.Reason.OVERLOAD ? ", load " + state.load() + " FE/t" : "") + ")"
					: "closed"));
			lines.add("breaker load last tick: " + (state.tripped() ? "none (open)"
					: status.load() < 0 ? "not measured (certainly below every limit)" : status.load() + " FE/t"));
			lines.add("breaker trips at: >= " + settings.tripThreshold() + " FE/t for " + settings.tripTicks() + " consecutive ticks"
					+ (settings.autoTrip() ? "" : " (automatic trip disabled)") + (state.config().isEmpty() ? " (server default)" : ""));
			lines.add("breaker reset: " + (config.autoReset() ? "automatic after " + config.delay() + " ticks, up to " + config.retries() + " attempts"
					: "manual") + (state.lockedOut() ? "; LOCKED OUT after " + state.attempts() + " attempts: reset by hand"
					: state.resetAt() >= 0 ? "; next attempt at tick " + state.resetAt() + " (" + state.attempts() + " used)" : ""));
		}
		Optional<String> group = BankDescriber.line(world, node.id());
		boolean banked = world.bank(node.id()).isPresent();
		node.endpoints().ifPresent(e -> describeEndpoints(lines, e, status, banked));
		group.ifPresent(lines::add);
		if (node.host() instanceof dev.nextech.mod.content.energy.GeneratorBlockEntity g && g.size() > 1) {
			lines.add("part of a " + dev.nextech.mod.content.energy.GeneratorBlockEntity.name(g.size()).toLowerCase(java.util.Locale.ROOT) + ": max "
					+ rate(g.maxOutput()) + (g.started() ? "" : ", not started"));
		}
		dev.nextech.mod.NexTechRuntime.devices().flatMap(d -> d.states().claims().reclaimedInto(node.id()))
				.ifPresent(c -> lines.add("charge reclaimed into claim " + c + " by an operator"));
		return lines;
	}

	private static void describeEndpoints(List<String> lines, DeviceEndpoints e, NodeStatus status, boolean banked) {
		EnergyProducer p = e.producer();
		EnergyConsumer c = e.consumer();
		EnergyStorage s = e.storage();
		if (p != null) {
			lines.add("producer: max " + rate(p.maxProduction()) + ", produced last tick " + status.produced() + " FE");
		}
		if (c != null) {
			lines.add("consumer: max " + rate(c.maxConsumption()) + ", priority " + c.priority()
					+ ", received last tick " + status.received() + "/" + status.requested() + " FE");
		}
		if (s != null) {
			lines.add("battery: " + s.stored() + " / " + s.capacity() + " FE" + (banked ? " (this cell)" : ""));
			// a bank is one grid node: its exchange is the bank's, not this cell's
			lines.add("battery exchange last tick: " + (status.storageNet() >= 0 ? "+" : "") + status.storageNet() + " FE" + (banked ? " (whole bank)" : ""));
		}
	}

	/**
	 * Describes one network: membership and last-tick accounting.
	 *
	 * @param world     the energy world
	 * @param networkId the network
	 * @return lines
	 */
	public static List<String> network(EnergyWorld world, int networkId) {
		List<String> lines = new ArrayList<>();
		List<EnergyWorld.Node> members = world.members(networkId);
		int connectors = 0;
		int switches = 0;
		int breakers = 0;
		int producers = 0;
		int consumers = 0;
		int storages = 0;
		long stored = 0;
		long capacity = 0;
		long smallest = Long.MAX_VALUE;
		for (EnergyWorld.Node n : members) {
			switch (n.kind()) {
				case CONNECTOR -> connectors++;
				case SWITCH -> switches++;
				case BREAKER -> breakers++;
				case DEVICE -> { }
			}
			Optional<EnergyConnector> c = n.connector();
			if (c.isPresent()) {
				smallest = Math.min(smallest, c.get().transferCapacity());
			}
			if (n.endpoints().isPresent()) {
				DeviceEndpoints e = n.endpoints().get();
				producers += e.producer() != null ? 1 : 0;
				consumers += e.consumer() != null ? 1 : 0;
				if (e.storage() != null) {
					storages++;
					stored += e.storage().stored();
					capacity += e.storage().capacity();
				}
			}
		}
		lines.add("network #" + networkId + ": " + members.size() + " nodes (" + connectors + " connectors, " + switches + " switches, "
				+ breakers + " breakers, " + producers + " producers, " + consumers + " consumers, " + storages + " storages)");
		lines.add("smallest connector limit: " + (smallest == Long.MAX_VALUE ? "none" : rate(smallest)));
		if (storages > 0) {
			lines.add("stored: " + stored + " / " + capacity + " FE");
		}
		Optional<NetworkReport> report = world.networkReport(networkId);
		if (report.isEmpty()) {
			lines.add("solver: idle (no endpoints, or the network was formed after the last tick)");
			return lines;
		}
		lines.addAll(accounting(report.get()));
		return lines;
	}

	/**
	 * Formats a network report.
	 *
	 * @param r the report
	 * @return lines
	 */
	public static List<String> accounting(NetworkReport r) {
		List<String> lines = new ArrayList<>();
		lines.add("solver: " + solverPath(r) + (r.degraded() ? " (DEGRADED: limits and conservation hold, priorities approximate)" : ""));
		lines.add("offered " + r.offered() + ", produced " + r.produced() + ", requested " + r.requested() + ", consumed " + r.consumed()
				+ ", unmet " + r.unmet() + " FE");
		lines.add("storage in " + r.storageIn() + ", storage out " + r.storageOut() + ", losses " + r.losses() + " FE; balanced: "
				+ (r.balanced() ? "yes" : "NO"));
		return lines;
	}

	/**
	 * Names the solver path a network report came from.
	 *
	 * @param r the report
	 * @return pool, reused, routed, constrained or degraded
	 */
	public static String solverPath(NetworkReport r) {
		if (r.degraded()) {
			return "degraded";
		}
		if (r.reused()) {
			return "reused";
		}
		if (r.constrained()) {
			return "constrained";
		}
		return r.routed() ? "routed" : "pool";
	}
}
