package dev.nextech.mod.laptop.notify;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The applications that send notifications, in the order the Settings application lists them. An
 * internal NexTech application that starts notifying adds itself here once ({@link #register}) and
 * gets its own on/off line in Settings; nothing else changes. Other mods' apps come here from
 * {@link dev.nextech.api.laptop.LaptopApp#notifications()}.
 */
public final class NotificationSources {
	/**
	 * A notifying application.
	 *
	 * @param app   its desktop id
	 * @param title its name
	 * @param what  what it notifies about, for Settings
	 */
	public record Source(String app, String title, String what) {
	}

	private static final List<Source> SOURCES = new ArrayList<>(List.of(
			new Source(Notification.MESSAGES, "Messages", "messages from other laptops"),
			new Source(Notification.AUTOMATE, "Automate", "automation alerts"),
			new Source(Notification.FILES, "Files", "received files, transfer results")));

	private NotificationSources() {
	}

	/** Adds a source (once; a known id is ignored). */
	public static synchronized void register(Source source) {
		if (find(source.app()).isEmpty()) {
			SOURCES.add(source);
		}
	}

	/** @return the sources */
	public static synchronized List<Source> all() {
		return List.copyOf(SOURCES);
	}

	/** @return the source with this id */
	public static synchronized Optional<Source> find(String app) {
		return SOURCES.stream().filter(s -> s.app().equals(app)).findFirst();
	}
}
