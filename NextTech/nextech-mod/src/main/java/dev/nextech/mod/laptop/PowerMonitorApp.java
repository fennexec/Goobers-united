package dev.nextech.mod.laptop;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.SolarPanelBlockEntity;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkBlockEntity;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.laptop.AppView.Span;
import dev.nextech.mod.laptop.AppView.Tone;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Power Monitor: the site's generation, storage, consumption and problems, read from the energy
 * world's last tick (the same numbers the grid used; nothing is counted twice or estimated
 * separately). Unloaded devices are listed as unloaded, never as unpowered: nothing is known about
 * them until their chunk loads.
 */
public final class PowerMonitorApp implements LaptopApp {
	/** App id. */
	public static final String ID = "power";

	@Override
	public String id() {
		return ID;
	}

	@Override
	public String title() {
		return "Power";
	}

	@Override
	public String icon() {
		return AppIcons.POWER;
	}

	/** The figures the view shows (public for tests). */
	public record Totals(long generated, long used, long demanded, long stored, long capacity, int unpowered, int unloaded) {
	}

	private record Row(List<Span> spans) {
	}

	private record Data(Totals totals, List<Row> generation, List<Row> storage, List<Row> consumers, List<Row> problems) {
	}

	@Override
	public AppView view(AppSession session) {
		Data d = compute(session);
		AppView.Builder view = AppView.builder("Power Monitor");
		summary(view, d.totals());
		section(view, "Generation", d.generation(), "No generators or solar panels of yours within " + Site.RADIUS + " blocks.");
		section(view, "Storage", d.storage(), "No batteries.");
		section(view, "Consumers", d.consumers(), "Nothing draws power.");
		section(view, "Problems", d.problems(), "None.");
		return view.build();
	}

	/**
	 * The figures the summary shows (tests).
	 *
	 * @param session a session
	 * @return the totals
	 */
	public Totals totals(AppSession session) {
		return compute(session).totals();
	}

	private Data compute(AppSession session) {
		Optional<EnergyWorld> energy = NexTechRuntime.energy();
		List<Row> generation = new ArrayList<>();
		List<Row> storage = new ArrayList<>();
		List<Row> consumers = new ArrayList<>();
		List<Row> problems = new ArrayList<>();
		long generated = 0;
		long used = 0;
		long demanded = 0;
		long stored = 0;
		long capacity = 0;
		int unpowered = 0;
		int unloaded = 0;
		java.util.Set<Long> banks = new java.util.HashSet<>();
		for (DeviceInfo info : Site.devices(session.laptop())) {
			String where = Site.where(info.location());
			Optional<DeviceHostBlockEntity> host = NexTechRuntime.devices().flatMap(d -> d.liveHost(info.id()));
			if (info.status() != DeviceStatus.ACTIVE || host.isEmpty()) {
				if (info.status() == DeviceStatus.DORMANT) {
					unloaded++;
					problems.add(new Row(List.of(span(name(info), Tone.TEXT), span(" " + where, Tone.DIM),
							span("  unloaded: not checked", Tone.DIM))));
				}
				continue;
			}
			Optional<NodeStatus> status = energy.flatMap(w -> w.node(info.id()).map(w::status));
			long produced = status.map(NodeStatus::produced).orElse(0L);
			long received = status.map(NodeStatus::received).orElse(0L);
			long requested = status.map(NodeStatus::requested).orElse(0L);
			DeviceHostBlockEntity h = host.get();
			String name = name(info);
			if (h instanceof GeneratorBlockEntity g) {
				generated += produced;
				long seconds = g.fuel() / g.maxOutput() / 20;
				generation.add(new Row(List.of(span(name, Tone.TEXT), span(" " + where, Tone.DIM), span("  " + produced + " FE/t", tone(produced > 0)),
						span(g.fuel() > 0 ? "  fuel " + fe(g.fuel()) + " (" + time(seconds) + " at full)" : "  NO FUEL", g.fuel() > 0 ? Tone.DIM : Tone.BAD),
						span(g.fuel() > 0 && !g.started() ? "  NOT STARTED" : "", Tone.WARN))));
			} else if (h instanceof SolarPanelBlockEntity s) {
				generated += produced;
				generation.add(new Row(List.of(span(name, Tone.TEXT), span(" " + where, Tone.DIM), span("  " + produced + " FE/t", tone(produced > 0)),
						span("  daylight " + Math.max(0, s.daylight()) + "/15" + (s.output() > produced ? ", offers " + s.output() : ""), Tone.DIM))));
			} else if (h instanceof BatteryBlockEntity) {
				Optional<EnergyStorage> st = h.capabilities().get(NexTechCapabilities.ENERGY_STORAGE);
				long have = st.map(EnergyStorage::stored).orElse(0L);
				long max = st.map(EnergyStorage::capacity).orElse(BatteryBlockEntity.CAPACITY);
				stored += have;
				capacity += max;
				long net = status.map(NodeStatus::storageNet).orElse(0L);
				Optional<EnergyWorld.BankView> bank = energy.flatMap(w -> w.bank(info.id()));
				if (bank.isPresent()) {
					// one row for a bank (its cells are counted above); the exchange is the whole bank's
					if (!banks.add(bank.get().gridId())) {
						continue;
					}
					have = bank.get().stored();
					max = bank.get().capacity();
					name = "Battery bank";
					where += " (" + bank.get().members().size() + (bank.get().status() == EnergyWorld.GroupStatus.PARTIAL ? " loaded cells)" : " cells)");
				} else {
					String group = energy.map(w -> dev.nextech.mod.energy.BankDescriber.tag(w, info.id())).orElse("");
					where += group.isEmpty() ? "" : " (" + group + ")";
				}
				storage.add(new Row(List.of(span(name, Tone.TEXT), span(" " + where, Tone.DIM),
						span(String.format(Locale.ROOT, "  %d%%", max > 0 ? have * 100 / max : 0), have * 5 >= max ? Tone.GOOD : Tone.WARN),
						span("  " + fe(have) + " / " + fe(max), Tone.DIM),
						span(net > 0 ? "  charging +" + net : net < 0 ? "  discharging " + net : "", net >= 0 ? Tone.GOOD : Tone.WARN))));
			} else if (h instanceof LaptopBlockEntity l) {
				used += received;
				demanded += requested;
				consumers.add(new Row(List.of(span(name + " " + l.hostname(), Tone.TEXT), span(" " + where, Tone.DIM),
						span("  " + received + " FE/t", Tone.TEXT), span(String.format(Locale.ROOT, "  battery %d%%",
								l.stored() * 100 / LaptopBlockEntity.CAPACITY), Tone.DIM))));
			} else if (h instanceof NetworkBlockEntity n && n.kind().consumption() > 0) {
				used += received;
				demanded += requested;
				boolean ok = n.hasPower();
				boolean online = NexTechRuntime.network().flatMap(w -> n.deviceId().flatMap(id -> w.engine().info(id)))
						.map(i -> i.online()).orElse(false);
				consumers.add(new Row(List.of(span(name, Tone.TEXT), span(" " + where, Tone.DIM),
						span("  " + received + "/" + n.kind().consumption() + " FE/t", tone(ok)),
						span(ok ? (online ? "  online" : "  powered, not on the network yet") : "  NO POWER", ok && online ? Tone.GOOD : ok ? Tone.WARN : Tone.BAD))));
				if (!ok) {
					unpowered++;
					problems.add(new Row(List.of(span(name, Tone.TEXT), span(" " + where, Tone.DIM),
							span("  no power: offline (needs " + n.kind().consumption() + " FE/t)", Tone.BAD))));
				}
			} else if (requested > 0 || received > 0) {
				used += received;
				demanded += requested;
				consumers.add(new Row(List.of(span(name, Tone.TEXT), span(" " + where, Tone.DIM),
						span("  " + received + "/" + requested + " FE/t", tone(received >= requested)))));
			}
		}
		return new Data(new Totals(generated, used, demanded, stored, capacity, unpowered, unloaded), generation, storage, consumers, problems);
	}

	private static void summary(AppView.Builder view, Totals t) {
		view.line(List.of(span("Generation ", Tone.DIM), span(t.generated() + " FE/t", tone(t.generated() > 0)),
				span("    Use ", Tone.DIM), span(t.used() + " FE/t", Tone.TEXT),
				span(t.used() >= t.demanded() ? "" : " of " + t.demanded() + " wanted", Tone.WARN)));
		view.line(List.of(span("Stored ", Tone.DIM), span(t.capacity() > 0 ? fe(t.stored()) + " / " + fe(t.capacity()) + String.format(Locale.ROOT,
				" (%d%%)", t.stored() * 100 / t.capacity()) : "no batteries", t.capacity() > 0 ? Tone.ACCENT : Tone.DIM),
				span("    Problems ", Tone.DIM), span(t.unpowered() + " unpowered" + (t.unloaded() > 0 ? ", " + t.unloaded() + " unloaded" : ""),
						t.unpowered() > 0 ? Tone.BAD : Tone.GOOD)));
	}

	private static void section(AppView.Builder view, String heading, List<Row> rows, String empty) {
		view.gap();
		view.heading(heading + (rows.isEmpty() ? "" : " (" + rows.size() + ")"));
		if (rows.isEmpty()) {
			view.text(empty, Tone.DIM);
		}
		for (Row row : rows) {
			view.line(row.spans());
		}
	}

	@Override
	public void act(AppSession session, String action, Map<String, String> fields) {
		// read-only: nothing to do (refreshes come by themselves)
	}

	private static Span span(String text, Tone tone) {
		return new Span(text, tone);
	}

	private static Tone tone(boolean good) {
		return good ? Tone.GOOD : Tone.BAD;
	}

	/**
	 * A readable name from the type id ({@code network_switch} → "Network Switch"); servers have no mod
	 * translations. A loaded twin or quad generator is called that.
	 */
	public static String name(DeviceInfo info) {
		if (NexTechRuntime.devices().flatMap(d -> d.liveHost(info.id())).orElse(null) instanceof GeneratorBlockEntity g) {
			return GeneratorBlockEntity.name(g.size());
		}
		StringBuilder out = new StringBuilder();
		for (String word : info.typeId().path().split("_")) {
			if (!word.isEmpty()) {
				out.append(out.isEmpty() ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
			}
		}
		return out.toString();
	}

	public static String fe(long fe) {
		if (fe >= 1_000_000) {
			return String.format(Locale.ROOT, "%.1fM FE", fe / 1_000_000.0);
		}
		return fe >= 10_000 ? fe / 1000 + "k FE" : fe + " FE";
	}

	static String time(long seconds) {
		return seconds >= 3600 ? seconds / 3600 + " h" : seconds >= 120 ? seconds / 60 + " min" : seconds + " s";
	}
}
