package dev.nextech.mod.laptop;

import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.core.energy.NetworkReport;
import dev.nextech.mod.content.energy.CircuitBreakerBlock;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.PowerSwitchBlockEntity;
import dev.nextech.mod.content.energy.SolarPanelBlockEntity;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkBlockEntity;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.laptop.AppView.Button;
import dev.nextech.mod.laptop.AppView.Span;
import dev.nextech.mod.laptop.AppView.Tone;
import dev.nextech.mod.laptop.EnergySurvey.Entry;
import dev.nextech.mod.laptop.EnergySurvey.Kind;

import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.EnergyDiagnostics;
import dev.nextech.mod.energy.EnergyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Energy: the laptop owner's grid around the laptop ({@link EnergySurvey}): an overview (production,
 * use, net, storage, devices, adequacy, each grid network), every device with what it does now, the
 * problems the simulation shows, and a page per device with where it is. Read only; instantaneous
 * values are FE/t, stored energy FE. A device in an unloaded chunk is shown as unloaded and counted
 * nowhere.
 */
public final class EnergyApp implements LaptopApp {
	/** App id. */
	public static final String ID = "energy";

	@Override
	public String id() {
		return ID;
	}

	@Override
	public String title() {
		return "Energy";
	}

	@Override
	public String icon() {
		return AppIcons.ENERGY;
	}

	private static final String OVERVIEW = "overview";
	private static final String DEVICES = "devices";
	private static final String PROBLEMS = "problems";
	/** Most devices or interruptions one grid page lists (the rest are counted). */
	private static final int LIST_LIMIT = 24;
	/** Most interruptions per grid page whose far side is walked (each is a bounded walk). */
	private static final int BEYOND_LIMIT = 8;

	@Override
	public AppView view(AppSession session) {
		EnergySurvey survey = EnergySurvey.of(session.laptop());
		String sel = session.selection() == null ? OVERVIEW : session.selection();
		AppView.Builder view;
		if (sel.startsWith("grid:")) {
			String[] p = sel.split("\\|");
			String id = p[0].substring(5);
			Optional<Entry> entry = survey.entries().stream().filter(e -> e.info().id().uuid().toString().equals(id)).findFirst();
			if (entry.isPresent()) {
				view = grid(survey, entry.get(), p.length > 1 && p[1].equals(PROBLEMS) ? PROBLEMS : DEVICES);
			} else {
				session.select(DEVICES);
				session.feedback("That device is no longer in this laptop's list", false);
				view = devices(survey);
			}
		} else if (sel.startsWith("device:")) {
			String[] p = sel.split("\\|");
			String id = p[0].substring(7);
			Optional<Entry> entry = survey.entries().stream().filter(e -> e.info().id().uuid().toString().equals(id)).findFirst();
			if (entry.isPresent()) {
				view = detail(session, survey, entry.get(), p.length > 1 ? p[1] : DEVICES);
			} else {
				session.select(DEVICES); // gone or no longer in the list
				session.feedback("That device is no longer in this laptop's list", false);
				view = devices(survey);
			}
		} else if (sel.equals(DEVICES)) {
			view = devices(survey);
		} else if (sel.equals(PROBLEMS)) {
			view = problems(survey);
		} else {
			view = overview(survey);
		}
		return view.feedback(session.feedback(), session.feedbackOk()).build();
	}

	private static void nav(AppView.Builder view, String page, int problems) {
		view.line(List.of(new Span(problems == 0 ? "No problems" : problems + " problem" + (problems == 1 ? "" : "s"), problems == 0 ? Tone.GOOD : Tone.BAD)),
				// not "Devices": that is the Device Manager's tab label
				List.of(new Button("Summary", "page:" + OVERVIEW, !page.equals(OVERVIEW)), new Button("List", "page:" + DEVICES, !page.equals(DEVICES)),
						new Button("Problems", "page:" + PROBLEMS, !page.equals(PROBLEMS))));
	}

	private static AppView.Builder overview(EnergySurvey s) {
		AppView.Builder view = AppView.builder("Energy");
		nav(view, OVERVIEW, s.problems().size());
		long net = s.production() - s.consumption() - Math.max(0, s.storageFlow());
		view.line(List.of(new Span("Production ", Tone.DIM), new Span(s.production() + " FE/t", s.production() > 0 ? Tone.GOOD : Tone.WARN),
				new Span("   Use ", Tone.DIM), new Span(s.consumption() + " FE/t", Tone.TEXT),
				new Span(s.demand() > s.consumption() ? " of " + s.demand() + " wanted" : "", Tone.BAD)));
		long surplus = s.production() + Math.max(0, -s.storageFlow()) - s.consumption();
		view.line(List.of(new Span("Net ", Tone.DIM), new Span((s.production() - s.consumption() >= 0 ? "+" : "") + (s.production() - s.consumption())
				+ " FE/t", s.production() >= s.consumption() ? Tone.GOOD : Tone.BAD),
				new Span(s.storageFlow() > 0 ? "  (charging batteries " + s.storageFlow() + " FE/t)" : s.storageFlow() < 0
						? "  (batteries supply " + -s.storageFlow() + " FE/t)" : "", Tone.DIM)));
		view.line(List.of(new Span("Stored ", Tone.DIM), new Span(s.capacity() > 0 ? PowerMonitorApp.fe(s.stored()) + " of " + PowerMonitorApp.fe(s.capacity())
				+ String.format(Locale.ROOT, " (%d%%)", s.stored() * 100 / s.capacity()) : "no batteries loaded", s.capacity() > 0 ? Tone.ACCENT : Tone.DIM)));
		view.line(List.of(new Span("Devices ", Tone.DIM), new Span(s.online() + " online", Tone.TEXT),
				new Span(s.unloaded() > 0 ? ", " + s.unloaded() + " unloaded (not counted)" : "", Tone.DIM),
				new Span(s.notInGrid() > 0 ? ", " + s.notInGrid() + " not in the grid" : "", Tone.WARN)));
		view.line(List.of(new Span("Status ", Tone.DIM), new Span(s.adequate() ? "adequately powered" : "UNDERPOWERED: see Problems",
				s.adequate() ? Tone.GOOD : Tone.BAD)));
		if (!s.networks().isEmpty()) {
			view.heading("Grid networks");
		}
		for (NetworkReport r : s.networks().values()) {
			view.line(List.of(new Span("#" + r.networkId(), Tone.ACCENT), new Span("  makes " + r.produced() + (r.offered() > r.produced() ? " (of " + r.offered()
					+ " offered)" : "") + ", uses " + r.consumed() + "/" + r.requested(), r.unmet() > 0 ? Tone.WARN : Tone.TEXT),
					new Span(r.storageIn() > 0 ? ", stores " + r.storageIn() : r.storageOut() > 0 ? ", draws " + r.storageOut() + " from storage" : "", Tone.DIM),
					new Span(" FE/t", Tone.DIM)));
		}
		if (surplus < 0 || net < 0) {
			view.text("More is used than made: batteries are running down.", Tone.WARN);
		}
		return view;
	}

	private static AppView.Builder devices(EnergySurvey s) {
		AppView.Builder view = AppView.builder("Energy devices");
		nav(view, DEVICES, s.problems().size());
		long cables = s.entries().stream().filter(e -> e.kind() == Kind.CABLE).count();
		if (cables > 0) {
			view.text(cables + " cables (not listed)", Tone.DIM);
		}
		for (EnergyDiagnostics.Trace run : s.isolatedRuns()) {
			BlockPos p = run.start().pos();
			view.line(List.of(new Span("Isolated cable run ", Tone.WARN), new Span("at " + p.getX() + " " + p.getY() + " " + p.getZ(), Tone.TEXT),
					new Span(": " + run.cables() + " cable" + (run.cables() == 1 ? "" : "s") + ", connects no device"
							+ (run.edge().isPresent() ? " here (it reaches an unloaded area)" : ""), Tone.DIM)));
		}
		java.util.Set<Long> banks = new java.util.HashSet<>();
		for (Entry e : s.entries()) {
			if (e.kind() == Kind.CABLE) {
				continue;
			}
			Optional<EnergyWorld.BankView> bank = NexTechRuntime.energy().filter(w -> e.loaded()).flatMap(w -> w.bank(e.info().id()));
			if (bank.isPresent()) {
				// one row for a bank, at its nearest cell; its page lists the cells
				if (banks.add(bank.get().gridId())) {
					State st = bankState(bank.get(), e.storageNet());
					view.line(List.of(new Span("Battery bank", Tone.TEXT), new Span(" " + Site.where(e.info().location()), Tone.DIM),
							new Span("  " + st.text(), st.tone())), List.of(new Button("Info", "device:" + e.info().id().uuid() + "|" + DEVICES, true)));
				}
				continue;
			}
			State st = state(e);
			view.line(List.of(new Span(PowerMonitorApp.name(e.info()), Tone.TEXT), new Span(" " + Site.where(e.info().location()), Tone.DIM),
					new Span("  " + st.text(), st.tone())), List.of(new Button("Info", "device:" + e.info().id().uuid() + "|" + DEVICES, true)));
		}
		if (s.entries().isEmpty()) {
			view.text("No energy devices of this laptop's owner within " + Site.RADIUS + " blocks.", Tone.TEXT);
		}
		return view;
	}

	private static AppView.Builder problems(EnergySurvey s) {
		AppView.Builder view = AppView.builder("Energy problems");
		nav(view, PROBLEMS, s.problems().size());
		if (s.problems().isEmpty()) {
			view.text("None: every loaded device gets what it asks for.", Tone.GOOD);
		}
		for (EnergySurvey.Problem p : s.problems()) {
			if (p.entry().isEmpty()) {
				view.line(List.of(new Span(p.text(), Tone.BAD)));
			} else {
				Entry e = p.entry().get();
				view.line(List.of(new Span(PowerMonitorApp.name(e.info()), Tone.TEXT), new Span(" " + Site.where(e.info().location()), Tone.DIM),
						new Span("  " + p.text(), Tone.BAD)), List.of(new Button("Info", "device:" + e.info().id().uuid() + "|" + PROBLEMS, true)));
			}
		}
		if (s.unloaded() > 0) {
			view.text(s.unloaded() + " device(s) are in unloaded chunks: not checked.", Tone.DIM);
		}
		return view;
	}

	/**
	 * A device's state in one line.
	 *
	 * @param text what it does
	 * @param tone how it looks
	 */
	public record State(String text, Tone tone) {
	}

	/** A bank in one line: "6 cells, 68% 412k/600k, charging +128 FE/t"; for a partly loaded one, what is loaded. */
	private static State bankState(EnergyWorld.BankView b, long flow) {
		boolean partial = b.status() == EnergyWorld.GroupStatus.PARTIAL;
		return new State(b.members().size() + (partial ? " loaded cells, " : " cells, ") + dev.nextech.mod.energy.BankDescriber.percent(
				b.stored(), b.capacity()) + "% " + PowerMonitorApp.fe(b.stored()) + "/" + PowerMonitorApp.fe(b.capacity()) + DeviceManagerApp.flow(flow),
				b.stored() * 5 >= b.capacity() ? Tone.GOOD : Tone.WARN);
	}

	/**
	 * What a device does now, in one line (also the server's Status service, M11).
	 *
	 * @param e the device
	 * @return its state
	 */
	public static State state(Entry e) {
		if (!e.loaded()) {
			return e.info().status() == DeviceStatus.DORMANT ? new State("unloaded (not checked)", Tone.DIM) : new State("missing", Tone.WARN);
		}
		DeviceHostBlockEntity h = e.host().orElseThrow();
		if (h instanceof GeneratorBlockEntity g) {
			if (!g.isEnabled()) {
				return new State("disabled, fuel " + PowerMonitorApp.fe(g.fuel()), Tone.WARN);
			}
			return g.fuel() == 0 ? new State("enabled, NO FUEL", Tone.BAD)
					: !g.started() ? new State("NOT STARTED, fuel " + PowerMonitorApp.fe(g.fuel()), Tone.WARN)
					: new State(e.produced() + " FE/t, fuel " + PowerMonitorApp.fe(g.fuel()), e.produced() > 0 ? Tone.GOOD : Tone.TEXT);
		}
		if (h instanceof SolarPanelBlockEntity p) {
			return new State(e.produced() + " FE/t, daylight " + Math.max(0, p.daylight()) + "/15", e.produced() > 0 ? Tone.GOOD : Tone.DIM);
		}
		if (e.kind() == Kind.BATTERY) {
			Optional<EnergyStorage> st = e.storage();
			long have = st.map(EnergyStorage::stored).orElse(0L);
			long max = st.map(EnergyStorage::capacity).orElse(1L);
			long flow = e.storageNet();
			Optional<EnergyWorld> world = NexTechRuntime.energy();
			boolean banked = world.flatMap(w -> w.bank(e.info().id())).isPresent();
			String group = world.map(w -> dev.nextech.mod.energy.BankDescriber.tag(w, e.info().id())).orElse("");
			dev.nextech.core.energy.StorageMode mode = h instanceof dev.nextech.mod.content.energy.BatteryBlockEntity b ? b.mode()
					: dev.nextech.core.energy.StorageMode.BOTH;
			return new State(String.format(Locale.ROOT, "%d%% %s/%s", have * 100 / Math.max(1, max), PowerMonitorApp.fe(have), PowerMonitorApp.fe(max))
					// a bank's exchange is the bank's, not this cell's: its own charge here, with what it belongs to
					+ (banked ? "" : DeviceManagerApp.flow(flow)) + (group.isEmpty() ? "" : " (" + group + ")")
					+ (mode == dev.nextech.core.energy.StorageMode.BOTH ? "" : " [" + dev.nextech.mod.content.energy.BatteryBlockEntity.label(mode) + "]"),
					have * 5 >= max ? Tone.GOOD : Tone.WARN);
		}
		if (h instanceof PowerSwitchBlockEntity sw) {
			return sw.switchClosed() ? new State("on", Tone.GOOD) : new State("off: carries nothing", Tone.WARN);
		}
		if (e.kind() == Kind.BREAKER) {
			boolean tripped = h.getBlockState().hasProperty(CircuitBreakerBlock.TRIPPED) && h.getBlockState().getValue(CircuitBreakerBlock.TRIPPED);
			return tripped ? new State("TRIPPED", Tone.BAD) : new State("ok", Tone.GOOD);
		}
		if (h instanceof NetworkBlockEntity n && n.kind().consumption() > 0) {
			return n.hasPower() ? new State(e.received() + "/" + e.requested() + " FE/t", Tone.GOOD)
					: new State("NO POWER " + e.received() + "/" + n.kind().consumption() + " FE/t", Tone.BAD);
		}
		if (h instanceof LaptopBlockEntity l) {
			return new State(e.received() + "/" + e.requested() + " FE/t, battery " + l.stored() * 100 / LaptopBlockEntity.CAPACITY + "%", Tone.TEXT);
		}
		Optional<dev.nextech.api.machine.Machine> machine = h.capabilities().get(dev.nextech.api.capability.NexTechCapabilities.MACHINE);
		if (machine.isPresent()) {
			return new State(e.received() + " FE/t, " + machine.get().status(), !machine.get().isEnabled() ? Tone.DIM
					: e.received() < e.requested() ? Tone.WARN : e.received() > 0 ? Tone.GOOD : Tone.TEXT);
		}
		return new State(e.received() + "/" + e.requested() + " FE/t", e.received() >= e.requested() ? Tone.GOOD : Tone.BAD);
	}

	private static AppView.Builder detail(AppSession session, EnergySurvey s, Entry e, String back) {
		AppView.Builder view = AppView.builder(PowerMonitorApp.name(e.info()));
		view.line(List.of(new Span("◀ ", Tone.DIM), new Span(back.equals(PROBLEMS) ? "Problems" : "List", Tone.DIM)),
				List.of(new Button("Back", "page:" + (back.equals(PROBLEMS) ? PROBLEMS : DEVICES), true)));
		DeviceLocation l = e.info().location();
		view.line(List.of(new Span("At ", Tone.DIM), new Span(Site.where(l), Tone.TEXT), new Span(" in " + l.dimension().path(), Tone.DIM),
				new Span("   id ", Tone.DIM), new Span(e.info().id().uuid().toString().substring(0, 8), Tone.ACCENT)));
		view.line(List.of(new Span("From this laptop ", Tone.DIM), new Span(direction(session.laptop(), l), Tone.TEXT)));
		State st = state(e);
		boolean battery = e.kind() == Kind.BATTERY && e.loaded();
		Optional<EnergyWorld> grid = NexTechRuntime.energy();
		view.line(List.of(new Span(battery && grid.flatMap(w -> w.bank(e.info().id())).isPresent() ? "This cell " : "Now ", Tone.DIM),
				new Span(st.text(), st.tone())));
		if (battery) {
			grid.ifPresent(w -> DeviceManagerApp.bankLine(view, w, e.info().id()));
		}
		if (e.loaded()) {
			Optional<EnergyDiagnostics.Trace> trace = s.trace(e);
			view.line(List.of(new Span("Grid ", Tone.DIM), new Span(e.network() >= 0 ? "network #" + e.network() : e.status().isPresent()
					? "none (it is open)" : "not in the grid", Tone.TEXT)),
					trace.isPresent() && e.network() >= 0 ? List.of(new Button("Grid", "grid:" + e.info().id().uuid() + "|" + back, true)) : List.of());
			trace.ifPresent(t -> connection(view, s, e, t));
			for (EnergySurvey.Problem p : s.problems()) {
				if (p.entry().filter(x -> x.info().id().equals(e.info().id())).isPresent()) {
					view.line(List.of(new Span("Problem ", Tone.DIM), new Span(p.text(), Tone.BAD)));
				}
			}
			if (battery && grid.flatMap(w -> w.bank(e.info().id())).isPresent()) {
				DeviceManagerApp.members(view, session, grid.get(), e.info().id(), "device:", "|" + back);
			}
		} else {
			view.text("Its chunk is not loaded: nothing more is known until it loads.", Tone.WARN);
		}
		return view;
	}

	/** The device's connection, from the energy world's links. */
	private static void connection(AppView.Builder view, EnergySurvey s, Entry e, EnergyDiagnostics.Trace t) {
		Optional<EnergyWorld> world = NexTechRuntime.energy();
		if (world.isEmpty()) {
			return;
		}
		if (EnergyDiagnostics.interrupts(world.get(), t.start())) {
			List<Integer> sides = EnergyDiagnostics.sides(world.get(), t.start());
			view.line(List.of(new Span("Connection ", Tone.DIM), new Span((e.kind() == Kind.BREAKER ? "tripped" : "open") + ": it separates "
					+ (sides.size() < 2 ? "nothing (only one side is connected)" : sides.stream().map(i -> i < 0 ? "another interruption" : "grid #" + i)
					.collect(java.util.stream.Collectors.joining(" and "))), Tone.WARN)));
			// what each side has: a side with no source of its own is cut off by this
			for (Direction d : Direction.values()) {
				Optional<EnergyWorld.Node> n = t.start().link(d);
				if (n.isEmpty() || EnergyDiagnostics.interrupts(world.get(), n.get())) {
					continue;
				}
				EnergyDiagnostics.Trace side = EnergyDiagnostics.trace(world.get(), n.get());
				long devices = side.members().stream().filter(m -> m.kind() == dev.nextech.core.energy.NodeKind.DEVICE).count();
				view.line(List.of(new Span("  " + d.getName() + ": ", Tone.DIM), new Span("grid #" + side.network() + ", " + devices + " device"
						+ (devices == 1 ? "" : "s") + ", ", Tone.TEXT), new Span(side.supplied() ? "with a power source" : "NO power source: cut off",
						side.supplied() ? Tone.GOOD : Tone.BAD)));
			}
			return;
		}
		if (t.links() == 0 && t.start().kind() == dev.nextech.core.energy.NodeKind.DEVICE && t.edge().isEmpty()) {
			view.line(List.of(new Span("Connection ", Tone.DIM), new Span("not connected: no cable or device touches it", Tone.BAD)));
			return;
		}
		view.line(List.of(new Span("Connection ", Tone.DIM), new Span(t.links() + " side" + (t.links() == 1 ? "" : "s") + " connected", Tone.TEXT)));
		if (EnergyDiagnostics.isSource(t.start())) {
			view.line(List.of(new Span("Source ", Tone.DIM), new Span("it is a power source of this grid", Tone.GOOD)));
		} else if (t.supplied()) {
			int c = t.cablesToSupply();
			view.line(List.of(new Span("Source ", Tone.DIM), new Span(s.label(t.supply().get()), Tone.GOOD),
					new Span(c == 0 ? ", right next to it" : ", " + c + " cable" + (c == 1 ? "" : "s") + " away", Tone.DIM)));
		}
		String cause = s.cause(t);
		if (!cause.isEmpty()) {
			view.line(List.of(new Span("Power ", Tone.DIM), new Span(cause, t.supplied() ? Tone.WARN : Tone.BAD)));
		}
	}

	/** A grid network, seen from one of the laptop owner's devices in it. */
	private static AppView.Builder grid(EnergySurvey s, Entry from, String back) {
		AppView.Builder view = AppView.builder("Energy grid");
		view.line(List.of(new Span("◀ ", Tone.DIM), new Span(PowerMonitorApp.name(from.info()) + " " + Site.where(from.info().location()), Tone.DIM)),
				List.of(new Button("Back", "device:" + from.info().id().uuid() + "|" + back, true)));
		Optional<EnergyDiagnostics.Trace> trace = s.trace(from);
		Optional<EnergyWorld> world = NexTechRuntime.energy();
		if (trace.isEmpty() || world.isEmpty() || from.network() < 0) {
			view.text("It is not in a grid network now.", Tone.WARN);
			return view;
		}
		EnergyDiagnostics.Trace t = trace.get();
		view.line(List.of(new Span("Grid #" + t.network() + "  ", Tone.ACCENT), new Span(t.supplied() ? "fed by " + s.label(t.supply().get())
				: "NO power source", t.supplied() ? Tone.GOOD : Tone.BAD)));
		Optional<NetworkReport> r = world.get().networkReport(t.network());
		if (r.isPresent()) {
			view.line(List.of(new Span("Makes ", Tone.DIM), new Span(r.get().produced() + " FE/t", Tone.TEXT),
					new Span(r.get().offered() > r.get().produced() ? " (of " + r.get().offered() + " offered)" : "", Tone.DIM),
					new Span("   uses ", Tone.DIM), new Span(r.get().consumed() + " of " + r.get().requested() + " FE/t", r.get().unmet() > 0 ? Tone.WARN : Tone.TEXT)));
		} else {
			view.text("No report: nothing on it asks for or offers energy.", Tone.DIM);
		}
		long stored = 0;
		long capacity = 0;
		int devices = 0;
		int mine = 0;
		for (EnergyWorld.Node n : t.members()) {
			if (n.kind() == dev.nextech.core.energy.NodeKind.DEVICE) {
				devices++;
				if (s.visible(n.id())) {
					mine++;
				}
			}
			if (n.host() instanceof dev.nextech.mod.content.energy.BatteryBlockEntity b) {
				Optional<EnergyStorage> st = b.capabilities().get(dev.nextech.api.capability.NexTechCapabilities.ENERGY_STORAGE);
				stored += st.map(EnergyStorage::stored).orElse(0L);
				capacity += st.map(EnergyStorage::capacity).orElse(0L);
			}
		}
		if (capacity > 0) {
			view.line(List.of(new Span("Stored ", Tone.DIM), new Span(PowerMonitorApp.fe(stored) + " of " + PowerMonitorApp.fe(capacity), Tone.ACCENT)));
		}
		view.line(List.of(new Span("On it ", Tone.DIM), new Span(devices + " device" + (devices == 1 ? "" : "s") + " (" + mine + " this laptop's), "
				+ t.cables() + " cable" + (t.cables() == 1 ? "" : "s") + (t.truncated() ? " at least" : ""), Tone.TEXT)));
		String cause = s.cause(t);
		if (!cause.isEmpty()) {
			view.line(List.of(new Span("Power ", Tone.DIM), new Span(cause, t.supplied() ? Tone.WARN : Tone.BAD)));
		} else if (t.edge().isPresent()) {
			BlockPos p = t.edge().get();
			view.text("Its cables reach an unloaded area at " + p.getX() + " " + p.getY() + " " + p.getZ() + ": what lies beyond is not known.", Tone.DIM);
		}
		// interruptions on its border, and what lies beyond each
		if (!t.interruptions().isEmpty()) {
			view.heading("Open switches and tripped breakers on its border");
		}
		int shown = 0;
		for (EnergyWorld.Node n : t.interruptions()) {
			if (shown++ >= LIST_LIMIT) {
				view.text("… and " + (t.interruptions().size() - LIST_LIMIT) + " more", Tone.DIM);
				break;
			}
			boolean farSupply = false;
			if (shown > BEYOND_LIMIT) {
				view.line(List.of(new Span(s.label(n), Tone.TEXT), new Span(n.kind() == dev.nextech.core.energy.NodeKind.BREAKER ? " tripped" : " open",
						Tone.WARN)));
				continue;
			}
			for (Direction d : Direction.values()) {
				Optional<EnergyWorld.Node> m = n.link(d);
				if (m.isPresent() && world.get().networkOf(m.get()) != t.network() && !EnergyDiagnostics.interrupts(world.get(), m.get())
						&& EnergyDiagnostics.trace(world.get(), m.get()).supplied()) {
					farSupply = true;
				}
			}
			view.line(List.of(new Span(s.label(n), Tone.TEXT), new Span(n.kind() == dev.nextech.core.energy.NodeKind.BREAKER ? " tripped" : " open", Tone.WARN),
					new Span(farSupply ? ": a power source lies beyond it" : ": no power source beyond it", Tone.DIM)));
		}
		// short devices and the laptop owner's devices on it
		List<Entry> on = s.entries().stream().filter(x -> x.network() == t.network() && x.kind() != Kind.CABLE).toList();
		List<Entry> shortOf = on.stream().filter(x -> x.kind() != Kind.BATTERY && x.kind() != Kind.LAPTOP && x.requested() > x.received()).toList();
		if (!shortOf.isEmpty()) {
			view.heading("Not getting enough");
			for (Entry x : shortOf.subList(0, Math.min(LIST_LIMIT, shortOf.size()))) {
				view.line(List.of(new Span(PowerMonitorApp.name(x.info()) + " " + Site.where(x.info().location()), Tone.TEXT),
						new Span("  gets " + x.received() + " of " + x.requested() + " FE/t", Tone.BAD)),
						List.of(new Button("Info", "device:" + x.info().id().uuid() + "|" + DEVICES, true)));
			}
		}
		view.heading("This laptop's devices on it");
		for (Entry x : on.subList(0, Math.min(LIST_LIMIT, on.size()))) {
			State st = state(x);
			view.line(List.of(new Span(PowerMonitorApp.name(x.info()) + " " + Site.where(x.info().location()), Tone.TEXT), new Span("  " + st.text(), st.tone())),
					List.of(new Button("Info", "device:" + x.info().id().uuid() + "|" + DEVICES, true)));
		}
		if (on.size() > LIST_LIMIT) {
			view.text("… and " + (on.size() - LIST_LIMIT) + " more", Tone.DIM);
		}
		return view;
	}

	/** "12 blocks north-east, 3 up" from the laptop to a place in the same dimension. */
	static String direction(LaptopBlockEntity laptop, DeviceLocation l) {
		int dx = l.x() - laptop.getBlockPos().getX();
		int dy = l.y() - laptop.getBlockPos().getY();
		int dz = l.z() - laptop.getBlockPos().getZ();
		if (dx == 0 && dy == 0 && dz == 0) {
			return "here";
		}
		String ns = dz < 0 ? "north" : dz > 0 ? "south" : "";
		String ew = dx > 0 ? "east" : dx < 0 ? "west" : "";
		// a direction only where it is at least a third of the way
		if (Math.abs(dz) * 3 < Math.abs(dx)) {
			ns = "";
		}
		if (Math.abs(dx) * 3 < Math.abs(dz)) {
			ew = "";
		}
		String flat = ns.isEmpty() || ew.isEmpty() ? ns + ew : ns + "-" + ew;
		long distance = Math.round(Math.sqrt((double) dx * dx + (double) dz * dz));
		String out = distance > 0 ? distance + " block" + (distance == 1 ? "" : "s") + " " + flat : "";
		if (dy != 0) {
			out += (out.isEmpty() ? "" : ", ") + Math.abs(dy) + (dy > 0 ? " up" : " down");
		}
		return out;
	}

	@Override
	public void act(AppSession session, String action, Map<String, String> fields) {
		if (action.startsWith("page:")) {
			String page = action.substring(5);
			if (page.equals(OVERVIEW) || page.equals(DEVICES) || page.equals(PROBLEMS)) {
				session.select(page);
				session.clearFeedback();
			} else {
				session.feedback("Unknown page", false);
			}
			return;
		}
		if (action.startsWith("device:") || action.startsWith("grid:")) {
			boolean grid = action.startsWith("grid:");
			String[] p = action.split("\\|");
			String id = p[0].substring(grid ? 5 : 7);
			String back = p.length > 1 && p[1].equals(PROBLEMS) ? PROBLEMS : DEVICES;
			boolean listed = Site.devices(session.laptop()).stream().anyMatch(i -> i.id().uuid().toString().equals(id));
			if (listed) {
				session.select((grid ? "grid:" : "device:") + id + "|" + back);
				session.clearFeedback();
			} else {
				session.feedback("That device is not in this laptop's list", false);
			}
			return;
		}
		session.feedback("Unknown action", false);
	}
}
