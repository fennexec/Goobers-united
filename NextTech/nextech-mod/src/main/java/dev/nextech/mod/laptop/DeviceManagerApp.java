package dev.nextech.mod.laptop;

import dev.nextech.mod.device.Features;
import dev.nextech.api.feature.Feature;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.WirelessNetworkConfig;
import dev.nextech.core.service.ControlCapability;
import dev.nextech.core.service.ControlPoint;
import dev.nextech.core.service.ServiceAccess;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.CableTier;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.content.energy.SolarPanelBlockEntity;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.ServerBlockEntity;
import dev.nextech.mod.content.network.ServerState;
import dev.nextech.mod.content.network.LaptopState;
import dev.nextech.mod.content.network.NetworkBlockEntity;
import dev.nextech.mod.content.network.NetworkKind;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.laptop.AppView.Button;
import dev.nextech.mod.laptop.AppView.Span;
import dev.nextech.mod.laptop.AppView.Tone;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Device Manager: the laptop owner's devices around the laptop ({@link Site}), with a page per
 * device and the settings that otherwise need items, sneak-use or commands:
 * <ul>
 *   <li>terminal: redstone channel and wireless key (the same settings as sneak-use, a renamed
 *       Paper and {@code /nextech net terminal ... key});</li>
 *   <li>laptop: hostname (the same rule as the Status tab);</li>
 *   <li>circuit breaker: reset and trip, through {@code EnergyWorld} as by hand or command;</li>
 *   <li>presence sensor: its detection radius;</li>
 *   <li>server (M11): its name, whether laptops may list it, and who may use its services
 *       (allow or deny a waiting request, revoke a grant).</li>
 * </ul>
 * Other devices are shown read only (routers and access points are configured in Network Config).
 *
 * <p>Every change is checked here when it arrives, whatever the client sent: the device must be
 * in this laptop's scope now (looked up again, never taken from the client), loaded, of a type
 * that has that setting, and the player must be its owner or an operator. These settings are the
 * device's own, so unlike Network Config they do not need a network path: a terminal with a wrong
 * key cannot be reached, and setting its key is how that is fixed. Nothing is loaded to look at a
 * device: an unloaded one is shown as unloaded, never as unpowered or offline.
 */
public final class DeviceManagerApp implements LaptopApp {
	/** App id. */
	public static final String ID = "devices";

	@Override
	public String id() {
		return ID;
	}

	@Override
	public String title() {
		return "Devices";
	}

	@Override
	public String icon() {
		return AppIcons.DEVICES;
	}

	/** A device of this laptop's scope, as it is now. */
	private record Entry(DeviceInfo info, Optional<DeviceHostBlockEntity> host) {
		boolean loaded() {
			return info.status() == DeviceStatus.ACTIVE && host.isPresent();
		}
	}

	private static boolean isCable(DeviceInfo info) {
		for (CableTier tier : List.of(CableTier.COPPER, CableTier.REINFORCED)) {
			if (tier.deviceType().id().equals(info.typeId())) {
				return true;
			}
		}
		return false;
	}

	private static Entry entry(DeviceInfo info) {
		return new Entry(info, NexTechRuntime.devices().flatMap(d -> d.liveHost(info.id())));
	}

	/** The selected device, looked up again in the current scope (never trusted from before). */
	private static Optional<Entry> selected(AppSession session) {
		String sel = session.selection();
		if (sel == null) {
			return Optional.empty();
		}
		String id = sel.endsWith(SETTINGS) ? sel.substring(0, sel.length() - SETTINGS.length())
				: sel.endsWith(EXPOSE) ? sel.substring(0, sel.length() - EXPOSE.length()) : sel;
		return Site.devices(session.laptop()).stream().filter(i -> i.id().uuid().toString().equals(id) && !isCable(i)).findFirst()
				.map(DeviceManagerApp::entry);
	}

	/** Selection suffix of a device's settings view (a breaker's protection settings). */
	private static final String SETTINGS = "|settings";
	/** Selection suffix of a server's "expose a control" view (M11.3). */
	private static final String EXPOSE = "|expose";

	private static boolean exposeView(AppSession session) {
		return session.selection() != null && session.selection().endsWith(EXPOSE);
	}

	private static boolean settingsView(AppSession session) {
		return session.selection() != null && session.selection().endsWith(SETTINGS);
	}

	// ------------------------------------------------------------------ view

	@Override
	public AppView view(AppSession session) {
		Optional<Entry> entry = selected(session);
		if (session.selection() != null && entry.isEmpty()) {
			session.select(null); // gone (removed, moved away): back to the list
			session.feedback("That device is no longer in this laptop's list", false);
		}
		AppView.Builder view = entry.isPresent() ? details(session, entry.get()) : list(session);
		return view.feedback(session.feedback(), session.feedbackOk()).build();
	}

	private static AppView.Builder list(AppSession session) {
		AppView.Builder view = AppView.builder("Device Manager");
		List<DeviceInfo> devices = Site.devices(session.laptop());
		int cables = 0;
		List<Entry> shown = new ArrayList<>();
		for (DeviceInfo info : devices) {
			if (isCable(info)) {
				cables++;
			} else {
				shown.add(entry(info));
			}
		}
		view.text(shown.size() + " devices" + (cables > 0 ? " and " + cables + " cables" : "") + " of this laptop's owner within "
				+ Site.RADIUS + " blocks.", Tone.DIM);
		int room = AppView.MAX_LINES - 3;
		for (int i = 0; i < shown.size() && i < room; i++) {
			Entry e = shown.get(i);
			Status s = status(session, e);
			view.line(List.of(new Span(name(e), Tone.TEXT), new Span(" " + Site.where(e.info().location()), Tone.DIM),
					new Span("  " + s.text(), s.tone())), List.of(new Button("Open", "open:" + e.info().id().uuid(), true)));
		}
		if (shown.size() > room) {
			view.text((shown.size() - room) + " more (the nearest are listed)", Tone.DIM);
		}
		if (shown.isEmpty()) {
			view.text("None yet: devices you place near this laptop appear here.", Tone.TEXT);
		}
		return view;
	}

	private static AppView.Builder details(AppSession session, Entry e) {
		AppView.Builder view = AppView.builder(name(e));
		view.line(List.of(new Span("◀ All devices", Tone.DIM)), List.of(new Button("Back", "back", true)));
		Status s = status(session, e);
		view.line(List.of(new Span("At ", Tone.DIM), new Span(Site.where(e.info().location()), Tone.TEXT),
				new Span(" in " + e.info().location().dimension().path(), Tone.DIM), new Span("   id ", Tone.DIM),
				new Span(e.info().id().uuid().toString().substring(0, 8), Tone.ACCENT)));
		view.line(List.of(new Span("State ", Tone.DIM), new Span(s.text(), s.tone())));
		if (!e.loaded()) {
			view.text(e.info().status() == DeviceStatus.DORMANT
					? "Its chunk is not loaded, so nothing more is known now and nothing can be changed."
					: "Its block is missing. Nothing can be changed.", Tone.WARN);
			return view;
		}
		DeviceHostBlockEntity host = e.host().orElseThrow();
		boolean may = !(host instanceof NetworkBlockEntity n) || n.mayConfigure(session.player());
		if (host instanceof TerminalBlockEntity terminal) {
			TerminalState settings = terminal.settings();
			view.line(List.of(new Span("Redstone channel ", Tone.DIM), new Span(Integer.toString(settings.channel()), Tone.ACCENT)),
					List.of(new Button("-", "term:channel:" + ((settings.channel() + TerminalState.CHANNELS - 1) % TerminalState.CHANNELS), may),
							new Button("+", "term:channel:" + ((settings.channel() + 1) % TerminalState.CHANNELS), may)));
			view.line(List.of(new Span("Wireless key ", Tone.DIM), new Span(settings.wifiKey().isPresent() ? "set (hidden)" : "none", Tone.TEXT)));
			permission(view, may);
			network(view, host);
			view.field("channel", "Channel (0-" + (TerminalState.CHANNELS - 1) + ")", Integer.toString(settings.channel()), 2);
			view.field("key", "Wireless key", "", WirelessNetworkConfig.MAX_KEY_LENGTH);
			view.formButton("Set channel", "term:channel", may);
			view.formButton("Set key", "term:key", may);
			view.formButton("Clear key", "term:clearkey", may && settings.wifiKey().isPresent());
		} else if (host instanceof LaptopBlockEntity laptop) {
			view.line(List.of(new Span("Hostname ", Tone.DIM), new Span(laptop.hostname(), Tone.ACCENT),
					new Span(laptop == session.laptop() ? "  (this laptop)" : "", Tone.DIM)));
			view.line(List.of(new Span("Power ", Tone.DIM), new Span(laptop.isOn() ? "on" : "off", laptop.isOn() ? Tone.GOOD : Tone.DIM),
					new Span(String.format(Locale.ROOT, "   battery %d%%", laptop.stored() * 100 / LaptopBlockEntity.CAPACITY), Tone.TEXT)));
			permission(view, may);
			network(view, host);
			view.field("hostname", "Hostname", laptop.hostname(), LaptopState.MAX_HOSTNAME);
			view.formButton("Rename", "lap:rename", may);
		} else if (host instanceof GeneratorBlockEntity g) {
			boolean mayGen = mayConfigure(session, e.info());
			view.line(List.of(new Span("State ", Tone.DIM), new Span(g.isEnabled() ? "enabled" : "DISABLED (keeps its fuel)", g.isEnabled() ? Tone.GOOD : Tone.WARN)),
					List.of(new Button(g.isEnabled() ? "Disable" : "Enable", g.isEnabled() ? "gen:disable" : "gen:enable", mayGen)));
			view.text("Fuel " + PowerMonitorApp.fe(g.fuel()) + ", " + PowerMonitorApp.time(g.fuel() / g.maxOutput() / 20)
					+ " at full output. Fuel it by hand or with a hopper.", g.fuel() > 0 ? Tone.TEXT : Tone.BAD);
			if (g.size() > 1) {
				view.text(g.size() + " blocks, up to " + g.maxOutput() + " FE/t.", Tone.DIM);
			}
			if (!g.started()) {
				view.text(g.waiting() ? "Part of a bigger generator that is not loaded completely: it rests until it is."
						: "Its engine is not running: use the generator and start it on its screen.", Tone.WARN);
			}
			redstone(view, host, mayGen, "enabled", "disabled");
			permission(view, mayGen);
		} else if (host.capabilities().get(NexTechCapabilities.MACHINE).isPresent()) { // NexTech's machines and any addon's
			dev.nextech.api.machine.Machine m = host.capabilities().get(NexTechCapabilities.MACHINE).get();
			boolean mayMachine = mayConfigure(session, e.info());
			view.line(List.of(new Span("Machine ", Tone.DIM), new Span(m.isEnabled() ? "on" : "OFF", m.isEnabled() ? Tone.GOOD : Tone.WARN)),
					List.of(new Button(m.isEnabled() ? "Switch off" : "Switch on", m.isEnabled() ? "machine:off" : "machine:on", mayMachine)));
			view.line(List.of(new Span("Now ", Tone.DIM), new Span(m.status(), Tone.TEXT)));
			redstone(view, RedstoneControl.valueOf(m.redstone().name()), "", mayMachine, "on", "off");
			permission(view, mayMachine);
		} else if (host instanceof dev.nextech.mod.content.energy.PowerSwitchBlockEntity sw) {
			boolean maySwitch = mayConfigure(session, e.info());
			view.line(List.of(new Span("Switch ", Tone.DIM), new Span(sw.switchClosed() ? "on (closed)" : "off (open)", sw.switchClosed() ? Tone.GOOD : Tone.WARN)),
					List.of(new Button(sw.switchClosed() ? "Open" : "Close", sw.switchClosed() ? "sw:open" : "sw:close", maySwitch)));
			redstone(view, host, maySwitch, "closed", "open");
			permission(view, maySwitch);
		} else if (host instanceof SolarPanelBlockEntity p) {
			view.gap();
			view.text("Daylight " + Math.max(0, p.daylight()) + "/15, offering " + p.output() + " of " + SolarPanelBlockEntity.PEAK + " FE/t.",
					Tone.TEXT);
		} else if (host instanceof BatteryBlockEntity battery) {
			Optional<EnergyStorage> st = host.capabilities().get(NexTechCapabilities.ENERGY_STORAGE);
			boolean mayBattery = mayConfigure(session, e.info());
			Optional<EnergyWorld> world = NexTechRuntime.energy();
			Optional<EnergyWorld.BankView> bank = world.flatMap(w -> w.bank(e.info().id()));
			view.text((bank.isPresent() ? "This cell: " : "Charge ") + st.map(x -> PowerMonitorApp.fe(x.stored()) + " of " + PowerMonitorApp.fe(x.capacity()))
					.orElse("unknown"), Tone.TEXT);
			dev.nextech.core.energy.StorageMode mode = battery.mode();
			view.line(List.of(new Span(bank.isPresent() ? "Set this cell: " : "Mode ", Tone.DIM), new Span(BatteryBlockEntity.label(mode), mode == dev.nextech.core.energy.StorageMode.BOTH
					? Tone.GOOD : Tone.WARN)), List.of(
					new Button("Normal", "bat:BOTH", mayBattery && mode != dev.nextech.core.energy.StorageMode.BOTH),
					new Button("Charge", "bat:INPUT_ONLY", mayBattery && mode != dev.nextech.core.energy.StorageMode.INPUT_ONLY),
					new Button("Discharge", "bat:OUTPUT_ONLY", mayBattery && mode != dev.nextech.core.energy.StorageMode.OUTPUT_ONLY),
					new Button("Off", "bat:DISABLED", mayBattery && mode != dev.nextech.core.energy.StorageMode.DISABLED)));
			view.text("Charge only keeps a reserve (it takes energy, gives none); discharge only gives without taking.", Tone.DIM);
			permission(view, mayBattery);
			world.ifPresent(w -> bank(view, session, w, e.info().id()));
		} else if (host instanceof dev.nextech.mod.content.energy.PresenceSensorBlockEntity sensor) {
			boolean maySensor = mayConfigure(session, e.info());
			boolean powered = sensor.powered();
			view.line(List.of(new Span("Power ", Tone.DIM), new Span(powered ? "on, " + dev.nextech.mod.content.energy.PresenceSensorBlockEntity.CONSUMPTION
					+ " FE/t" : "NONE (needs " + dev.nextech.mod.content.energy.PresenceSensorBlockEntity.CONSUMPTION + " FE/t): not detecting", powered ? Tone.GOOD : Tone.BAD)));
			// how many, never who
			int n = sensor.count();
			view.line(List.of(new Span("Presence ", Tone.DIM), !powered ? new Span("unknown (off)", Tone.DIM)
					: sensor.present() ? new Span("someone here (" + n + " player" + (n == 1 ? "" : "s") + ")", Tone.ACCENT) : new Span("nobody", Tone.TEXT),
					new Span(sensor.present() ? "  redstone on" : "  redstone off", Tone.DIM)));
			view.line(List.of(new Span("Radius ", Tone.DIM), new Span(sensor.radius() + " blocks", Tone.ACCENT), new Span(" (players only, this dimension)", Tone.DIM)));
			if (maySensor) {
				view.field("radius", "Radius (" + dev.nextech.mod.content.energy.PresenceSensorState.MIN_RADIUS + "-"
						+ dev.nextech.mod.content.energy.PresenceSensorState.MAX_RADIUS + ")", Integer.toString(sensor.radius()), 2);
				view.formButton("Set", "ps:radius", true);
			}
			permission(view, maySensor);
		} else if (host instanceof dev.nextech.mod.content.energy.CircuitBreakerBlockEntity breaker) {
			breaker(view, e.info().id(), breaker, mayConfigure(session, e.info()), settingsView(session));
		} else if (host instanceof ServerBlockEntity server) {
			server(view, server, may, settingsView(session), exposeView(session));
		} else if (host instanceof NetworkBlockEntity n && (n.kind() == NetworkKind.ROUTER || n.kind() == NetworkKind.ACCESS_POINT)) {
			network(view, host);
			view.text("Its network settings are in the Config app.", Tone.DIM);
		} else {
			network(view, host);
			if (Features.of(e.info().typeId()).isEmpty()) {
				view.text("This device has no settings.", Tone.DIM);
			} else {
				permission(view, mayConfigure(session, e.info()));
			}
		}
		features(view, host, mayConfigure(session, e.info()));
		return view;
	}

	/** What a device's type declares (M14): each state and level now, and a button for every value that can be set. */
	private static void features(AppView.Builder view, DeviceHostBlockEntity host, boolean may) {
		for (Feature f : Features.of(host.deviceType().id())) {
			if (f.kind() == Feature.Kind.EVENT) {
				continue; // nothing to show or press; automations can wait for it
			}
			String now = Features.now(host, f);
			view.line(List.of(new Span(RedstoneAutomationApp.button(f.id()) + " ", Tone.DIM), new Span(f.readable() ? now.isEmpty() ? "unknown now" : now : "",
					now.isEmpty() ? Tone.DIM : Tone.ACCENT)), !f.controllable() ? List.of() : f.values().stream()
					.map(v -> new Button(RedstoneAutomationApp.button(v), "feat:" + f.id() + ":" + v, may && !Feature.label(v).equals(now))).toList());
		}
	}

	/**
	 * A server's page (M11): its name, whether laptops may list it, and its access table, with the
	 * buttons to answer requests and revoke grants. Grants and requests are shown by the name the
	 * laptop had and the start of its device id: the id is what is granted, never the name.
	 */
	private static void server(AppView.Builder view, ServerBlockEntity server, boolean may, boolean settings, boolean expose) {
		ServerState state = server.state();
		if (settings) {
			// a form takes most of the window: the name is changed in its own view
			view.line(List.of(new Span("Name ", Tone.DIM), new Span(server.displayName(), Tone.ACCENT)), List.of(new Button("Done", "srv:done", true)));
			permission(view, may);
			view.field("name", "Name (up to " + ServerState.MAX_NAME + ")", state.name(), ServerState.MAX_NAME);
			view.formButton("Rename", "srv:rename", may);
			return;
		}
		if (expose) {
			// M11.3: the owner's devices around the server that have a control not exposed yet
			view.line(List.of(new Span("Expose a control ", Tone.HEADING), new Span(state.controls().size() + "/" + ControlPoint.MAX_POINTS, Tone.DIM)),
					List.of(new Button("Done", "srv:done", true)));
			permission(view, may);
			List<dev.nextech.mod.service.ServerControls.Eligible> eligible = dev.nextech.mod.service.ServerControls.eligible(server);
			for (dev.nextech.mod.service.ServerControls.Eligible e : eligible) {
				List<Button> buttons = new ArrayList<>();
				for (ControlCapability c : e.free()) {
					buttons.add(new Button(c.label(), "srv:expose:" + e.info().id().uuid() + ":" + c.wire(), may && state.controls().size() < ControlPoint.MAX_POINTS));
				}
				for (int i = 0; i < buttons.size(); i += AppView.MAX_BUTTONS) {
					view.line(i > 0 ? List.of(new Span("", Tone.DIM)) : List.of(new Span(PowerMonitorApp.name(e.info()), Tone.TEXT), new Span(" " + Site.where(e.info().location()), Tone.DIM)),
							buttons.subList(i, Math.min(buttons.size(), i + AppView.MAX_BUTTONS)));
				}
			}
			if (eligible.isEmpty()) {
				view.text("None: switches, generators, machines, batteries and breakers of the server's owner", Tone.DIM);
				view.text("within " + Site.RADIUS + " blocks can be exposed (each control once).", Tone.DIM);
			}
			return;
		}
		ServiceAccess access = state.access();
		view.line(List.of(new Span("Name ", Tone.DIM), new Span(server.displayName(), Tone.ACCENT), new Span("  serves Status, Control", Tone.DIM)),
				List.of(new Button("Rename", "srv:settings", may)));
		view.line(List.of(new Span("Listed ", Tone.DIM), new Span(state.discoverable() ? "shown to laptops" : "hidden (reached by address)",
				state.discoverable() ? Tone.GOOD : Tone.WARN)), List.of(new Button(state.discoverable() ? "Hide" : "Show",
				state.discoverable() ? "srv:hide" : "srv:show", may)));
		permission(view, may);
		if (server.owner().isEmpty()) {
			view.text("It has no owner, so it serves nothing.", Tone.WARN);
		}
		long now = server.getLevel() != null ? server.getLevel().getGameTime() : 0;
		List<ServiceAccess.AccessRequest> waiting = access.expire(now).requests();
		view.heading("Waiting requests " + waiting.size() + "/" + ServiceAccess.MAX_REQUESTS);
		for (ServiceAccess.AccessRequest r : waiting) {
			view.line(List.of(new Span(r.name().isEmpty() ? "Laptop" : r.name(), Tone.TEXT), new Span(" " + r.laptop().toString().substring(0, 8), Tone.DIM),
					new Span("  " + PowerMonitorApp.time(Math.max(0, now - r.asked()) / 20) + " ago", Tone.DIM)),
					List.of(new Button("Allow view", "srv:allow:" + r.laptop(), may), new Button("Allow control", "srv:allowctl:" + r.laptop(), may),
							new Button("Deny", "srv:deny:" + r.laptop(), may)));
		}
		if (waiting.isEmpty()) {
			view.text("None.", Tone.DIM);
		}
		view.heading("Allowed laptops " + access.grants().size() + "/" + ServiceAccess.MAX_GRANTS);
		for (ServiceAccess.Grant g : access.grants()) {
			boolean gone = NexTechRuntime.devices().flatMap(d -> d.find(new DeviceId(g.laptop()))).isEmpty();
			boolean control = g.level() == dev.nextech.core.service.AccessLevel.CONTROL;
			view.line(List.of(new Span(g.name().isEmpty() ? "Laptop" : g.name(), Tone.TEXT), new Span(" " + g.laptop().toString().substring(0, 8), Tone.DIM),
					new Span("  " + g.level().name().toLowerCase(Locale.ROOT), control ? Tone.ACCENT : Tone.GOOD), new Span(gone ? "  (laptop gone)" : "", Tone.WARN)),
					List.of(control ? new Button("Make view", "srv:view:" + g.laptop(), may) : new Button("Make control", "srv:control:" + g.laptop(), may),
							new Button("Revoke", "srv:revoke:" + g.laptop(), may)));
		}
		if (access.grants().isEmpty()) {
			view.text("None.", Tone.DIM);
		}
		view.line(List.of(new Span("Control points " + state.controls().size() + "/" + ControlPoint.MAX_POINTS, Tone.HEADING)),
				List.of(new Button("Expose", "srv:exposing", may && state.controls().size() < ControlPoint.MAX_POINTS)));
		for (dev.nextech.core.service.ServiceWire.ControlState c : dev.nextech.mod.service.ServerControls.list(server)) {
			boolean usable = c.availability() == dev.nextech.core.service.ServiceWire.Availability.AVAILABLE;
			view.line(List.of(new Span(c.capability().label() + " ", Tone.DIM), new Span(c.name(), Tone.TEXT), new Span(" " + c.where(), Tone.DIM),
					new Span("  " + c.state(), usable ? Tone.ACCENT : Tone.WARN)), List.of(new Button("Remove", "srv:unexpose:" + c.point(), may)));
		}
		if (state.controls().isEmpty()) {
			view.text("None: laptops with control access can only view.", Tone.DIM);
		}
		view.text("The owner's laptops may view without a grant; control always needs a grant.", Tone.DIM);
		view.text("Status covers the owner's devices within " + Site.RADIUS + " blocks of the server.", Tone.DIM);
		network(view, server);
	}

	/** Changes a server's settings or access table: the owner or an operator only, every id looked up in the table again. */
	private static void server(AppSession session, ServerBlockEntity server, String what, Map<String, String> fields) {
		ServerState state = server.state();
		long now = server.getLevel() != null ? server.getLevel().getGameTime() : 0;
		ServiceAccess access = state.access().expire(now);
		if (what.equals("rename")) {
			String name = ServerState.cleanName(fields.getOrDefault("name", ""));
			session.feedback(server.setState(state.withName(name)) ? (name.isEmpty() ? "Name cleared" : "Renamed to " + name) : "Not stored", true);
			return;
		}
		if (what.equals("settings") || what.equals("done")) {
			String id = server.deviceId().map(d -> d.uuid().toString()).orElse("");
			session.select(what.equals("settings") ? id + SETTINGS : id);
			session.clearFeedback();
			return;
		}
		if (what.equals("exposing")) {
			session.select(server.deviceId().map(d -> d.uuid().toString()).orElse("") + EXPOSE);
			session.clearFeedback();
			return;
		}
		if (what.startsWith("expose:")) {
			// a device of the server's scope now, by its registry record: never a position or a client's word
			String[] p = what.substring(7).split(":", 2); // a feature's name has a colon of its own
			Optional<java.util.UUID> device = p.length == 2 ? canonicalUuid(p[0]) : Optional.empty();
			Optional<ControlCapability> cap = p.length == 2 ? ControlCapability.of(p[1]) : Optional.empty();
			Optional<DeviceInfo> info = device.isPresent() && cap.isPresent() ? dev.nextech.mod.service.ServerControls.exposable(server, device.get(), cap.get())
					: Optional.empty();
			if (info.isEmpty()) {
				session.feedback("That device cannot be exposed (not the owner's, out of range, or no such control)", false);
				return;
			}
			Optional<List<ControlPoint>> next = ControlPoint.add(state.controls(), new ControlPoint(java.util.UUID.randomUUID(), device.get(), cap.get(),
					PowerMonitorApp.name(info.get())));
			if (next.isEmpty()) {
				session.feedback(state.controls().size() >= ControlPoint.MAX_POINTS ? ControlPoint.MAX_POINTS + " controls are exposed already"
						: "That control is exposed already", false);
				return;
			}
			server.setState(state.withControls(next.get()));
			session.feedback("Exposed: " + cap.get().label() + " of " + PowerMonitorApp.name(info.get()), true);
			return;
		}
		if (what.startsWith("unexpose:")) {
			Optional<java.util.UUID> point = canonicalUuid(what.substring(9));
			Optional<List<ControlPoint>> next = point.flatMap(p -> ControlPoint.remove(state.controls(), p));
			if (next.isEmpty()) {
				session.feedback("That control is not exposed", false);
				return;
			}
			server.setState(state.withControls(next.get()));
			session.feedback("Control removed: no laptop can use it now", true);
			return;
		}
		if (what.equals("hide") || what.equals("show")) {
			boolean show = what.equals("show");
			session.feedback(server.setState(state.withDiscoverable(show)) ? (show ? "Laptops may list it" : "Hidden from laptop lists") : "Not stored", true);
			return;
		}
		int colon = what.indexOf(':');
		Optional<java.util.UUID> laptop = colon < 0 ? Optional.empty() : canonicalUuid(what.substring(colon + 1));
		String verb = colon < 0 ? what : what.substring(0, colon);
		if (laptop.isEmpty() || !List.of("allow", "allowctl", "deny", "revoke", "view", "control").contains(verb)) {
			session.feedback("This device does not have that setting", false);
			return;
		}
		Optional<ServiceAccess> next = switch (verb) {
			case "allow" -> access.approve(laptop.get(), dev.nextech.core.service.AccessLevel.VIEW);
			case "allowctl" -> access.approve(laptop.get(), dev.nextech.core.service.AccessLevel.CONTROL);
			case "view" -> access.setLevel(laptop.get(), dev.nextech.core.service.AccessLevel.VIEW);
			case "control" -> access.setLevel(laptop.get(), dev.nextech.core.service.AccessLevel.CONTROL);
			case "deny" -> access.deny(laptop.get());
			default -> access.revoke(laptop.get());
		};
		if (next.isEmpty()) {
			boolean allow = verb.equals("allow") || verb.equals("allowctl");
			session.feedback(verb.equals("revoke") || verb.equals("view") || verb.equals("control") ? "That laptop has no access"
					: allow && access.request(laptop.get()).isPresent() ? ServiceAccess.MAX_GRANTS + " laptops are allowed already: revoke one first"
					: "That request is no longer waiting", false);
			return;
		}
		server.setState(state.withAccess(next.get()));
		session.feedback(switch (verb) {
			case "allow" -> "Allowed: it may view the Status service";
			case "allowctl" -> "Allowed: it may view and use the exposed controls";
			case "view" -> "Changed to view: it can no longer use controls";
			case "control" -> "Changed to control: it may use the exposed controls";
			case "deny" -> "Request denied";
			default -> "Access revoked";
		}, true);
	}

	private static Optional<java.util.UUID> canonicalUuid(String s) {
		try {
			java.util.UUID u = java.util.UUID.fromString(s);
			return u.toString().equals(s) ? Optional.of(u) : Optional.empty();
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

	/** A breaker's trip state (persisted), rating and load now, and the buttons to reset or trip it. */
	private static void breaker(AppView.Builder view, DeviceId id, dev.nextech.mod.content.energy.CircuitBreakerBlockEntity breaker, boolean may,
			boolean settings) {
		Optional<dev.nextech.mod.energy.EnergyWorld> world = NexTechRuntime.energy();
		if (world.isEmpty()) {
			view.text("The energy grid is not running.", Tone.WARN);
			return;
		}
		dev.nextech.mod.energy.BreakerState state = world.get().breakerState(id, dev.nextech.mod.content.energy.CircuitBreakerBlockEntity.STATE);
		dev.nextech.mod.energy.BreakerConfig config = state.settings();
		String policy = config.autoReset() ? "automatic after " + PowerMonitorApp.time(config.delay() / 20) + ", " + config.retries() + " attempts" : "manual";
		if (settings && may) {
			// the settings view: its form needs the room, so only the policy line besides
			view.line(List.of(new Span("Reset ", Tone.DIM), new Span(policy, Tone.ACCENT)), List.of(
					new Button("Manual", "brk:policy:MANUAL", config.autoReset()),
					new Button("Auto", "brk:policy:AUTO", !config.autoReset()),
					new Button("Done", "brk:done", true)));
			view.field("threshold", "Trip FE/t", Long.toString(config.threshold()), 10);
			view.field("delay", "Delay (ticks)", Integer.toString(config.delay()), 5);
			view.field("retries", "Attempts (1-" + dev.nextech.mod.energy.BreakerConfig.MAX_RETRIES + ")", Integer.toString(config.retries()), 2);
			view.formButton("Set", "brk:set", true);
			return;
		}
		long now = breaker.getLevel() == null ? 0 : breaker.getLevel().getServer().overworld().getGameTime();
		String how = !state.tripped() ? "closed" : "TRIPPED " + (state.reason() == dev.nextech.mod.energy.BreakerState.Reason.OVERLOAD
				? "by an overload of " + state.load() + " FE/t" : "by hand") + ", " + PowerMonitorApp.time(Math.max(0, now - state.trippedAt()) / 20) + " ago";
		view.line(List.of(new Span("Breaker ", Tone.DIM), new Span(how, state.tripped() ? Tone.BAD : Tone.GOOD)),
				List.of(new Button(state.tripped() ? "Reset" : "Trip", state.tripped() ? "brk:reset" : "brk:trip", may)));
		int ticks = world.get().node(id).map(n -> world.get().breakerSettings(n).tripTicks()).orElse(breaker.breakerSettings().tripTicks());
		// the load: none while open; -1 = not measured last tick (the grid's fast path: certainly below every limit)
		long load = world.get().node(id).map(n -> world.get().status(n).load()).orElse(-1L);
		view.line(List.of(new Span("Trips at ", Tone.DIM), new Span(config.effectiveThreshold() + " FE/t", Tone.ACCENT),
				new Span(" for " + ticks + " ticks" + (state.config().isEmpty() ? " (server default)" : ""), Tone.DIM)));
		view.line(List.of(new Span("Load ", Tone.DIM), state.tripped() ? new Span("none (open)", Tone.DIM)
				: load >= 0 ? new Span(load + " FE/t", load >= config.effectiveThreshold() ? Tone.BAD : Tone.TEXT)
				: new Span("not measured (certainly below every limit)", Tone.DIM)));
		view.line(List.of(new Span("Reset ", Tone.DIM), new Span(policy, Tone.ACCENT)), List.of(new Button("Settings", "brk:settings", may)));
		if (state.lockedOut()) {
			view.text("LOCKED OUT after " + state.attempts() + " automatic attempts: reset it by hand.", Tone.BAD);
		} else if (state.resetAt() >= 0) {
			view.text("Next automatic attempt in " + PowerMonitorApp.time(Math.max(0, state.resetAt() - now) / 20) + " (" + state.attempts() + " of "
					+ config.retries() + " used); it waits while the overload remains.", Tone.WARN);
		} else if (state.tripped()) {
			view.text("Reset it once the load is lower, or it trips again.", Tone.DIM);
		}
		permission(view, may);
	}

	/** Parses and checks the breaker form: the settings, or why not (as feedback). */
	private static java.util.function.Function<dev.nextech.mod.energy.BreakerConfig, Object> breakerForm(Map<String, String> fields) {
		return base -> {
			long capacity = dev.nextech.mod.config.NexTechConfig.get(dev.nextech.mod.config.NexTechConfig.BREAKER_CAPACITY);
			long max = Math.max(dev.nextech.mod.energy.BreakerConfig.MIN_THRESHOLD, capacity);
			Long threshold = number(fields.get("threshold"));
			Long delay = number(fields.get("delay"));
			Long retries = number(fields.get("retries"));
			if (threshold == null || threshold < dev.nextech.mod.energy.BreakerConfig.MIN_THRESHOLD || threshold > max) {
				return "The trip threshold is " + dev.nextech.mod.energy.BreakerConfig.MIN_THRESHOLD + " to " + max + " FE/t (its capacity)";
			}
			if (delay == null || delay < dev.nextech.mod.energy.BreakerConfig.MIN_DELAY || delay > dev.nextech.mod.energy.BreakerConfig.MAX_DELAY) {
				return "The reset delay is " + dev.nextech.mod.energy.BreakerConfig.MIN_DELAY + " to " + dev.nextech.mod.energy.BreakerConfig.MAX_DELAY + " ticks";
			}
			if (retries == null || retries < dev.nextech.mod.energy.BreakerConfig.MIN_RETRIES || retries > dev.nextech.mod.energy.BreakerConfig.MAX_RETRIES) {
				return "Attempts are " + dev.nextech.mod.energy.BreakerConfig.MIN_RETRIES + " to " + dev.nextech.mod.energy.BreakerConfig.MAX_RETRIES;
			}
			return base.withThreshold(threshold).withTiming((int) (long) delay, (int) (long) retries);
		};
	}

	private static Long number(String text) {
		if (text == null || text.isBlank() || text.strip().length() > 12) {
			return null;
		}
		try {
			return Long.parseLong(text.strip());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/** How a switch or generator follows redstone, and the buttons to change it. */
	private static void redstone(AppView.Builder view, DeviceHostBlockEntity host, boolean may, String on, String off) {
		net.minecraft.world.level.block.state.BlockState state = host.getBlockState();
		if (!state.hasProperty(RedstoneControl.PROPERTY)) {
			return;
		}
		redstone(view, state.getValue(RedstoneControl.PROPERTY), ", input "
				+ (state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED) ? "on" : "off"), may, on, off);
	}

	private static void redstone(AppView.Builder view, RedstoneControl mode, String input, boolean may, String on, String off) {
		view.line(List.of(new Span("Redstone ", Tone.DIM), new Span(mode.label(), mode == RedstoneControl.IGNORE ? Tone.TEXT : Tone.ACCENT),
				new Span(input, Tone.DIM)), List.of(
				new Button("Ignore", "rs:IGNORE", may && mode != RedstoneControl.IGNORE),
				new Button("On", "rs:ON_WHEN_POWERED", may && mode != RedstoneControl.ON_WHEN_POWERED),
				new Button("Off", "rs:OFF_WHEN_POWERED", may && mode != RedstoneControl.OFF_WHEN_POWERED)));
		view.text("On: " + on + " while powered, " + off + " while not. Off: the reverse. A change of the input acts; the last change wins.", Tone.DIM);
	}

	/** The battery's group (docs/BATTERY_BANKS.md §9): its totals, the whole-bank control and the member cells. */
	private static void bank(AppView.Builder view, AppSession session, EnergyWorld world, DeviceId id) {
		bankLine(view, world, id);
		Optional<EnergyWorld.BankView> bank = world.bank(id);
		if (bank.isEmpty()) {
			return;
		}
		List<DeviceId> members = bank.get().members();
		EnergyWorld.BankTarget target = world.bankForAction(id);
		boolean mayAll = members.stream().allMatch(m -> NexTechRuntime.devices().flatMap(d -> d.find(m)).filter(i -> mayConfigure(session, i)).isPresent());
		if (target.refusal() != null) {
			view.text("The whole bank cannot be set now: " + target.refusal() + ".", Tone.WARN);
		} else if (mayAll) {
			String now = bankMode(members);
			String print = ":" + dev.nextech.mod.energy.BankModes.fingerprint(members);
			List<Button> set = new ArrayList<>();
			for (dev.nextech.core.energy.StorageMode m : List.of(dev.nextech.core.energy.StorageMode.BOTH, dev.nextech.core.energy.StorageMode.INPUT_ONLY,
					dev.nextech.core.energy.StorageMode.OUTPUT_ONLY, dev.nextech.core.energy.StorageMode.DISABLED)) {
				String word = switch (m) {
					case BOTH -> "Normal";
					case INPUT_ONLY -> "Charge";
					case OUTPUT_ONLY -> "Discharge";
					case DISABLED -> "Off";
				};
				set.add(new Button(word, "bank:" + m.name() + print, !now.equals(BatteryBlockEntity.label(m))));
			}
			view.line(List.of(new Span("Set whole bank: ", Tone.DIM), new Span(now, Tone.ACCENT)), set);
		}
		members(view, session, world, id, "open:", "");
	}

	/** The line about a battery's group, shared with the Energy app; none for a single battery. */
	static void bankLine(AppView.Builder view, EnergyWorld world, DeviceId id) {
		Optional<EnergyWorld.BankView> bank = world.bank(id);
		if (bank.isPresent()) {
			EnergyWorld.BankView b = bank.get();
			long flow = world.node(id).map(n -> world.status(n).storageNet()).orElse(0L);
			String covers = dev.nextech.mod.energy.BankDescriber.covers(b);
			view.line(List.of(new Span(Character.toUpperCase(covers.charAt(0)) + covers.substring(1) + ": ", Tone.DIM),
					new Span(PowerMonitorApp.fe(b.stored()) + " of " + PowerMonitorApp.fe(b.capacity()) + " (" + dev.nextech.mod.energy.BankDescriber.percent(
							b.stored(), b.capacity()) + "%)", Tone.ACCENT)));
			view.line(List.of(new Span("The bank is ", Tone.DIM), new Span(flow(flow).substring(2), Tone.TEXT)));
		} else {
			dev.nextech.mod.energy.BankDescriber.line(world, id).ifPresent(t -> view.text(Character.toUpperCase(t.charAt(0)) + t.substring(1) + ".", Tone.WARN));
		}
		NexTechRuntime.devices().flatMap(d -> d.states().claims().reclaimedInto(id))
				.ifPresent(c -> view.text("Its charge was reclaimed into claim " + c.toString().substring(0, 8) + "… by an operator.", Tone.WARN));
	}

	/** ", charging +128 FE/t", ", discharging 32 FE/t" or ", idle". */
	static String flow(long net) {
		return net > 0 ? ", charging +" + net + " FE/t" : net < 0 ? ", discharging " + -net + " FE/t" : ", idle";
	}

	/** A bank's cells, each with its own charge and mode, and a button to its page if it is in this laptop's list. */
	static void members(AppView.Builder view, AppSession session, EnergyWorld world, DeviceId self, String action, String suffix) {
		List<DeviceId> members = world.bank(self).map(EnergyWorld.BankView::members).orElse(List.of());
		java.util.Set<DeviceId> listed = new java.util.HashSet<>();
		Site.devices(session.laptop()).forEach(i -> listed.add(i.id()));
		view.heading("Cells of this bank");
		for (DeviceId m : members) {
			Optional<DeviceInfo> info = NexTechRuntime.devices().flatMap(d -> d.find(m));
			if (info.isEmpty() || !(NexTechRuntime.devices().flatMap(d -> d.liveHost(m)).orElse(null) instanceof BatteryBlockEntity b)) {
				continue;
			}
			String charge = b.capabilities().get(NexTechCapabilities.ENERGY_STORAGE).map(x -> PowerMonitorApp.fe(x.stored())).orElse("?");
			boolean here = m.equals(self);
			view.line(List.of(new Span(here ? "▶ " : "  ", Tone.GOOD), new Span(Site.where(info.get().location()), Tone.TEXT),
					new Span("  " + charge + ", " + BatteryBlockEntity.label(b.mode()), Tone.DIM)),
					listed.contains(m) && !here ? List.of(new Button("Open", action + m.uuid() + suffix, true)) : List.of());
		}
	}

	/** The mode of a bank's cells, or "mixed modes". */
	static String bankMode(List<DeviceId> members) {
		java.util.Set<String> modes = new java.util.HashSet<>();
		for (DeviceId m : members) {
			if (NexTechRuntime.devices().flatMap(d -> d.liveHost(m)).orElse(null) instanceof BatteryBlockEntity b) {
				modes.add(BatteryBlockEntity.label(b.mode()));
			}
		}
		return modes.size() == 1 ? modes.iterator().next() : "mixed modes";
	}

	private static void permission(AppView.Builder view, boolean may) {
		if (!may) {
			view.text("Read only: only its owner or an operator can change it.", Tone.WARN);
		}
	}

	private static void network(AppView.Builder view, DeviceHostBlockEntity host) {
		if (!(host instanceof NetworkBlockEntity n)) {
			return;
		}
		Optional<NetworkDeviceInfo> info = NexTechRuntime.network().flatMap(w -> n.deviceId().flatMap(id -> w.engine().info(id)));
		if (n.kind() != NetworkKind.ROUTER) {
			view.line(List.of(new Span("Address ", Tone.DIM), new Span(info.flatMap(NetworkDeviceInfo::address).map(Object::toString)
					.orElse("none"), Tone.ACCENT)));
		}
		if (n.kind().consumption() > 0) {
			view.line(List.of(new Span("Power ", Tone.DIM), new Span(n.hasPower() ? "on, " + n.kind().consumption() + " FE/t" : "NONE (needs "
					+ n.kind().consumption() + " FE/t)", n.hasPower() ? Tone.GOOD : Tone.BAD)));
		}
	}

	/** A short state: what is known, and nothing more. */
	private record Status(String text, Tone tone) {
	}

	private static Status status(AppSession session, Entry e) {
		if (e.info().status() == DeviceStatus.DORMANT) {
			return new Status("unloaded", Tone.DIM);
		}
		if (!e.loaded()) {
			return new Status("missing", Tone.WARN);
		}
		DeviceHostBlockEntity host = e.host().orElseThrow();
		if (host instanceof NetworkBlockEntity n) {
			if (!n.hasPower()) {
				return new Status("NO POWER", Tone.BAD);
			}
			Optional<NetworkDeviceInfo> info = NexTechRuntime.network().flatMap(w -> n.deviceId().flatMap(id -> w.engine().info(id)));
			if (info.isEmpty() || !info.get().online()) {
				return new Status("offline", Tone.WARN);
			}
			Optional<DeviceId> self = session.laptop().deviceId();
			boolean reachable = n == session.laptop() || self.isPresent() && n.kind() != NetworkKind.ROUTER
					&& NexTechRuntime.network().map(w -> w.engine().route(self.get(), n.deviceId().orElseThrow()).reachable()).orElse(false);
			String address = info.get().address().map(a -> " " + a).orElse("");
			return new Status("online" + address + (n.kind() == NetworkKind.ROUTER || reachable ? "" : ", not reachable"),
					reachable || n.kind() == NetworkKind.ROUTER ? Tone.GOOD : Tone.WARN);
		}
		String group = host instanceof BatteryBlockEntity ? NexTechRuntime.energy().map(w -> dev.nextech.mod.energy.BankDescriber.tag(w, e.info().id())).orElse("") : "";
		return new Status("loaded" + (group.isEmpty() ? "" : ", " + group), Tone.GOOD);
	}

	private static String name(Entry e) {
		if (e.host().orElse(null) instanceof LaptopBlockEntity laptop) {
			return "Laptop " + laptop.hostname();
		}
		if (e.host().orElse(null) instanceof ServerBlockEntity server) {
			return server.state().name().isEmpty() ? "Server" : "Server " + server.state().name();
		}
		return PowerMonitorApp.name(e.info());
	}

	// ------------------------------------------------------------------ actions

	@Override
	public void act(AppSession session, String action, Map<String, String> fields) {
		if (action.equals("back")) {
			session.select(null);
			session.clearFeedback();
			return;
		}
		if (action.startsWith("open:")) {
			String id = action.substring(5);
			boolean listed = Site.devices(session.laptop()).stream().anyMatch(i -> i.id().uuid().toString().equals(id) && !isCable(i));
			if (listed) {
				session.select(id);
				session.clearFeedback();
			} else {
				session.feedback("That device is not in this laptop's list", false);
			}
			return;
		}
		Optional<Entry> entry = selected(session);
		if (entry.isEmpty()) {
			session.select(null);
			session.feedback("That device is no longer in this laptop's list", false);
			return;
		}
		if (!entry.get().loaded()) {
			session.feedback("It is not loaded: nothing can be changed now", false);
			return;
		}
		DeviceHostBlockEntity host = entry.get().host().orElseThrow();
		if (action.startsWith("term:") && host instanceof TerminalBlockEntity terminal) {
			if (allowed(session, terminal)) {
				terminal(session, terminal, action.substring(5), fields);
			}
		} else if (action.startsWith("bat:") && host instanceof BatteryBlockEntity battery) {
			if (!mayConfigure(session, entry.get().info())) {
				session.feedback("Only the owner or an operator can change this device", false);
				return;
			}
			dev.nextech.core.energy.StorageMode mode;
			try {
				mode = dev.nextech.core.energy.StorageMode.valueOf(action.substring(4));
			} catch (IllegalArgumentException ex) {
				session.feedback("Unknown battery mode", false);
				return;
			}
			session.feedback(battery.setMode(mode) ? "Battery: " + BatteryBlockEntity.label(mode) : "It already was " + BatteryBlockEntity.label(mode), true);
		} else if (action.startsWith("bank:") && host instanceof BatteryBlockEntity) {
			bankAction(session, entry.get().info().id(), action.substring(5));
		} else if (action.startsWith("rs:") && (host instanceof GeneratorBlockEntity || host instanceof dev.nextech.mod.content.energy.PowerSwitchBlockEntity
				|| host.capabilities().get(NexTechCapabilities.MACHINE).isPresent())) {
			if (!mayConfigure(session, entry.get().info())) {
				session.feedback("Only the owner or an operator can change this device", false);
				return;
			}
			RedstoneControl mode;
			try {
				mode = RedstoneControl.valueOf(action.substring(3));
			} catch (IllegalArgumentException ex) {
				session.feedback("Unknown redstone setting", false);
				return;
			}
			Optional<dev.nextech.api.machine.Machine> machine = host.capabilities().get(NexTechCapabilities.MACHINE);
			boolean changed = machine.isPresent() ? machine.get().setRedstone(dev.nextech.api.machine.RedstoneMode.valueOf(mode.name())) : host instanceof GeneratorBlockEntity
					? dev.nextech.mod.content.energy.GeneratorBlock.setRedstone(host.getLevel(), host.getBlockPos(), mode)
					: dev.nextech.mod.content.energy.PowerSwitchBlock.setRedstone(host.getLevel(), host.getBlockPos(), mode);
			session.feedback(changed ? "Redstone " + mode.label() : "It already was", true);
		} else if ((action.equals("sw:open") || action.equals("sw:close")) && host instanceof dev.nextech.mod.content.energy.PowerSwitchBlockEntity) {
			if (!mayConfigure(session, entry.get().info())) {
				session.feedback("Only the owner or an operator can change this device", false);
				return;
			}
			boolean close = action.equals("sw:close");
			session.feedback(dev.nextech.mod.content.energy.PowerSwitchBlock.setClosed(host.getLevel(), host.getBlockPos(), close)
					? (close ? "Switch closed" : "Switch opened") : "It already was", true);
		} else if ((action.equals("brk:reset") || action.equals("brk:trip")) && host instanceof dev.nextech.mod.content.energy.CircuitBreakerBlockEntity) {
			if (!mayConfigure(session, entry.get().info())) {
				session.feedback("Only the owner or an operator can change this device", false);
				return;
			}
			Optional<dev.nextech.mod.energy.EnergyWorld> world = NexTechRuntime.energy();
			boolean reset = action.equals("brk:reset");
			// the path of a hand on the breaker and of /nextech energy breaker: persisted at once, the grid follows next tick
			dev.nextech.mod.energy.EnergyWorld.ActionResult result = world.isEmpty() ? dev.nextech.mod.energy.EnergyWorld.ActionResult.NOT_A_BREAKER
					: reset ? world.get().resetBreaker(entry.get().info().id()) : world.get().tripBreaker(entry.get().info().id());
			switch (result) {
				case DONE -> session.feedback(reset ? "Breaker reset" : "Breaker tripped", true);
				case UNCHANGED -> session.feedback(reset ? "It was not tripped" : "It already was tripped", true);
				case NOT_A_BREAKER -> session.feedback("The breaker is not in the grid now; try again", false);
			}
		} else if (action.equals("ps:radius") && host instanceof dev.nextech.mod.content.energy.PresenceSensorBlockEntity) {
			if (!mayConfigure(session, entry.get().info())) {
				session.feedback("Only the owner or an operator can change this device", false);
				return;
			}
			Long radius = number(fields.get("radius"));
			if (radius == null || !dev.nextech.mod.content.energy.PresenceSensorState.valid((int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, radius)))) {
				session.feedback("The radius is " + dev.nextech.mod.content.energy.PresenceSensorState.MIN_RADIUS + " to "
						+ dev.nextech.mod.content.energy.PresenceSensorState.MAX_RADIUS + " blocks", false);
				return;
			}
			DeviceId id = entry.get().info().id();
			var states = NexTechRuntime.devices().orElseThrow().states();
			boolean changed = states.get(id, dev.nextech.mod.content.energy.PresenceSensorState.SPEC).radius() != radius;
			if (changed) {
				states.put(id, dev.nextech.mod.content.energy.PresenceSensorState.SPEC, new dev.nextech.mod.content.energy.PresenceSensorState((int) (long) radius));
				((dev.nextech.mod.content.energy.PresenceSensorBlockEntity) host).radiusChanged(); // a new area: a fresh baseline, no event
			}
			session.feedback(changed ? "Radius " + radius + " blocks" : "No change", true);
		} else if ((action.equals("brk:settings") || action.equals("brk:done")) && host instanceof dev.nextech.mod.content.energy.CircuitBreakerBlockEntity) {
			if (!mayConfigure(session, entry.get().info())) {
				session.feedback("Only the owner or an operator can change this device", false);
				return;
			}
			String id = entry.get().info().id().uuid().toString();
			session.select(action.equals("brk:settings") ? id + SETTINGS : id);
			session.clearFeedback();
		} else if ((action.equals("brk:set") || action.startsWith("brk:policy:")) && host instanceof dev.nextech.mod.content.energy.CircuitBreakerBlockEntity) {
			if (!mayConfigure(session, entry.get().info())) {
				session.feedback("Only the owner or an operator can change this device", false);
				return;
			}
			Optional<dev.nextech.mod.energy.EnergyWorld> world = NexTechRuntime.energy();
			if (world.isEmpty()) {
				session.feedback("The energy grid is not running", false);
				return;
			}
			DeviceId id = entry.get().info().id();
			dev.nextech.mod.energy.BreakerConfig base = world.get().breakerState(id, dev.nextech.mod.content.energy.CircuitBreakerBlockEntity.STATE).settings();
			dev.nextech.mod.energy.BreakerConfig next;
			if (action.equals("brk:set")) {
				Object parsed = breakerForm(fields).apply(base);
				if (parsed instanceof String problem) {
					session.feedback(problem, false);
					return;
				}
				next = (dev.nextech.mod.energy.BreakerConfig) parsed;
			} else {
				String policy = action.substring("brk:policy:".length());
				if (!policy.equals("MANUAL") && !policy.equals("AUTO")) {
					session.feedback("Unknown reset policy", false);
					return;
				}
				next = base.withAutoReset(policy.equals("AUTO"));
				if (next.threshold() < dev.nextech.mod.energy.BreakerConfig.MIN_THRESHOLD) {
					next = next.withThreshold(dev.nextech.mod.energy.BreakerConfig.MIN_THRESHOLD); // a server default below the bound
				}
			}
			// the one setter of breaker settings: stored with the trip state, the grid follows at once
			switch (world.get().configureBreaker(id, next)) {
				case DONE -> {
					session.feedback("Breaker settings saved", true);
					if (action.equals("brk:set")) {
						session.select(id.uuid().toString()); // back to the page, which shows them
					}
				}
				case UNCHANGED -> session.feedback("No change", true);
				case NOT_A_BREAKER -> session.feedback("The breaker is not in the grid now; try again", false);
			}
		} else if ((action.equals("gen:enable") || action.equals("gen:disable")) && host instanceof GeneratorBlockEntity generator) {
			if (!mayConfigure(session, entry.get().info())) {
				session.feedback("Only the owner or an operator can change this device", false);
				return;
			}
			boolean on = action.equals("gen:enable");
			session.feedback(generator.setEnabled(on) ? (on ? "Generator enabled" : "Generator disabled") : "It already was", true);
		} else if ((action.equals("machine:on") || action.equals("machine:off")) && host.capabilities().get(NexTechCapabilities.MACHINE).isPresent()) {
			if (!mayConfigure(session, entry.get().info())) {
				session.feedback("Only the owner or an operator can change this device", false);
				return;
			}
			boolean on = action.equals("machine:on");
			session.feedback(host.capabilities().get(NexTechCapabilities.MACHINE).get().setEnabled(on) ? (on ? "Machine switched on" : "Machine switched off")
					: "It already was", true);
		} else if (action.startsWith("feat:")) {
			if (!mayConfigure(session, entry.get().info())) {
				session.feedback("Only the owner or an operator can change this device", false);
				return;
			}
			String[] p = action.split(":", 3);
			Optional<Feature> feature = p.length == 3 ? Features.find(host.deviceType().id(), p[1]) : Optional.empty();
			if (feature.isEmpty()) {
				session.feedback("This device does not have that setting", false);
				return;
			}
			dev.nextech.api.feature.FeatureResult result = Features.set(host, feature.get(), p[2]);
			session.feedback(Character.toUpperCase(result.text().charAt(0)) + result.text().substring(1), result.done());
		} else if (action.startsWith("lap:") && host instanceof LaptopBlockEntity laptop) {
			if (allowed(session, laptop)) {
				laptop(session, laptop, action.substring(4), fields);
			}
		} else if (action.startsWith("srv:") && host instanceof ServerBlockEntity server) {
			if (allowed(session, server)) {
				server(session, server, action.substring(4), fields);
			}
		} else {
			session.feedback("This device does not have that setting", false);
		}
	}

	/** The configuration rule for any device, from its record: an operator, or its owner. */
	/**
	 * "Set whole bank": the bank is resolved here from the open cell and every member's permission is checked
	 * ({@link dev.nextech.mod.energy.BankModes}). What the client sends only says which bank its page showed: if
	 * the bank has changed since, nothing is set.
	 */
	private static void bankAction(AppSession session, DeviceId id, String request) {
		Optional<EnergyWorld> world = NexTechRuntime.energy();
		Optional<dev.nextech.mod.device.DeviceManager> devices = NexTechRuntime.devices();
		int at = request.indexOf(':');
		dev.nextech.core.energy.StorageMode mode;
		try {
			mode = dev.nextech.core.energy.StorageMode.valueOf(at < 0 ? request : request.substring(0, at));
		} catch (IllegalArgumentException e) {
			session.feedback("Unknown battery mode", false);
			return;
		}
		if (world.isEmpty() || devices.isEmpty()) {
			session.feedback("The energy grid is not running", false);
			return;
		}
		if (devices.get().find(id).filter(i -> mayConfigure(session, i)).isEmpty()) {
			session.feedback("Only the owner or an operator can change this device", false);
			return;
		}
		EnergyWorld.BankTarget bank = world.get().bankForAction(id);
		if (bank.refusal() == null && !(at >= 0 && request.substring(at + 1).equals(dev.nextech.mod.energy.BankModes.fingerprint(bank.members())))) {
			session.feedback("The bank has changed (now " + bank.members().size() + " cells): nothing was set, check it and try again", false);
			return;
		}
		dev.nextech.mod.energy.BankModes.Result r = dev.nextech.mod.energy.BankModes.set(world.get(), devices.get(), id, mode, i -> mayConfigure(session, i));
		session.feedback(r.done() ? Character.toUpperCase(r.text().charAt(0)) + r.text().substring(1) : "Nothing was set: " + r.text(), r.done());
	}

	private static boolean mayConfigure(AppSession session, DeviceInfo info) {
		return session.player().hasPermissions(2) || info.owner().filter(session.player().getUUID()::equals).isPresent();
	}

	private static boolean allowed(AppSession session, NetworkBlockEntity host) {
		if (!host.mayConfigure(session.player())) {
			session.feedback("Only the owner or an operator can change this device", false);
			return false;
		}
		return true;
	}

	private static void terminal(AppSession session, TerminalBlockEntity terminal, String what, Map<String, String> fields) {
		if (what.equals("key")) {
			Optional<String> key = TerminalBlockEntity.validKey(fields.getOrDefault("key", ""));
			if (key.isEmpty()) {
				session.feedback("A key has 1-" + WirelessNetworkConfig.MAX_KEY_LENGTH + " characters", false);
				return;
			}
			session.feedback(terminal.setKey(key) ? "Wireless key set" : "Not stored", true);
			return;
		}
		if (what.equals("clearkey")) {
			session.feedback(terminal.setKey(Optional.empty()) ? "Wireless key cleared" : "Not stored", true);
			return;
		}
		String number = what.equals("channel") ? fields.getOrDefault("channel", "") : what.startsWith("channel:") ? what.substring(8) : null;
		if (number == null) {
			session.feedback("Unknown terminal setting", false);
			return;
		}
		int channel;
		try {
			channel = Integer.parseInt(number.strip());
		} catch (NumberFormatException e) {
			channel = -1;
		}
		if (!terminal.setChannel(channel)) {
			session.feedback("A channel is 0 to " + (TerminalState.CHANNELS - 1), false);
			return;
		}
		session.feedback("Redstone channel " + channel, true);
	}

	private static void laptop(AppSession session, LaptopBlockEntity laptop, String what, Map<String, String> fields) {
		if (!what.equals("rename")) {
			session.feedback("Unknown laptop setting", false);
			return;
		}
		Optional<String> name = laptop.rename(fields.getOrDefault("hostname", ""));
		session.feedback(name.map(n -> "Renamed to " + n).orElse("A hostname has 1-" + LaptopState.MAX_HOSTNAME + " characters"), name.isPresent());
	}
}
