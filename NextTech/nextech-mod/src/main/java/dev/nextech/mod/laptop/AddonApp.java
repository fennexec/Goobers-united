package dev.nextech.mod.laptop;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.laptop.AppContext;
import dev.nextech.api.laptop.AppPage;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.NexTechRuntime;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Another mod's {@link dev.nextech.api.laptop.LaptopApp} as an app of the laptop. It is the only way its code is called: what
 * it throws is logged once and shown as a failed page, its texts are cleaned, and a press is passed on only if its page has
 * that button now. Its actions travel as {@code x:<action>}, so none can be taken for a window request ("close").
 */
public final class AddonApp implements LaptopApp {
	private static final String ACTION = "x:";
	private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();

	private final dev.nextech.api.laptop.LaptopApp app;
	private final String id;
	private final String title;
	private final String icon;
	private final String notifications;

	/**
	 * Reads and checks what the app says about itself, once.
	 *
	 * @param app the app
	 * @throws IllegalArgumentException if something does not fit
	 */
	public AddonApp(dev.nextech.api.laptop.LaptopApp app) {
		this.app = app;
		NamespacedId name = app.id();
		this.id = name.toString();
		this.title = clean(app.title());
		this.icon = app.icon();
		this.notifications = clean(app.notifications());
		if (id.length() > dev.nextech.api.laptop.LaptopApp.MAX_ID || name.namespace().equals("local")) {
			throw new IllegalArgumentException("laptop app " + id + ": at most " + dev.nextech.api.laptop.LaptopApp.MAX_ID
					+ " characters, and your mod's id as the namespace");
		}
		if (title.isEmpty() || title.length() > dev.nextech.api.laptop.LaptopApp.MAX_TITLE) {
			throw new IllegalArgumentException("laptop app " + id + ": a title has 1 to " + dev.nextech.api.laptop.LaptopApp.MAX_TITLE + " characters");
		}
		if (icon.length() > 64) {
			throw new IllegalArgumentException("laptop app " + id + ": an icon id has at most 64 characters");
		}
	}

	@Override
	public String id() {
		return id;
	}

	@Override
	public String title() {
		return title;
	}

	@Override
	public String icon() {
		return icon;
	}

	/** @return what it notifies about, "" if it never does */
	public String notifications() {
		return notifications;
	}

	@Override
	public AppView view(AppSession session) {
		Optional<AppPage> page = page(session);
		if (page.isEmpty()) {
			return AppView.builder(title).feedback("This app failed (the server logged the error)", false).build();
		}
		AppPage p = page.get();
		AppView.Builder view = AppView.builder(clean(p.title()));
		for (AppPage.Line line : p.lines()) {
			view.line(line.texts().stream().map(t -> new AppView.Span(clean(t.text()), tone(t.tone()))).toList(), buttons(line.buttons()));
		}
		p.fields().forEach(f -> view.field(f.id(), clean(f.label()), clean(f.value()), f.maxLength()));
		buttons(p.submits()).forEach(b -> view.formButton(b.label(), b.action(), b.enabled()));
		return view.picture(p.picture()).feedback(session.feedback(), session.feedbackOk()).build();
	}

	@Override
	public void act(AppSession session, String action, Map<String, String> fields) {
		session.clearFeedback();
		Optional<AppPage> page = page(session);
		if (page.isEmpty()) {
			return; // the view says so
		}
		if (!action.startsWith(ACTION) || !page.get().offers(action.substring(ACTION.length()))) {
			session.feedback("That is not possible any more", false);
			return;
		}
		Map<String, String> texts = new HashMap<>();
		for (AppPage.Field f : page.get().fields()) {
			String text = clean(fields.getOrDefault(f.id(), ""));
			texts.put(f.id(), text.length() > f.maxLength() ? text.substring(0, f.maxLength()) : text);
		}
		try {
			app.press(new Context(session), action.substring(ACTION.length()), Map.copyOf(texts));
		} catch (RuntimeException | LinkageError e) {
			failed("press", e);
			session.feedback("That did not work (the server logged the error)", false);
		}
	}

	private Optional<AppPage> page(AppSession session) {
		try {
			return Optional.of(app.page(new Context(session)));
		} catch (RuntimeException | LinkageError e) {
			failed("page", e);
			return Optional.empty();
		}
	}

	private void failed(String what, Throwable e) {
		if (FAILED.add(id + "/" + what)) {
			NexTechLog.MAIN.error("Laptop app {} failed in {} (logged once)", id, what, e);
		}
	}

	private static List<AppView.Button> buttons(List<AppPage.Button> buttons) {
		return buttons.stream().map(b -> new AppView.Button(clean(b.label()), ACTION + b.action(), b.enabled())).toList();
	}

	private static AppView.Tone tone(AppPage.Tone tone) {
		return switch (tone) {
			case TEXT -> AppView.Tone.TEXT;
			case DIM -> AppView.Tone.DIM;
			case HEADING -> AppView.Tone.HEADING;
			case GOOD -> AppView.Tone.GOOD;
			case WARN -> AppView.Tone.WARN;
			case BAD -> AppView.Tone.BAD;
			case ACCENT -> AppView.Tone.ACCENT;
		};
	}

	/**
	 * Removes control characters and Minecraft's formatting marks.
	 *
	 * @param text a text from another mod or a player
	 * @return the text without them
	 */
	public static String clean(String text) {
		return text.replaceAll("[\\p{Cntrl}\u00a7]", "");
	}

	/** One call's context. */
	private record Context(AppSession session) implements AppContext {
		@Override
		public UUID player() {
			return session.player().getUUID();
		}

		@Override
		public String playerName() {
			return session.player().getGameProfile().name();
		}

		@Override
		public DeviceId laptop() {
			return session.laptop().deviceId().orElseThrow(() -> new IllegalStateException("the laptop has no id yet"));
		}

		@Override
		public List<DeviceInfo> devices() {
			return Site.devices(session.laptop());
		}

		@Override
		public boolean mayChange(DeviceId device) {
			Optional<DeviceInfo> info = NexTechRuntime.devices().flatMap(d -> d.find(device));
			return info.isPresent() && (session.player().hasPermissions(2) || info.get().owner().filter(player()::equals).isPresent());
		}

		@Override
		public String state() {
			return session.selection() == null ? "" : session.selection();
		}

		@Override
		public void state(String state) {
			session.select(state);
		}

		@Override
		public void message(String text, boolean good) {
			session.feedback(clean(text), good);
		}
	}
}
