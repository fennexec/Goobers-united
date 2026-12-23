package dev.nextech.mod.laptop;

import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.laptop.AppView.Button;
import dev.nextech.mod.laptop.AppView.Span;
import dev.nextech.mod.laptop.AppView.Tone;
import dev.nextech.mod.laptop.notify.LaptopPrefs;
import dev.nextech.mod.laptop.notify.NotificationLog;
import dev.nextech.mod.laptop.notify.NotificationSources;
import dev.nextech.mod.sync.LaptopScreenPayload;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.server.MinecraftServer;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Settings: the player's own laptop preferences and the laptop's identity. Three pages chosen on
 * its first line: <b>Notify</b> (which notifications pop up as toasts; every notification still
 * goes to the notification center), <b>General</b> (this laptop: name, device id, owner,
 * connection, battery) and <b>System</b> (NexTech OS version, applications, notification storage).
 * Preferences belong to the player, not the laptop ({@link LaptopPrefsSavedData}); every change is
 * one of the actions below, checked here: an unknown key, value or application changes nothing.
 */
public final class SettingsApp implements LaptopApp {
	/** App id. */
	public static final String ID = "settings";
	static final String NOTIFY = "notify";
	static final String GENERAL = "general";
	static final String SYSTEM = "system";

	@Override
	public String id() {
		return ID;
	}

	@Override
	public String title() {
		return "Settings";
	}

	@Override
	public String icon() {
		return AppIcons.SETTINGS;
	}

	private static String page(AppSession session) {
		String s = session.selection();
		return s == null || !(s.equals(GENERAL) || s.equals(SYSTEM)) ? NOTIFY : s;
	}

	private static Optional<MinecraftServer> server(AppSession session) {
		return Optional.ofNullable(session.player().level().getServer());
	}

	private static LaptopPrefs prefs(AppSession session) {
		return server(session).map(s -> LaptopPrefsSavedData.get(s).prefs(session.player().getUUID())).orElse(LaptopPrefs.DEFAULTS);
	}

	@Override
	public AppView view(AppSession session) {
		String page = page(session);
		AppView.Builder view = AppView.builder("Settings");
		// navigation: the current page's button is greyed (labels unlike any app's name or the bell's)
		view.line(List.of(new Span(switch (page) {
			case GENERAL -> "General: this laptop";
			case SYSTEM -> "System information";
			default -> "Notifications: yours, on every laptop";
		}, Tone.HEADING)), List.of(new Button("Notify", "page:" + NOTIFY, !page.equals(NOTIFY)),
				new Button("General", "page:" + GENERAL, !page.equals(GENERAL)), new Button("System", "page:" + SYSTEM, !page.equals(SYSTEM))));
		switch (page) {
			case GENERAL -> general(view, session);
			case SYSTEM -> system(view, session);
			default -> notify(view, prefs(session));
		}
		return view.feedback(session.feedback(), session.feedbackOk()).build();
	}

	private static List<Button> toggle(String action, boolean on) {
		return List.of(new Button("On", action + ":on", !on), new Button("Off", action + ":off", on));
	}

	private static Span state(boolean on, String yes, String no) {
		return new Span(on ? yes : no, on ? Tone.GOOD : Tone.WARN);
	}

	private static void notify(AppView.Builder view, LaptopPrefs p) {
		view.line(List.of(new Span("Pop-ups (toasts)  ", Tone.DIM), new Span("normal ", Tone.TEXT), state(p.normalToasts(), "on", "off")),
				toggle("set:normal", p.normalToasts()));
		view.line(List.of(new Span("                  ", Tone.DIM), new Span("important ", Tone.TEXT), state(p.importantToasts(), "on", "off")),
				toggle("set:important", p.importantToasts()));
		view.line(List.of(new Span("Do not disturb    ", Tone.DIM), new Span(p.dnd() ? "on: no pop-ups" : "off", p.dnd() ? Tone.WARN : Tone.TEXT)),
				toggle("set:dnd", p.dnd()));
		view.line(List.of(new Span("  important ones still pop up ", p.dnd() ? Tone.TEXT : Tone.DIM), state(p.importantInDnd(), "yes", "no")),
				toggle("set:dndimportant", p.importantInDnd()));
		view.heading("Applications");
		for (NotificationSources.Source s : NotificationSources.all()) {
			boolean allowed = p.allows(s.app());
			view.line(List.of(new Span(String.format(Locale.ROOT, "%-9s", s.title()), Tone.TEXT), new Span(s.what() + " ", Tone.DIM),
					state(allowed, "pop up", "muted")), toggle("app:" + s.app(), allowed));
		}
		view.text("Order: app muted, then its type off, then Do not disturb.", Tone.DIM);
		view.text("Nothing is lost: all notifications stay in the bell's list.", Tone.DIM);
	}

	private static void general(AppView.Builder view, AppSession session) {
		LaptopBlockEntity laptop = session.laptop();
		LaptopScreenPayload s = laptop.snapshot(session.player(), false);
		Optional<UUID> owner = Site.owner(laptop);
		view.line(List.of(new Span("Name        ", Tone.DIM), new Span(laptop.hostname(), Tone.GOOD)));
		view.line(List.of(new Span("Device id   ", Tone.DIM), new Span(laptop.deviceId().map(id -> id.uuid().toString()).orElse("not bound yet"),
				Tone.ACCENT)));
		view.line(List.of(new Span("Owner       ", Tone.DIM), new Span(owner.isEmpty() ? "nobody"
				: owner.get().equals(session.player().getUUID()) ? "you" : "another player", Tone.TEXT)));
		view.line(List.of(new Span("Connection  ", Tone.DIM), new Span(s.connection(), s.connection().startsWith("not") ? Tone.BAD : Tone.TEXT)));
		view.line(List.of(new Span("Address     ", Tone.DIM), new Span(s.address(), Tone.ACCENT)));
		int percent = s.capacity() <= 0 ? 0 : (int) (s.stored() * 100 / s.capacity());
		boolean cable = s.gridIn() >= s.draw() && s.gridIn() > 0;
		view.line(List.of(new Span("Battery     ", Tone.DIM), new Span(percent + "%", percent > 50 ? Tone.GOOD : percent > 20 ? Tone.WARN : Tone.BAD),
				new Span(cable ? "  on cable power" : "  on its battery", Tone.DIM)));
		view.gap();
		view.text("Rename it in Status (owner or operator); Devices lists the rest.", Tone.DIM);
	}

	private static void system(AppView.Builder view, AppSession session) {
		String version = FabricLoader.getInstance().getModContainer("nextech").map(c -> c.getMetadata().getVersion().getFriendlyString())
				.orElse("unknown");
		view.line(List.of(new Span("NexTech OS  ", Tone.DIM), new Span(version, Tone.GOOD),
				new Span("  Minecraft " + SharedConstants.getCurrentVersion().name(), Tone.DIM)));
		List<String> apps = new java.util.ArrayList<>(List.of("Status", "Network", "Messages", "Redstone"));
		LaptopApps.all().forEach(a -> apps.add(a.title()));
		view.line(List.of(new Span("Applications ", Tone.DIM), new Span(apps.size() + " installed", Tone.TEXT)));
		view.text("  " + String.join(", ", apps), Tone.TEXT);
		NotificationLog log = session.laptop().notifications();
		view.line(List.of(new Span("Notifications ", Tone.DIM), new Span(log.size() + " of " + NotificationLog.CAPACITY + " kept", Tone.TEXT),
				new Span(", " + log.unread(session.player().getUUID()) + " unread for you", Tone.TEXT)));
		view.text("  kept while the laptop is on; messages stay in the inbox", Tone.DIM);
		boolean custom = !prefs(session).isDefault();
		view.line(List.of(new Span("Preferences  ", Tone.DIM), new Span(custom ? "yours, saved on this server" : "defaults", Tone.TEXT)));
	}

	@Override
	public void act(AppSession session, String action, Map<String, String> fields) {
		session.clearFeedback();
		if (action.startsWith("page:")) {
			String page = action.substring(5);
			if (page.equals(NOTIFY) || page.equals(GENERAL) || page.equals(SYSTEM)) {
				session.select(page);
			}
			return;
		}
		Optional<MinecraftServer> server = server(session);
		int split = action.lastIndexOf(':');
		if (server.isEmpty() || split < 0) {
			session.feedback("Unknown setting", false);
			return;
		}
		String value = action.substring(split + 1);
		if (!value.equals("on") && !value.equals("off")) {
			session.feedback("Unknown setting", false);
			return;
		}
		boolean on = value.equals("on");
		LaptopPrefs p = prefs(session);
		LaptopPrefs next;
		String what;
		String key = action.substring(0, split);
		if (key.startsWith("app:")) {
			String app = key.substring(4);
			Optional<NotificationSources.Source> source = NotificationSources.find(app);
			if (source.isEmpty()) {
				session.feedback("Unknown application", false);
				return;
			}
			next = p.withApp(app, on);
			what = source.get().title() + " pop-ups " + (on ? "allowed" : "muted");
		} else {
			switch (key) {
				case "set:normal" -> {
					next = p.withNormalToasts(on);
					what = "Normal pop-ups " + value;
				}
				case "set:important" -> {
					next = p.withImportantToasts(on);
					what = "Important pop-ups " + value;
				}
				case "set:dnd" -> {
					next = p.withDnd(on);
					what = "Do not disturb " + value;
				}
				case "set:dndimportant" -> {
					next = p.withImportantInDnd(on);
					what = on ? "Important pop-ups pass Do not disturb" : "Do not disturb holds everything back";
				}
				default -> {
					session.feedback("Unknown setting", false);
					return;
				}
			}
		}
		if (!LaptopPrefsSavedData.get(server.get()).put(session.player().getUUID(), next)) {
			session.feedback("Could not save: too many players have preferences", false);
			return;
		}
		session.feedback(what, true);
	}
}
