package dev.nextech.mod.service;

import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.core.service.StatusReport;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.CableTier;
import dev.nextech.mod.content.energy.CircuitBreakerBlock;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.PresenceSensorBlockEntity;
import dev.nextech.mod.content.network.NetworkBlockEntity;
import dev.nextech.mod.content.network.ServerBlockEntity;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.EnergyApp;
import dev.nextech.mod.laptop.EnergySurvey;
import dev.nextech.mod.laptop.PowerMonitorApp;
import dev.nextech.mod.laptop.Site;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Builds a server's Status report (M11) from what the server can see: its owner's devices within
 * {@link Site#RADIUS} blocks of it (the device registry's records, nothing loaded) and the energy
 * world's last tick for the loaded ones ({@link EnergySurvey}, the Energy app's own survey). The
 * device states are worded as in the Energy app. Counts come only from records the registry keeps:
 * a device in an unloaded chunk is counted as unloaded and nothing else is claimed about it.
 */
public final class ServerStatus {
	private ServerStatus() {
	}

	/** The devices of the server's site by what the registry can tell about them. */
	record Counts(int available, int offline, int unloaded, int missing) {
	}

	/**
	 * Counts the site's devices (cables are not devices here).
	 *
	 * @param server the server
	 * @return the counts
	 */
	static Counts count(ServerBlockEntity server) {
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		int available = 0;
		int offline = 0;
		int unloaded = 0;
		int missing = 0;
		if (devices.isEmpty()) {
			return new Counts(0, 0, 0, 0);
		}
		for (DeviceInfo info : Site.devices(server)) {
			if (isCable(info)) {
				continue;
			}
			if (info.status() == DeviceStatus.DORMANT) {
				unloaded++;
				continue;
			}
			Optional<DeviceHostBlockEntity> host = info.status() == DeviceStatus.ACTIVE ? devices.get().liveHost(info.id()) : Optional.empty();
			if (host.isEmpty()) {
				missing++; // orphaned, or active without a block (it is being replaced)
				continue;
			}
			available++;
			if (host.get() instanceof NetworkBlockEntity n && !n.hasPower()) {
				offline++;
			}
		}
		return new Counts(available, offline, unloaded, missing);
	}

	private static boolean isCable(DeviceInfo info) {
		for (CableTier tier : List.of(CableTier.COPPER, CableTier.REINFORCED)) {
			if (tier.deviceType().id().equals(info.typeId())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Takes the report now. It costs one pass over the device registry and one energy survey, so the
	 * server keeps it for a while ({@link ServerBlockEntity#SNAPSHOT_TICKS}).
	 *
	 * @param server the server
	 * @param tick   game time
	 * @return the report
	 */
	public static StatusReport build(ServerBlockEntity server, long tick) {
		EnergySurvey s = EnergySurvey.of(server);
		Counts c = count(server);
		List<StatusReport.Field> summary = new ArrayList<>();
		summary.add(new StatusReport.Field("Server", server.displayName(), StatusReport.Tone.ACCENT));
		summary.add(new StatusReport.Field("Power", s.adequate() ? "adequately powered" : "UNDERPOWERED", s.adequate()
				? StatusReport.Tone.GOOD : StatusReport.Tone.BAD));
		summary.add(new StatusReport.Field("Production", s.production() + " FE/t", s.production() > 0 ? StatusReport.Tone.GOOD : StatusReport.Tone.WARN));
		summary.add(new StatusReport.Field("Use", s.consumption() + " FE/t" + (s.demand() > s.consumption() ? " of " + s.demand() + " wanted" : ""),
				s.demand() > s.consumption() ? StatusReport.Tone.BAD : StatusReport.Tone.TEXT));
		summary.add(new StatusReport.Field("Stored", s.capacity() > 0 ? PowerMonitorApp.fe(s.stored()) + " of " + PowerMonitorApp.fe(s.capacity())
				+ String.format(Locale.ROOT, " (%d%%)", s.stored() * 100 / s.capacity()) : "no batteries loaded",
				s.capacity() > 0 ? StatusReport.Tone.ACCENT : StatusReport.Tone.DIM));
		summary.add(new StatusReport.Field("Devices", c.available() + " available" + (c.offline() > 0 ? ", " + c.offline() + " offline (no power)" : ""),
				c.offline() > 0 ? StatusReport.Tone.WARN : StatusReport.Tone.TEXT));
		if (c.unloaded() > 0) {
			summary.add(new StatusReport.Field("Unloaded", c.unloaded() + " (not checked)", StatusReport.Tone.DIM));
		}
		if (c.missing() > 0) {
			summary.add(new StatusReport.Field("Missing", Integer.toString(c.missing()), StatusReport.Tone.WARN));
		}
		batteries(s).ifPresent(summary::add);
		generators(s).ifPresent(summary::add);
		breakers(s).ifPresent(summary::add);
		presence(s).ifPresent(summary::add);
		List<String> problems = new ArrayList<>();
		for (EnergySurvey.Problem p : s.problems()) {
			problems.add(p.entry().map(e -> PowerMonitorApp.name(e.info()) + " " + Site.where(e.info().location()) + ": ").orElse("") + p.text());
		}
		List<StatusReport.DeviceLine> lines = new ArrayList<>();
		for (EnergySurvey.Entry e : s.entries()) {
			if (e.kind() == EnergySurvey.Kind.CABLE) {
				continue;
			}
			EnergyApp.State st = state(server, e);
			lines.add(new StatusReport.DeviceLine(PowerMonitorApp.name(e.info()), Site.where(e.info().location()), st.text(), tone(st.tone())));
		}
		return StatusReport.of(tick, summary, problems, lines);
	}

	/** "2 loaded, 45% (1 charging)": the loaded batteries' charge, from the same survey. */
	private static Optional<StatusReport.Field> batteries(EnergySurvey s) {
		long count = s.entries().stream().filter(e -> e.kind() == EnergySurvey.Kind.BATTERY).count();
		if (count == 0) {
			return Optional.empty();
		}
		long loaded = s.entries().stream().filter(e -> e.kind() == EnergySurvey.Kind.BATTERY && e.loaded()).count();
		long charging = s.entries().stream().filter(e -> e.kind() == EnergySurvey.Kind.BATTERY && e.storageNet() > 0).count();
		long draining = s.entries().stream().filter(e -> e.kind() == EnergySurvey.Kind.BATTERY && e.storageNet() < 0).count();
		String charge = s.capacity() > 0 ? String.format(Locale.ROOT, ", %d%% full", s.stored() * 100 / s.capacity()) : "";
		String flow = charging > 0 ? ", " + charging + " charging" : draining > 0 ? ", " + draining + " discharging" : "";
		return Optional.of(new StatusReport.Field("Batteries", loaded + " of " + count + " loaded" + charge + flow,
				draining > 0 ? StatusReport.Tone.WARN : StatusReport.Tone.TEXT));
	}

	/** "2 running, 1 out of fuel": the loaded generators (solar panels count as running while they make power). */
	private static Optional<StatusReport.Field> generators(EnergySurvey s) {
		int running = 0;
		int idle = 0;
		int noFuel = 0;
		int disabled = 0;
		int stopped = 0;
		int total = 0;
		for (EnergySurvey.Entry e : s.entries()) {
			if (e.kind() != EnergySurvey.Kind.GENERATOR && e.kind() != EnergySurvey.Kind.SOLAR) {
				continue;
			}
			total++;
			if (e.host().orElse(null) instanceof GeneratorBlockEntity g) {
				if (!g.isEnabled()) {
					disabled++;
				} else if (g.fuel() == 0) {
					noFuel++;
				} else if (!g.started()) {
					stopped++;
				} else if (e.produced() > 0) {
					running++;
				} else {
					idle++;
				}
			} else if (e.loaded()) {
				if (e.produced() > 0) {
					running++;
				} else {
					idle++;
				}
			}
		}
		if (total == 0) {
			return Optional.empty();
		}
		StringBuilder t = new StringBuilder(running + " producing");
		if (idle > 0) {
			t.append(", ").append(idle).append(" idle");
		}
		if (noFuel > 0) {
			t.append(", ").append(noFuel).append(" out of fuel");
		}
		if (stopped > 0) {
			t.append(", ").append(stopped).append(" not started");
		}
		if (disabled > 0) {
			t.append(", ").append(disabled).append(" disabled");
		}
		return Optional.of(new StatusReport.Field("Generators", t.toString(), noFuel + stopped + disabled > 0 ? StatusReport.Tone.WARN : StatusReport.Tone.TEXT));
	}

	/** "1 of 2 tripped": the loaded circuit breakers. */
	private static Optional<StatusReport.Field> breakers(EnergySurvey s) {
		int total = 0;
		int tripped = 0;
		for (EnergySurvey.Entry e : s.entries()) {
			if (e.kind() != EnergySurvey.Kind.BREAKER || !e.loaded()) {
				continue;
			}
			total++;
			net.minecraft.world.level.block.state.BlockState state = e.host().orElseThrow().getBlockState();
			if (state.hasProperty(CircuitBreakerBlock.TRIPPED) && state.getValue(CircuitBreakerBlock.TRIPPED)) {
				tripped++;
			}
		}
		if (total == 0) {
			return Optional.empty();
		}
		return Optional.of(new StatusReport.Field("Breakers", tripped == 0 ? "all " + total + " closed" : tripped + " of " + total + " TRIPPED",
				tripped > 0 ? StatusReport.Tone.BAD : StatusReport.Tone.GOOD));
	}

	/** "someone near 1 of 2 sensors": how many, never who (as the Devices app). */
	private static Optional<StatusReport.Field> presence(EnergySurvey s) {
		int sensors = 0;
		int on = 0;
		int present = 0;
		for (EnergySurvey.Entry e : s.entries()) {
			if (e.host().orElse(null) instanceof PresenceSensorBlockEntity p) {
				sensors++;
				if (p.powered()) {
					on++;
					if (p.present()) {
						present++;
					}
				}
			}
		}
		if (sensors == 0) {
			return Optional.empty();
		}
		String text = present > 0 ? "someone near " + present + " of " + sensors + " sensor" + (sensors == 1 ? "" : "s")
				: "nobody (" + on + " of " + sensors + " sensor" + (sensors == 1 ? "" : "s") + " working)";
		return Optional.of(new StatusReport.Field("Presence", text, present > 0 ? StatusReport.Tone.ACCENT : StatusReport.Tone.TEXT));
	}

	private static EnergyApp.State state(ServerBlockEntity server, EnergySurvey.Entry e) {
		if (e.host().orElse(null) == server) {
			return new EnergyApp.State("this server", AppView.Tone.ACCENT);
		}
		if (e.loaded() && e.host().orElse(null) instanceof PresenceSensorBlockEntity p) {
			if (!p.powered()) {
				return new EnergyApp.State("NO POWER: not detecting", AppView.Tone.BAD);
			}
			return p.present() ? new EnergyApp.State("someone here", AppView.Tone.ACCENT) : new EnergyApp.State("nobody here", AppView.Tone.TEXT);
		}
		return EnergyApp.state(e);
	}

	private static StatusReport.Tone tone(AppView.Tone t) {
		return switch (t) {
			case TEXT, HEADING -> StatusReport.Tone.TEXT;
			case DIM -> StatusReport.Tone.DIM;
			case GOOD -> StatusReport.Tone.GOOD;
			case WARN -> StatusReport.Tone.WARN;
			case BAD -> StatusReport.Tone.BAD;
			case ACCENT -> StatusReport.Tone.ACCENT;
		};
	}
}
