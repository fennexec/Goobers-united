package dev.nextech.mod.laptop;

import dev.nextech.api.device.DeviceId;
import dev.nextech.core.service.ControlCapability;
import dev.nextech.core.service.SavedServer;
import dev.nextech.core.service.ServiceWire;
import dev.nextech.core.service.StatusReport;
import dev.nextech.core.storage.FileStore;
import dev.nextech.core.storage.StoredFile;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopServices;
import dev.nextech.mod.content.network.ServerBlockEntity;
import dev.nextech.mod.laptop.AppView.Button;
import dev.nextech.mod.laptop.AppView.Span;
import dev.nextech.mod.laptop.AppView.Tone;
import dev.nextech.mod.service.StatusReportFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.UUID;

/**
 * Services (M11.2): finds the servers this laptop can reach, asks them for access and shows their
 * Status service, all through the laptop's service client ({@link LaptopServices}) over real network
 * messages: the server decides every answer, and the app only shows what arrived.
 *
 * <p>Views: Browse (servers listed by discovery, and this laptop's saved servers), Find (a server by
 * address, also a hidden one), a server (its state, this laptop's access, Request access, Save or
 * Forget, Status), Status (the summary page and the device pages, with their age), and Save report
 * (the received status as a record file in this laptop's own Files).
 *
 * <p>The selected server is kept in the session by the server, never taken from a button: a button
 * may only open a server that discovery lists or that is saved. Requests go out only while a view
 * that needs them is open, within the client's limits (one waiting per server, 10 ticks apart).
 */
public final class ServicesApp implements LaptopApp {
	/** App id. */
	public static final String ID = "services";
	/** A shown status page older than this is asked again (while the Status view is open), ticks. */
	public static final int STATUS_REFRESH_TICKS = 100;
	/** A status page older than this is marked stale, ticks. */
	public static final int STALE_TICKS = 200;
	/** A server page asks for the laptop's access again after this, ticks. */
	public static final int INFO_REFRESH_TICKS = 100;

	private static final String FIND = "find";
	private static final String SERVER = "srv:";
	private static final String STATUS = "st:";
	private static final String REPORT = "rep:";
	private static final String CONTROLS = "ctl:";

	@Override
	public String id() {
		return ID;
	}

	@Override
	public String title() {
		return "Services";
	}

	@Override
	public String icon() {
		return AppIcons.SERVICES;
	}

	// ------------------------------------------------------------------ selection

	/** What is selected: a view and, except for Browse and Find, a server and a page. */
	private record Selected(String view, Optional<DeviceId> server, int page) {
	}

	private static Selected selected(AppSession session) {
		String sel = session.selection();
		if (sel == null) {
			return new Selected("", Optional.empty(), 0);
		}
		if (sel.equals(FIND)) {
			return new Selected(FIND, Optional.empty(), 0);
		}
		for (String view : List.of(SERVER, STATUS, REPORT, CONTROLS)) {
			if (sel.startsWith(view)) {
				String[] p = sel.substring(view.length()).split(":");
				Optional<UUID> id = uuid(p[0]);
				int page = p.length > 1 ? Integer.parseInt(p[1]) : 0; // written by this class only
				return id.isEmpty() ? new Selected("", Optional.empty(), 0) : new Selected(view, Optional.of(new DeviceId(id.get())), page);
			}
		}
		return new Selected("", Optional.empty(), 0);
	}

	private static Optional<UUID> uuid(String s) {
		try {
			UUID u = UUID.fromString(s);
			return u.toString().equals(s) ? Optional.of(u) : Optional.empty();
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

	private static Optional<SavedServer> saved(LaptopBlockEntity laptop, DeviceId id) {
		return laptop.state().servers().stream().filter(s -> s.server().equals(id.uuid())).findFirst();
	}

	/** Whether this laptop has any business with a server: saved, reachable now, or asked before. */
	private static boolean known(LaptopBlockEntity laptop, DeviceId id) {
		LaptopServices s = laptop.services();
		return saved(laptop, id).isPresent() || s.lookup(id).isPresent() || s.known(id).isPresent() || s.last(id).isPresent();
	}

	private static long now(LaptopBlockEntity laptop) {
		return laptop.getLevel() != null ? laptop.getLevel().getGameTime() : 0;
	}

	/** The best name this laptop has for a server: its info reply, discovery, or the saved entry. */
	private static String name(LaptopBlockEntity laptop, DeviceId id) {
		LaptopServices s = laptop.services();
		Optional<String> told = s.known(id).map(LaptopServices.Known::name).filter(n -> !n.isEmpty());
		if (told.isPresent()) {
			return told.get();
		}
		return s.lookup(id).map(LaptopServices.Found::name)
				.orElseGet(() -> saved(laptop, id).map(SavedServer::name).filter(n -> !n.isEmpty()).orElse("Server " + id.uuid().toString().substring(0, 8)));
	}

	// ------------------------------------------------------------------ labels

	private record Label(String text, Tone tone) {
	}

	private static Label availability(LaptopServices.Availability a) {
		return switch (a) {
			case ONLINE -> new Label("online", Tone.GOOD);
			case UNREACHABLE -> new Label("online, but not reachable from here", Tone.WARN);
			case OFFLINE -> new Label("offline (unloaded or no power)", Tone.WARN);
			case GONE -> new Label("gone (removed or replaced)", Tone.BAD);
		};
	}

	/** This laptop's access as the server last said it, with the change it saw. */
	static Label access(Optional<LaptopServices.Known> known) {
		if (known.isEmpty()) {
			return new Label("not checked yet", Tone.DIM);
		}
		LaptopServices.Known k = known.get();
		return switch (k.access()) {
			case VIEW -> new Label("view (allowed)", Tone.GOOD);
			case CONTROL -> new Label("control (allowed)", Tone.GOOD);
			case PENDING -> new Label("request pending: the owner decides", Tone.WARN);
			case NONE -> k.previous() == ServiceWire.Access.VIEW || k.previous() == ServiceWire.Access.CONTROL
					? new Label("access revoked", Tone.BAD)
					: k.previous() == ServiceWire.Access.PENDING ? new Label("request denied or expired", Tone.BAD) : new Label("no access", Tone.DIM);
		};
	}

	/** The last request's trouble, if it had any ("" otherwise). */
	private static Optional<Label> trouble(Optional<LaptopServices.Outcome> outcome) {
		if (outcome.isEmpty()) {
			return Optional.empty();
		}
		LaptopServices.Outcome o = outcome.get();
		if (o.operation() == ServiceWire.Operation.CONTROL) {
			return Optional.empty(); // a control outcome is shown with the controls
		}
		return switch (o.kind()) {
			case TIMED_OUT -> Optional.of(new Label("Request timed out: no reply", Tone.WARN));
			case UNDELIVERED -> Optional.of(new Label("Server unavailable (" + o.reason() + ")", Tone.WARN));
			case REPLY -> switch (o.code().orElseThrow()) {
				case UNAVAILABLE -> Optional.of(new Label("Server unavailable: " + o.reason(), Tone.WARN));
				case DENIED -> Optional.of(new Label("Access denied: " + o.reason(), Tone.BAD));
				case BAD -> Optional.of(new Label("Refused: " + o.reason(), Tone.BAD));
				case FULL -> Optional.of(new Label("Not recorded: too many requests wait at this server", Tone.WARN));
				case OK -> o.reason().isEmpty() ? Optional.empty() : Optional.of(new Label(o.reason(), Tone.BAD));
				case GRANTED, PENDING -> Optional.empty();
				case NOT_EXPOSED, TARGET_UNAVAILABLE, TARGET_INVALID, UNSUPPORTED, RATE_LIMITED -> Optional.of(new Label("Refused: " + o.reason(), Tone.BAD));
			};
		};
	}

	private static boolean mayControl(Optional<LaptopServices.Known> known) {
		return known.map(k -> k.access() == ServiceWire.Access.CONTROL).orElse(false);
	}

	/** The player rule for controls (M11.3): only this laptop's owner or an operator controls through it. */
	private static boolean mayOperate(AppSession session) {
		return session.laptop().mayConfigure(session.player());
	}

	/** A value's button label. */
	static String option(ControlCapability cap, String value) {
		return switch (value) {
			case "on_when_powered" -> "On if RS";
			case "off_when_powered" -> "Off if RS";
			default -> Character.toUpperCase(value.charAt(0)) + value.substring(1);
		};
	}

	private static AppView.Builder controls(AppSession session, LaptopBlockEntity laptop, DeviceId id) {
		LaptopServices s = laptop.services();
		long now = now(laptop);
		LaptopServices.Availability av = s.availability(id);
		Optional<LaptopServices.ControlList> list = s.controls(id);
		Optional<LaptopServices.Outcome> last = s.last(id);
		// ask for the list when there is none, it is old, or an operation ended after it (the authoritative state)
		boolean due = list.map(l -> now - l.received() >= STATUS_REFRESH_TICKS || now < l.received()
				|| s.lastControl(id).map(o -> o.tick() >= l.received()).orElse(false)).orElse(true);
		if (av == LaptopServices.Availability.ONLINE && due && !s.waiting(id) && mayControl(s.known(id))) {
			s.request(id, ServiceWire.Operation.CONTROLS, 0);
		}
		AppView.Builder view = AppView.builder(name(laptop, id) + " controls");
		view.line(List.of(new Span("◀ Server", Tone.DIM)), List.of(new Button("Back", "back", true)));
		if (!mayControl(s.known(id))) {
			Label acc = access(s.known(id));
			view.text("No controls: " + (mayView(s.known(id)) ? "this laptop has view access" : acc.text()) + ".", Tone.BAD);
			return view;
		}
		boolean player = mayOperate(session);
		if (!player) {
			view.text("Only this laptop's owner or an operator can use controls through it.", Tone.WARN);
		}
		Optional<String> waiting = s.pendingControl(id);
		if (waiting.isPresent()) {
			view.text("Waiting for the server: " + waiting.get() + "...", Tone.ACCENT);
		} else if (s.lastControl(id).isPresent()) {
			LaptopServices.Outcome o = s.lastControl(id).get();
			if (o.kind() == LaptopServices.Kind.REPLY && o.code().orElseThrow() == ServiceWire.Code.OK) {
				view.text("Done: " + o.reason(), Tone.GOOD);
			} else if (o.kind() == LaptopServices.Kind.REPLY) {
				view.text("Refused (" + o.code().orElseThrow().wire().replace('_', ' ') + "): " + o.reason(), Tone.BAD);
			} else {
				view.text("No answer to \"" + o.detail() + "\": it may not have happened.", Tone.WARN);
			}
		}
		if (list.isEmpty()) {
			view.text(s.waiting(id) ? "Loading..." : av != LaptopServices.Availability.ONLINE ? "No controls: the server is " + availability(av).text() + "."
					: "No list received yet.", s.waiting(id) ? Tone.DIM : Tone.WARN);
			trouble(last).ifPresent(t -> view.text(t.text(), t.tone()));
			return view;
		}
		long age = now - list.get().received();
		boolean stale = age > STALE_TICKS || av != LaptopServices.Availability.ONLINE;
		// M11.4: a list older than the last operation does not show its effect yet: say so, never pair "Done" with the old state
		boolean outdated = s.lastControl(id).map(o -> o.tick() >= list.get().received()).orElse(false);
		view.line(List.of(new Span(stale ? "STALE: updated " + ago(age) : outdated ? "States from before the last operation: refreshing..." : "Updated " + ago(age),
				stale || outdated ? Tone.WARN : Tone.GOOD),
				new Span(av != LaptopServices.Availability.ONLINE ? "  server " + availability(av).text() : "", Tone.DIM)));
		stale = stale || outdated;
		if (list.get().points().isEmpty()) {
			view.text("The owner exposes no controls on this server.", Tone.DIM);
		}
		for (ServiceWire.ControlState c : list.get().points()) {
			boolean usable = c.availability() == ServiceWire.Availability.AVAILABLE;
			view.line(List.of(new Span(c.capability().label() + " ", Tone.DIM), new Span(c.name(), Tone.TEXT), new Span(" " + c.where(), Tone.DIM),
					new Span("  " + (usable ? c.state() : (c.availability() == ServiceWire.Availability.UNAVAILABLE ? "UNAVAILABLE: " : "INVALID: ") + c.state()),
							usable ? Tone.ACCENT : Tone.WARN)));
			List<Button> buttons = new ArrayList<>();
			for (String v : c.capability().options()) {
				buttons.add(new Button(option(c.capability(), v), "do:" + c.point() + ":" + v, usable && player && !stale && waiting.isEmpty() && !s.waiting(id)));
			}
			view.line(List.of(new Span("", Tone.TEXT)), buttons);
		}
		return view;
	}

	private static boolean mayView(Optional<LaptopServices.Known> known) {
		return known.map(k -> k.access() == ServiceWire.Access.VIEW || k.access() == ServiceWire.Access.CONTROL).orElse(false);
	}

	private static String ago(long ticks) {
		long s = Math.max(0, ticks) / 20;
		return s < 120 ? s + "s ago" : s / 60 + " min ago";
	}

	private static Tone tone(StatusReport.Tone t) {
		return switch (t) {
			case TEXT -> Tone.TEXT;
			case DIM -> Tone.DIM;
			case GOOD -> Tone.GOOD;
			case WARN -> Tone.WARN;
			case BAD -> Tone.BAD;
			case ACCENT -> Tone.ACCENT;
		};
	}

	// ------------------------------------------------------------------ views

	@Override
	public AppView view(AppSession session) {
		LaptopBlockEntity laptop = session.laptop();
		Selected sel = selected(session);
		if (sel.server().isPresent() && !known(laptop, sel.server().get())) {
			session.select(null);
			session.feedback("That server is no longer known to this laptop", false);
			sel = selected(session);
		}
		AppView.Builder view = switch (sel.view()) {
			case FIND -> find();
			case SERVER -> server(laptop, sel.server().get());
			case STATUS -> status(laptop, sel.server().get(), sel.page());
			case REPORT -> report(laptop, sel.server().get());
			case CONTROLS -> controls(session, laptop, sel.server().get());
			default -> browse(laptop);
		};
		return view.feedback(session.feedback(), session.feedbackOk()).build();
	}

	private static AppView.Builder browse(LaptopBlockEntity laptop) {
		LaptopServices s = laptop.services();
		AppView.Builder view = AppView.builder("Services");
		List<LaptopServices.Found> found = s.discover();
		view.line(List.of(new Span("Servers this laptop can reach: " + found.size(), Tone.HEADING)), List.of(new Button("Find", "find", true)));
		for (LaptopServices.Found f : found) {
			Label a = access(s.known(f.id()));
			boolean isSaved = saved(laptop, f.id()).isPresent();
			view.line(List.of(new Span(f.name(), Tone.TEXT), new Span(" " + f.address(), Tone.DIM), new Span("  " + ServerBlockEntity.SERVICES, Tone.ACCENT),
					new Span("  " + a.text(), a.tone()), new Span(isSaved ? "  saved" : "", Tone.DIM)), List.of(new Button("Open", "open:" + f.id().uuid(), true)));
		}
		if (found.isEmpty()) {
			view.text("None listed. A hidden server is found by its address (Find).", Tone.DIM);
		}
		List<SavedServer> saved = laptop.state().servers();
		view.heading("Saved servers " + saved.size() + "/" + SavedServer.MAX_SAVED);
		for (SavedServer v : saved) {
			DeviceId id = new DeviceId(v.server());
			Label av = availability(s.availability(id));
			view.line(List.of(new Span(name(laptop, id), Tone.TEXT), new Span("  " + av.text(), av.tone())), List.of(new Button("Open", "open:" + v.server(), true)));
		}
		if (saved.isEmpty()) {
			view.text("None. Open a server and Save it to keep it here.", Tone.DIM);
		}
		return view;
	}

	private static AppView.Builder find() {
		AppView.Builder view = AppView.builder("Find a server");
		view.line(List.of(new Span("◀ Servers", Tone.DIM)), List.of(new Button("Back", "back", true)));
		view.text("Type a server's address (its owner can tell you, also of a hidden one).", Tone.TEXT);
		view.field("address", "Address", "", 15);
		view.formButton("Find", "find:go", true);
		return view;
	}

	private static AppView.Builder server(LaptopBlockEntity laptop, DeviceId id) {
		LaptopServices s = laptop.services();
		long now = now(laptop);
		LaptopServices.Availability av = s.availability(id);
		Optional<LaptopServices.Known> known = s.known(id);
		// ask for this laptop's access while the page is open (not continuously: every INFO_REFRESH_TICKS at most)
		if (av == LaptopServices.Availability.ONLINE && !s.waiting(id) && known.map(k -> now - k.tick() >= INFO_REFRESH_TICKS || now < k.tick()).orElse(true)
				&& s.last(id).map(o -> now - o.tick() >= INFO_REFRESH_TICKS || now < o.tick()).orElse(true)) {
			s.request(id, ServiceWire.Operation.INFO, 0);
		}
		AppView.Builder view = AppView.builder(name(laptop, id));
		view.line(List.of(new Span("◀ Servers", Tone.DIM)), List.of(new Button("Back", "back", true)));
		Label a = availability(av);
		view.line(List.of(new Span("State ", Tone.DIM), new Span(a.text(), a.tone()),
				new Span(s.lookup(id).map(f -> "  " + f.address()).orElse(""), Tone.ACCENT)));
		view.line(List.of(new Span("Services ", Tone.DIM), new Span(ServerBlockEntity.SERVICES, Tone.TEXT)));
		Label acc = access(known);
		view.line(List.of(new Span("Access ", Tone.DIM), new Span(acc.text(), acc.tone()), new Span(s.waiting(id) ? "  (asking...)" : "", Tone.DIM)));
		boolean isSaved = saved(laptop, id).isPresent();
		view.line(List.of(new Span("Saved ", Tone.DIM), new Span(isSaved ? "yes" : "no", Tone.TEXT)),
				List.of(isSaved ? new Button("Forget", "forget", true) : new Button("Save", "save", av == LaptopServices.Availability.ONLINE)));
		trouble(s.last(id)).ifPresent(t -> view.text(t.text(), t.tone()));
		boolean online = av == LaptopServices.Availability.ONLINE;
		boolean mayAsk = online && known.map(k -> k.access() == ServiceWire.Access.NONE).orElse(true);
		view.line(List.of(new Span("", Tone.TEXT)), List.of(new Button("Status", "status", mayView(known)), new Button("Controls", "controls", mayControl(known)),
				new Button("Request access", "access", mayAsk), new Button("Refresh", "info", online)));
		if (mayView(known) && !mayControl(known)) {
			view.text("Controls: not available (this laptop has view access).", Tone.DIM);
		}
		if (!mayView(known)) {
			view.text(known.map(k -> k.access() == ServiceWire.Access.PENDING).orElse(false)
					? "The owner allows or denies the request in their laptop's Devices app."
					: "No access yet: request it, and the server's owner decides.", Tone.DIM);
		}
		return view;
	}

	private static AppView.Builder status(LaptopBlockEntity laptop, DeviceId id, int page) {
		LaptopServices s = laptop.services();
		long now = now(laptop);
		LaptopServices.Availability av = s.availability(id);
		SortedMap<Integer, LaptopServices.CachedPage> pages = s.status(id);
		Optional<LaptopServices.CachedPage> shown = Optional.ofNullable(pages.get(page));
		boolean due = shown.map(p -> now - p.received() >= STATUS_REFRESH_TICKS || now < p.received()).orElse(true);
		if (av == LaptopServices.Availability.ONLINE && due && !s.waiting(id) && mayView(s.known(id))) {
			s.request(id, ServiceWire.Operation.STATUS, page);
		}
		AppView.Builder view = AppView.builder(name(laptop, id) + " status");
		int count = pages.containsKey(0) ? pages.get(0).page().pages() : shown.map(p -> p.page().pages()).orElse(1);
		view.line(List.of(new Span("◀ Server", Tone.DIM), new Span("   page " + (page + 1) + " of " + count, Tone.ACCENT)),
				List.of(new Button("Back", "back", true), new Button("Prev", "page:" + (page - 1), page > 0),
						new Button("Next", "page:" + (page + 1), page + 1 < count), new Button("Report", "report", pages.containsKey(0))));
		Optional<LaptopServices.Outcome> last = s.last(id);
		boolean failedSince = last.isPresent() && shown.isPresent() && last.get().tick() > shown.get().received() && trouble(last).isPresent();
		if (!mayView(s.known(id))) {
			Label acc = access(s.known(id));
			view.text("No status: " + acc.text() + ".", Tone.BAD);
			trouble(last).ifPresent(t -> view.text(t.text(), t.tone()));
			return view;
		}
		if (shown.isEmpty()) {
			view.text(s.waiting(id) ? "Loading..." : av != LaptopServices.Availability.ONLINE ? "No status: the server is " + availability(av).text() + "."
					: "No status received yet.", s.waiting(id) ? Tone.DIM : Tone.WARN);
			trouble(last).ifPresent(t -> view.text(t.text(), t.tone()));
			return view;
		}
		long age = now - shown.get().received();
		boolean stale = age > STALE_TICKS || av != LaptopServices.Availability.ONLINE || failedSince;
		view.line(List.of(new Span(stale ? "STALE: updated " + ago(age) : "Updated " + ago(age), stale ? Tone.WARN : Tone.GOOD),
				new Span(av != LaptopServices.Availability.ONLINE ? "  server " + availability(av).text() : s.waiting(id) ? "  refreshing..." : "", Tone.DIM)));
		if (failedSince) {
			trouble(last).ifPresent(t -> view.text(t.text(), t.tone()));
		}
		StatusReport.Page p = shown.get().page();
		if (page == 0) {
			for (StatusReport.Field f : p.summary()) {
				view.line(List.of(new Span(f.key() + " ", Tone.DIM), new Span(f.value(), tone(f.tone()))));
			}
			view.heading(p.problems().isEmpty() ? "No problems" : "Problems " + (p.problems().size() + p.moreProblems()));
			for (String problem : p.problems()) {
				view.text(problem, Tone.BAD);
			}
			if (p.moreProblems() > 0) {
				view.text(p.moreProblems() + " more not listed", Tone.DIM);
			}
			view.text(p.deviceTotal() + (p.deviceTotal() == 1 ? " device" : " devices") + ": Next for the list.", Tone.DIM);
		} else {
			for (StatusReport.DeviceLine d : p.devices()) {
				view.line(List.of(new Span(d.name(), Tone.TEXT), new Span(" " + d.where(), Tone.DIM), new Span("  " + d.state(), tone(d.tone()))));
			}
		}
		return view;
	}

	private static AppView.Builder report(LaptopBlockEntity laptop, DeviceId id) {
		LaptopServices s = laptop.services();
		AppView.Builder view = AppView.builder("Save report");
		view.line(List.of(new Span("◀ Status", Tone.DIM)), List.of(new Button("Back", "back", true)));
		SortedMap<Integer, LaptopServices.CachedPage> pages = s.status(id);
		view.text(pages.containsKey(0) ? "Saves the status received (" + pages.size() + " page" + (pages.size() == 1 ? "" : "s") + ") to Files."
				: "No status received yet: nothing to save.", pages.containsKey(0) ? Tone.TEXT : Tone.WARN);
		view.field("name", "File name", StatusReportFile.defaultName(name(laptop, id)), StoredFile.MAX_NAME);
		view.formButton("Save", "report:save", pages.containsKey(0));
		return view;
	}

	// ------------------------------------------------------------------ actions

	@Override
	public void act(AppSession session, String action, Map<String, String> fields) {
		LaptopBlockEntity laptop = session.laptop();
		LaptopServices s = laptop.services();
		Selected sel = selected(session);
		if (action.equals("back")) {
			session.clearFeedback();
			switch (sel.view()) {
				case STATUS, REPORT, CONTROLS -> session.select(SERVER + sel.server().orElseThrow().uuid());
				default -> session.select(null);
			}
			return;
		}
		if (action.equals(FIND)) {
			session.select(FIND);
			session.clearFeedback();
			return;
		}
		if (action.equals("find:go")) {
			Optional<LaptopServices.Found> f = s.find(fields.getOrDefault("address", ""));
			if (f.isEmpty()) {
				session.feedback("No server at that address that this laptop can reach", false);
				return;
			}
			session.select(SERVER + f.get().id().uuid());
			session.clearFeedback();
			return;
		}
		if (action.startsWith("open:")) {
			Optional<UUID> id = uuid(action.substring(5));
			// only a server discovery lists now, or one this laptop saved: never a made-up id
			boolean ok = id.isPresent() && (s.discover().stream().anyMatch(f -> f.id().uuid().equals(id.get()))
					|| saved(laptop, new DeviceId(id.get())).isPresent());
			if (!ok) {
				session.feedback("That server is not listed", false);
				return;
			}
			session.select(SERVER + id.get());
			session.clearFeedback();
			return;
		}
		if (sel.server().isEmpty() || !known(laptop, sel.server().get())) {
			session.select(null);
			session.feedback("Open a server first", false);
			return;
		}
		DeviceId id = sel.server().get();
		switch (action) {
			case "access" -> sent(session, s.request(id, ServiceWire.Operation.ACCESS, 0), "Access requested: waiting for the server");
			case "info" -> sent(session, s.request(id, ServiceWire.Operation.INFO, 0), "Asking the server");
			case "save" -> {
				Optional<LaptopServices.Found> f = s.lookup(id);
				if (f.isEmpty()) {
					session.feedback("Only a server this laptop can reach now can be saved", false);
					return;
				}
				Optional<List<SavedServer>> next = SavedServer.add(laptop.state().servers(), new SavedServer(id.uuid(), name(laptop, id), now(laptop)));
				if (next.isEmpty()) {
					session.feedback(saved(laptop, id).isPresent() ? "It is saved already" : SavedServer.MAX_SAVED + " servers are saved: forget one first", false);
					return;
				}
				laptop.setState(laptop.state().withServers(next.get()));
				session.feedback("Saved (this does not give access)", true);
			}
			case "forget" -> {
				Optional<List<SavedServer>> next = SavedServer.remove(laptop.state().servers(), id.uuid());
				if (next.isEmpty()) {
					session.feedback("It is not saved", false);
					return;
				}
				laptop.setState(laptop.state().withServers(next.get()));
				session.feedback("Forgotten", true);
				if (!known(laptop, id)) {
					session.select(null);
				}
			}
			case "status" -> {
				if (!mayView(s.known(id))) {
					session.feedback("This laptop has no access to its Status service", false);
					return;
				}
				session.select(STATUS + id.uuid() + ":0");
				session.clearFeedback();
			}
			case "report" -> {
				if (!sel.view().equals(STATUS)) {
					session.feedback("Open its status first", false);
					return;
				}
				session.select(REPORT + id.uuid());
				session.clearFeedback();
			}
			case "report:save" -> saveReport(session, laptop, id, fields);
			case "controls" -> {
				if (!mayControl(s.known(id))) {
					session.feedback("This laptop has no control access to that server", false);
					return;
				}
				session.select(CONTROLS + id.uuid());
				session.clearFeedback();
			}
			default -> {
				if (action.startsWith("do:") && sel.view().equals(CONTROLS)) {
					operate(session, laptop, id, action.substring(3));
					return;
				}
				if (action.startsWith("page:") && sel.view().equals(STATUS)) {
					int page;
					try {
						page = Integer.parseInt(action.substring(5));
					} catch (NumberFormatException e) {
						page = -1;
					}
					SortedMap<Integer, LaptopServices.CachedPage> pages = s.status(id);
					int count = pages.containsKey(0) ? pages.get(0).page().pages() : StatusReport.MAX_PAGES;
					if (page < 0 || page >= count) {
						session.feedback("No such page", false);
						return;
					}
					session.select(STATUS + id.uuid() + ":" + page);
					session.clearFeedback();
					return;
				}
				session.feedback("Unknown action", false);
			}
		}
	}

	/**
	 * Sends one control operation, after this laptop's own checks: its player is its owner or an
	 * operator, it has CONTROL access as the server last said, and the point and value are in the list
	 * the server sent. The server checks everything again.
	 */
	private static void operate(AppSession session, LaptopBlockEntity laptop, DeviceId id, String arg) {
		LaptopServices s = laptop.services();
		if (!mayOperate(session)) {
			session.feedback("Only this laptop's owner or an operator can use controls through it", false);
			return;
		}
		if (!mayControl(s.known(id))) {
			session.feedback("This laptop has no control access to that server", false);
			return;
		}
		int colon = arg.indexOf(':');
		Optional<UUID> point = colon < 0 ? Optional.empty() : uuid(arg.substring(0, colon));
		String value = colon < 0 ? "" : arg.substring(colon + 1);
		Optional<ServiceWire.ControlState> c = point.flatMap(p -> s.controls(id).flatMap(l -> l.points().stream().filter(x -> x.point().equals(p)).findFirst()));
		if (c.isEmpty() || !c.get().capability().accepts(value)) {
			session.feedback("That control is not listed", false);
			return;
		}
		if (c.get().availability() != ServiceWire.Availability.AVAILABLE) {
			session.feedback("That device is not available now", false);
			return;
		}
		LaptopServices.SendResult r = s.control(session.player(), id, c.get().point(), value, c.get().capability().label() + " " + c.get().name() + ": "
				+ option(c.get().capability(), value));
		if (r == LaptopServices.SendResult.SENT) {
			session.clearFeedback(); // the view shows the request waiting, then its outcome
		} else {
			sent(session, r, "");
		}
	}

	private static void sent(AppSession session, LaptopServices.SendResult r, String ok) {
		switch (r) {
			case SENT -> session.feedback(ok, true);
			case WAITING -> session.feedback("A request to this server is still waiting", false);
			case TOO_SOON -> session.feedback("Wait a moment before asking this server again", false);
			case TOO_MANY -> session.feedback("Too many servers are being asked at once", false);
			case OFF -> session.feedback("The laptop is off", false);
			case NOT_ON_NETWORK -> session.feedback("Not on a network", false);
			case NOT_SENT -> session.feedback("The network could not send it (the server is not reachable)", false);
			case NOT_ALLOWED -> session.feedback("Only this laptop's owner or an operator can use controls through it", false);
		}
	}

	private static void saveReport(AppSession session, LaptopBlockEntity laptop, DeviceId id, Map<String, String> fields) {
		Optional<List<StoredFile.Field>> record;
		try {
			record = StatusReportFile.fields(name(laptop, id), id.uuid(), now(laptop), laptop.services().status(id));
		} catch (IllegalArgumentException e) {
			record = Optional.empty();
		}
		if (record.isEmpty()) {
			session.feedback("No status received yet: nothing to save", false);
			return;
		}
		String name = StoredFile.trim(fields.getOrDefault("name", ""));
		FileStore.Result r = laptop.saveRecord(name, record.get());
		if (!r.done()) {
			session.feedback("Not saved: " + r.refusal(), false);
			return;
		}
		session.select(STATUS + id.uuid() + ":0");
		session.feedback("Saved to Files as " + r.file().get().name(), true);
	}
}
