package dev.nextech.mod.laptop;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.core.energy.NetworkReport;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.CableTier;
import dev.nextech.mod.content.energy.CircuitBreakerBlock;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.PowerSwitchBlockEntity;
import dev.nextech.mod.content.energy.SolarPanelBlockEntity;
import dev.nextech.mod.content.network.NetworkBlockEntity;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.energy.EnergyWorld;

import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.content.energy.EnergyDiagnostics;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * A snapshot of the laptop owner's energy devices around the laptop ({@link Site}), taken from the
 * energy world's last tick: each loaded device's node status and the reports of the grid networks
 * they are in. Nothing is counted twice or estimated, and nothing is loaded: a device in an unloaded
 * chunk is listed as unloaded and counted in no total.
 */
public final class EnergySurvey {
	/** What a device is, for the energy view. */
	public enum Kind {
		GENERATOR, SOLAR, BATTERY, SWITCH, BREAKER, NETWORK, LAPTOP, CONSUMER, CABLE, OTHER
	}

	/**
	 * One device.
	 *
	 * @param info      its record
	 * @param kind      what it is
	 * @param loaded    loaded and live (only then is anything else known)
	 * @param status    its grid node status last tick, if it is in the grid
	 * @param network   the grid network it is in, or -1
	 * @param host      the live host (loaded only)
	 */
	public record Entry(DeviceInfo info, Kind kind, boolean loaded, Optional<NodeStatus> status, int network, Optional<DeviceHostBlockEntity> host) {
		/** @return FE/t produced last tick */
		public long produced() {
			return status.map(NodeStatus::produced).orElse(0L);
		}

		/** @return FE/t received last tick */
		public long received() {
			return status.map(NodeStatus::received).orElse(0L);
		}

		/** @return FE/t requested last tick */
		public long requested() {
			return status.map(NodeStatus::requested).orElse(0L);
		}

		/** @return net storage flow last tick, FE/t (positive: charging) */
		public long storageNet() {
			return status.map(NodeStatus::storageNet).orElse(0L);
		}

		/** @return the stored energy and capacity of a battery, if loaded */
		public Optional<EnergyStorage> storage() {
			return host.flatMap(h -> h.capabilities().get(NexTechCapabilities.ENERGY_STORAGE));
		}
	}

	/**
	 * A problem the simulation shows.
	 *
	 * @param entry  the device, or empty for a whole network
	 * @param text   what is wrong
	 */
	public record Problem(Optional<Entry> entry, String text) {
	}

	private final List<Entry> entries;
	private final Map<Integer, NetworkReport> networks;
	private final List<Problem> problems;
	private final dev.nextech.mod.device.OwnerKey owner;
	private final Map<DeviceId, EnergyWorld.Node> nodes;
	/** Connectivity, walked once per grid network (and once per open switch or tripped breaker) when first asked. */
	private final Map<Integer, EnergyDiagnostics.Trace> traces = new HashMap<>();
	private final Map<DeviceId, EnergyDiagnostics.Trace> loose = new HashMap<>();

	private EnergySurvey(List<Entry> entries, Map<Integer, NetworkReport> networks, dev.nextech.mod.device.OwnerKey owner, Map<DeviceId, EnergyWorld.Node> nodes) {
		this.entries = entries;
		this.networks = networks;
		this.owner = owner;
		this.nodes = nodes;
		this.problems = diagnose(entries, networks);
	}

	/**
	 * Surveys the site of a laptop (or of a server, M11).
	 *
	 * @param laptop the laptop or server
	 * @return the survey
	 */
	public static EnergySurvey of(DeviceHostBlockEntity laptop) {
		Optional<EnergyWorld> energy = NexTechRuntime.energy();
		List<Entry> entries = new ArrayList<>();
		Map<Integer, NetworkReport> networks = new TreeMap<>();
		Map<DeviceId, EnergyWorld.Node> nodes = new HashMap<>();
		for (DeviceInfo info : Site.devices(laptop)) {
			Optional<DeviceHostBlockEntity> host = info.status() == DeviceStatus.ACTIVE
					? NexTechRuntime.devices().flatMap(d -> d.liveHost(info.id())) : Optional.empty();
			Kind kind = kind(info, host);
			if (kind == Kind.OTHER) {
				continue; // no energy role (terminals are NETWORK: they draw power)
			}
			Optional<EnergyWorld.Node> node = host.isPresent() ? energy.flatMap(w -> w.node(info.id())) : Optional.empty();
			node.ifPresent(n -> nodes.put(info.id(), n));
			Optional<NodeStatus> status = node.flatMap(n -> energy.map(w -> w.status(n)));
			int network = node.map(n -> energy.map(w -> w.networkOf(n)).orElse(-1)).orElse(-1);
			if (network >= 0) {
				energy.flatMap(w -> w.networkReport(network)).ifPresent(r -> networks.put(network, r));
			}
			entries.add(new Entry(info, kind, host.isPresent(), status, network, host));
		}
		return new EnergySurvey(entries, networks, Site.ownerKey(laptop), nodes);
	}

	// ------------------------------------------------------------------ connectivity

	/**
	 * How a loaded device is connected (walked once per grid network, from the energy world's links).
	 *
	 * @param e the device
	 * @return the walk, empty if it is not loaded or not in the grid
	 */
	public Optional<EnergyDiagnostics.Trace> trace(Entry e) {
		return trace(e, true);
	}

	/**
	 * As {@link #trace(Entry)}.
	 *
	 * @param ownPath whether the path to the source must be this device's own, which costs a walk per device; the cause and
	 *                everything else about the walk are the network's
	 */
	private Optional<EnergyDiagnostics.Trace> trace(Entry e, boolean ownPath) {
		EnergyWorld.Node node = nodes.get(e.info().id());
		Optional<EnergyWorld> world = NexTechRuntime.energy();
		if (node == null || world.isEmpty()) {
			return Optional.empty();
		}
		if (e.network() < 0 || world.get().networkOf(node) != e.network()) {
			return Optional.of(loose.computeIfAbsent(e.info().id(), k -> EnergyDiagnostics.trace(world.get(), node)));
		}
		EnergyDiagnostics.Trace t = traces.computeIfAbsent(e.network(), k -> EnergyDiagnostics.trace(world.get(), node));
		// the network's walk serves every member, but the path to the source is the start's own
		return Optional.of(!ownPath || t.start() == node ? t : withStart(world.get(), t, node));
	}

	private EnergyDiagnostics.Trace withStart(EnergyWorld world, EnergyDiagnostics.Trace network, EnergyWorld.Node node) {
		if (!network.supplied()) {
			return network; // no source on this side: no path to give, the cause is the network's
		}
		return loose.computeIfAbsent(node.id(), k -> EnergyDiagnostics.trace(world, node)); // its own path to the source
	}

	/**
	 * Whether a device may be named and placed for this laptop: the laptop owner's (or, for a laptop
	 * without owner, one without owner), as {@link Site} lists them.
	 *
	 * @param id the device
	 * @return whether it may be shown
	 */
	public boolean visible(DeviceId id) {
		return NexTechRuntime.devices().flatMap(d -> d.find(id)).map(owner::matches).orElse(false);
	}

	/**
	 * A node as the player may see it: "Generator 1 -60 4", or "another player's generator".
	 *
	 * @param node the node
	 * @return the label
	 */
	public String label(EnergyWorld.Node node) {
		Optional<DeviceInfo> info = NexTechRuntime.devices().flatMap(d -> d.find(node.id()));
		if (info.isEmpty()) {
			return "a device";
		}
		String name = PowerMonitorApp.name(info.get());
		return visible(node.id()) ? name + " " + Site.where(info.get().location()) : "another player's " + name.toLowerCase(java.util.Locale.ROOT);
	}

	/**
	 * Why a device on this walk's side has no power, or "" if it has a source with power to spare.
	 *
	 * @param t the walk
	 * @return the cause, from the topology and the network's last report
	 */
	public String cause(EnergyDiagnostics.Trace t) {
		Optional<EnergyWorld> world = NexTechRuntime.energy();
		if (t.supplied()) {
			Optional<NetworkReport> r = world.flatMap(w -> w.networkReport(t.network()));
			if (r.isPresent() && r.get().offered() == 0) {
				return "its grid's sources give nothing now";
			}
			if (r.isPresent() && r.get().unmet() > 0 && r.get().offered() <= r.get().produced()) {
				return "its grid's supply is all used (not enough generation)";
			}
			return "";
		}
		if (t.cutBy().isPresent()) {
			EnergyWorld.Node by = t.cutBy().get();
			return "cut off from " + label(t.beyond().orElseThrow()) + " by the " + (by.kind() == dev.nextech.core.energy.NodeKind.BREAKER
					? "tripped " : "open ") + label(by);
		}
		if (t.edge().isPresent()) {
			// something unloaded touches its side: what is there is not known, so it is not called disconnected
			BlockPos p = t.edge().get();
			return "no power source in the loaded part of its grid (it reaches an unloaded area at " + p.getX() + " " + p.getY() + " " + p.getZ() + ")";
		}
		if (t.links() == 0 && t.start().kind() == dev.nextech.core.energy.NodeKind.DEVICE) {
			return "nothing is connected to it";
		}
		return "no power source is connected to its grid";
	}

	/** @return cable runs of the laptop owner's that connect no device (one walk each, the start a cable of the run) */
	public List<EnergyDiagnostics.Trace> isolatedRuns() {
		List<EnergyDiagnostics.Trace> out = new ArrayList<>();
		java.util.Set<Integer> seen = new java.util.HashSet<>();
		for (Entry e : entries) {
			if (e.kind() == Kind.CABLE && e.network() >= 0 && seen.add(e.network())) {
				trace(e).filter(t -> !t.hasDevices()).ifPresent(out::add);
			}
		}
		return out;
	}

	private static Kind kind(DeviceInfo info, Optional<DeviceHostBlockEntity> host) {
		String path = info.typeId().path();
		for (CableTier tier : List.of(CableTier.COPPER, CableTier.REINFORCED)) {
			if (tier.deviceType().id().equals(info.typeId())) {
				return Kind.CABLE;
			}
		}
		return switch (path) {
			case "generator" -> Kind.GENERATOR;
			case "solar_panel" -> Kind.SOLAR;
			case "battery" -> Kind.BATTERY;
			case "power_switch" -> Kind.SWITCH;
			case "circuit_breaker" -> Kind.BREAKER;
			case "router", "network_switch", "access_point", "terminal", "server" -> Kind.NETWORK;
			case "laptop" -> Kind.LAPTOP;
			case "electric_lamp" -> Kind.CONSUMER;
			default -> host.map(h -> h.capabilities().get(NexTechCapabilities.ENERGY_CONSUMER).isPresent() ? Kind.CONSUMER : Kind.OTHER)
					.orElse(Kind.OTHER);
		};
	}

	/** ": <cause>" for a device without enough power, from its grid's walk, or "". */
	private String because(Entry e) {
		String c = trace(e, false).map(this::cause).orElse("");
		return c.isEmpty() ? "" : ": " + c;
	}

	private List<Problem> diagnose(List<Entry> entries, Map<Integer, NetworkReport> networks) {
		List<Problem> out = new ArrayList<>();
		Map<Integer, Long> unmetByNetwork = new HashMap<>();
		for (Entry e : entries) {
			if (needs(e)) {
				unmetByNetwork.merge(e.network(), e.requested() - e.received(), Long::sum);
			}
		}
		for (NetworkReport r : networks.values()) {
			// unmet demand of real consumers: a laptop that would like to charge runs on its own battery, so it is not short
			long unmet = unmetByNetwork.getOrDefault(r.networkId(), 0L);
			if (unmet > 0 && r.offered() <= r.produced()) {
				out.add(new Problem(Optional.empty(), "Grid #" + r.networkId() + " is short by " + unmet + " FE/t (all its supply is used"
						+ (r.offered() == 0 ? "; it has none" : "") + ")"));
			}
		}
		for (Entry e : entries) {
			if (!e.loaded()) {
				continue;
			}
			DeviceHostBlockEntity h = e.host().orElseThrow();
			if (h instanceof GeneratorBlockEntity g) {
				if (!g.isEnabled()) {
					// disabled by redstone: it follows redstone and its input now says off
					boolean redstone = h.getBlockState().hasProperty(dev.nextech.mod.content.energy.RedstoneControl.PROPERTY)
							&& h.getBlockState().getValue(dev.nextech.mod.content.energy.RedstoneControl.PROPERTY) != dev.nextech.mod.content.energy.RedstoneControl.IGNORE
							&& !h.getBlockState().getValue(dev.nextech.mod.content.energy.RedstoneControl.PROPERTY)
									.wants(h.getBlockState().getValue(dev.nextech.mod.content.energy.GeneratorBlock.POWERED));
					out.add(new Problem(Optional.of(e), "disabled" + (redstone ? " by a redstone signal" : "") + " (keeps " + PowerMonitorApp.fe(g.fuel())
							+ " of fuel)"));
				} else if (g.fuel() == 0) {
					out.add(new Problem(Optional.of(e), "out of fuel"));
				} else if (!g.started()) {
					out.add(new Problem(Optional.of(e), g.waiting() ? "not loaded completely" : "not started (start it on its screen)"));
				}
			} else if (h instanceof NetworkBlockEntity n && n.kind().consumption() > 0 && !n.hasPower()) {
				out.add(new Problem(Optional.of(e), "no power: offline on the network (needs " + n.kind().consumption() + " FE/t)" + because(e)));
			} else if (e.kind() == Kind.BREAKER && h.getBlockState().hasProperty(CircuitBreakerBlock.TRIPPED)
					&& h.getBlockState().getValue(CircuitBreakerBlock.TRIPPED)) {
				out.add(new Problem(Optional.of(e), "tripped: it carries nothing until reset"));
			} else if (e.kind() == Kind.SWITCH && h instanceof PowerSwitchBlockEntity sw && !sw.switchClosed()) {
				out.add(new Problem(Optional.of(e), "open: it carries nothing"));
			} else if ((e.kind() == Kind.CONSUMER) && e.requested() > e.received()) {
				out.add(new Problem(Optional.of(e), "gets " + e.received() + " of " + e.requested() + " FE/t" + because(e)));
			}
		}
		return out;
	}

	/** @return every device, nearest first */
	public List<Entry> entries() {
		return entries;
	}

	/** @return the grid networks the loaded devices are in, by id */
	public Map<Integer, NetworkReport> networks() {
		return networks;
	}

	/** @return the problems */
	public List<Problem> problems() {
		return problems;
	}

	/** @return FE/t produced last tick by the loaded devices */
	public long production() {
		return entries.stream().mapToLong(Entry::produced).sum();
	}

	/** @return FE/t received last tick by the loaded consumers (batteries' charging is storage, not use) */
	public long consumption() {
		return entries.stream().filter(e -> e.kind() != Kind.BATTERY).mapToLong(Entry::received).sum();
	}

	/**
	 * FE/t the loaded consumers need: what they requested last tick, except laptops, which count what
	 * they got (a laptop that would like to charge runs on its own battery: not a shortage).
	 *
	 * @return the demand
	 */
	public long demand() {
		return entries.stream().filter(e -> e.kind() != Kind.BATTERY).mapToLong(e -> needs(e) ? e.requested() : e.received()).sum();
	}

	/** Whether its whole request is a need (not a battery's or a laptop's charging). */
	private static boolean needs(Entry e) {
		return e.kind() != Kind.BATTERY && e.kind() != Kind.LAPTOP && e.kind() != Kind.CABLE;
	}

	/** @return FE stored in the loaded batteries */
	public long stored() {
		return entries.stream().filter(e -> e.kind() == Kind.BATTERY).flatMap(e -> e.storage().stream()).mapToLong(EnergyStorage::stored).sum();
	}

	/** @return FE the loaded batteries can hold */
	public long capacity() {
		return entries.stream().filter(e -> e.kind() == Kind.BATTERY).flatMap(e -> e.storage().stream()).mapToLong(EnergyStorage::capacity).sum();
	}

	/** @return net FE/t into the loaded batteries (negative: they discharge) */
	public long storageFlow() {
		// a bank's cells share one grid node and its exchange: counted once
		java.util.Set<Long> seen = new java.util.HashSet<>();
		return entries.stream().filter(e -> e.kind() == Kind.BATTERY && e.status().isPresent() && seen.add(e.status().get().nodeId()))
				.mapToLong(Entry::storageNet).sum();
	}

	/** @return devices loaded and in the grid */
	public long online() {
		return entries.stream().filter(e -> e.loaded() && e.status().isPresent() && e.kind() != Kind.CABLE).count();
	}

	/** @return devices loaded but not in the grid (none normally: every energy device is a node) */
	public long notInGrid() {
		return entries.stream().filter(e -> e.loaded() && e.status().isEmpty() && e.kind() != Kind.CABLE).count();
	}

	/** @return devices in unloaded chunks (nothing is known about them now) */
	public long unloaded() {
		return entries.stream().filter(e -> !e.loaded() && e.info().status() == DeviceStatus.DORMANT && e.kind() != Kind.CABLE).count();
	}

	/** @return whether every loaded consumer got all it asked for and no network device lacks power */
	public boolean adequate() {
		return demand() <= consumption() && problems.stream().noneMatch(p -> p.text().startsWith("no power"));
	}
}
