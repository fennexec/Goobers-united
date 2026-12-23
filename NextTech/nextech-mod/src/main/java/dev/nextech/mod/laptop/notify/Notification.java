package dev.nextech.mod.laptop.notify;

/**
 * A laptop notification: something an application tells the player, shown as a desktop toast and
 * kept in the notification center. Pure data, no Minecraft types.
 *
 * @param id       unique within its laptop's log, increasing (newer is larger)
 * @param app      the source application's desktop id ({@link #MESSAGES}, or a server app's id):
 *                 clicking the notification opens it
 * @param title    a short title
 * @param body     the text
 * @param severity how it is shown
 * @param time     game time it was created
 * @param target   what to open in the application (for Messages a conversation key), or ""
 */
public record Notification(int id, String app, String title, String body, Severity severity, long time, String target) {
	/** The built-in Messages application's desktop id. */
	public static final String MESSAGES = "local:messages";
	/** The Automate (redstone automation) application's id: automation alerts come from it. */
	public static final String AUTOMATE = "automation";
	/** The built-in Files application's desktop id (M10): received files and transfer results. */
	public static final String FILES = "local:files";
	/** Longest title, characters. */
	public static final int MAX_TITLE = 48;
	/** Longest body, characters. */
	public static final int MAX_BODY = 128;

	/** How a notification is presented. */
	public enum Severity {
		/** An ordinary notification. */
		NORMAL,
		/** Important: stays longer and is marked in red. */
		IMPORTANT;

		/**
		 * Decodes a severity, never failing (an unknown value is ordinary).
		 *
		 * @param ordinal the ordinal
		 * @return the severity
		 */
		public static Severity of(int ordinal) {
			return ordinal == IMPORTANT.ordinal() ? IMPORTANT : NORMAL;
		}
	}

	/** A notification that opens just its application. */
	public Notification(int id, String app, String title, String body, Severity severity, long time) {
		this(id, app, title, body, severity, time, "");
	}

	public Notification {
		app = app == null ? "" : app;
		target = target == null || target.length() > 64 ? "" : target;
		title = cut(title, MAX_TITLE);
		body = cut(body, MAX_BODY);
		severity = severity == null ? Severity.NORMAL : severity;
	}

	private static String cut(String s, int max) {
		if (s == null) {
			return "";
		}
		return s.length() > max ? s.substring(0, max) : s;
	}
}
