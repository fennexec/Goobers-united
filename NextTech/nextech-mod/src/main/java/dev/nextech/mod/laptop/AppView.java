package dev.nextech.mod.laptop;

import dev.nextech.api.laptop.AppPage;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * What a laptop application shows: a title, lines of coloured text with buttons, text fields with
 * the buttons that submit them, and a feedback line. Built on the server by the app; the client
 * draws it as it is ({@code AppPanel}) and sends back only which button was pressed and the field
 * texts. Every list and string is bounded on the wire.
 *
 * @param title      the app's heading
 * @param lines      the content, top to bottom
 * @param fields     text inputs (at the bottom of the app)
 * @param formButtons buttons sent with the fields' texts
 * @param feedback   the result of the last action, or empty
 * @param feedbackOk whether that action succeeded
 * @param picture    a picture on the right, or none
 */
public record AppView(String title, List<Line> lines, List<Field> fields, List<Button> formButtons, String feedback, boolean feedbackOk, AppPage.Picture picture) {
	/** Most lines. */
	public static final int MAX_LINES = 96;
	/** Most fields. */
	public static final int MAX_FIELDS = 4;
	/** Most buttons on one line (and in the form). */
	public static final int MAX_BUTTONS = 4;
	/** Longest text. */
	public static final int MAX_TEXT = 128;

	/** How a span is coloured. */
	public enum Tone {
		/** Normal text. */
		TEXT,
		/** Secondary. */
		DIM,
		/** A section heading. */
		HEADING,
		/** Working, enough. */
		GOOD,
		/** Partly working, low. */
		WARN,
		/** Failing. */
		BAD,
		/** Addresses and names. */
		ACCENT
	}

	/**
	 * A piece of text.
	 *
	 * @param text the text
	 * @param tone its colour
	 */
	public record Span(String text, Tone tone) {
	}

	/**
	 * A button. Its action is opaque to the client and checked by the server.
	 *
	 * @param label   the label
	 * @param action  what the app is asked to do
	 * @param enabled whether it can be pressed
	 */
	public record Button(String label, String action, boolean enabled) {
	}

	/**
	 * One line: spans from the left, buttons on the right.
	 *
	 * @param spans   the text
	 * @param buttons the buttons
	 */
	public record Line(List<Span> spans, List<Button> buttons) {
	}

	/**
	 * A text input.
	 *
	 * @param id        sent back with its text
	 * @param label     shown before it
	 * @param value     its initial text
	 * @param maxLength the longest text
	 */
	public record Field(String id, String label, String value, int maxLength) {
	}

	public AppView {
		lines = List.copyOf(lines);
		fields = List.copyOf(fields);
		formButtons = List.copyOf(formButtons);
	}

	/** @return a builder */
	public static Builder builder(String title) {
		return new Builder(title);
	}

	/** Builds a view line by line. */
	public static final class Builder {
		private final String title;
		private final List<Line> lines = new ArrayList<>();
		private final List<Field> fields = new ArrayList<>();
		private final List<Button> form = new ArrayList<>();
		private String feedback = "";
		private boolean ok = true;
		private AppPage.Picture picture = AppPage.Picture.NONE;

		private Builder(String title) {
			this.title = title;
		}

		/** Adds a heading line. */
		public Builder heading(String text) {
			return line(List.of(new Span(text, Tone.HEADING)));
		}

		/** Adds a line of text. */
		public Builder text(String text, Tone tone) {
			return line(List.of(new Span(text, tone)));
		}

		/** Adds an empty line. */
		public Builder gap() {
			return line(List.of());
		}

		/** Adds a line without buttons. */
		public Builder line(List<Span> spans) {
			return line(spans, List.of());
		}

		/** Adds a line. */
		public Builder line(List<Span> spans, List<Button> buttons) {
			if (lines.size() < MAX_LINES) {
				lines.add(new Line(spans, buttons));
			}
			return this;
		}

		/** Adds a text field. */
		public Builder field(String id, String label, String value, int maxLength) {
			fields.add(new Field(id, label, value, maxLength));
			return this;
		}

		/** Adds a button that submits the fields. */
		public Builder formButton(String label, String action, boolean enabled) {
			form.add(new Button(label, action, enabled));
			return this;
		}

		/** Shows a picture. */
		public Builder picture(AppPage.Picture shown) {
			this.picture = shown;
			return this;
		}

		/** Sets the feedback line. */
		public Builder feedback(String text, boolean success) {
			this.feedback = text;
			this.ok = success;
			return this;
		}

		/** @return the view */
		public AppView build() {
			return new AppView(title, lines, fields, form, feedback, ok, picture);
		}
	}

	// ------------------------------------------------------------------ wire format

	/** Writes the view (truncating what is too long). */
	public void write(FriendlyByteBuf buf) {
		utf(buf, title);
		int n = Math.min(lines.size(), MAX_LINES);
		buf.writeVarInt(n);
		for (Line line : lines.subList(0, n)) {
			int s = Math.min(line.spans().size(), 8);
			buf.writeVarInt(s);
			for (Span span : line.spans().subList(0, s)) {
				utf(buf, span.text());
				buf.writeEnum(span.tone());
			}
			buttons(buf, line.buttons());
		}
		int f = Math.min(fields.size(), MAX_FIELDS);
		buf.writeVarInt(f);
		for (Field field : fields.subList(0, f)) {
			utf(buf, field.id());
			utf(buf, field.label());
			utf(buf, field.value());
			buf.writeVarInt(Math.max(1, Math.min(MAX_TEXT, field.maxLength())));
		}
		buttons(buf, formButtons);
		utf(buf, feedback);
		buf.writeBoolean(feedbackOk);
		List<Integer> colours = picture.pixels().stream().distinct().toList(); // each once, then a number for each pixel
		buf.writeVarInt(picture.width());
		if (picture.width() > 0) {
			java.util.Map<Integer, Integer> numbers = new java.util.HashMap<>();
			buf.writeVarInt(picture.height());
			buf.writeVarInt(colours.size());
			for (int colour : colours) {
				numbers.put(colour, numbers.size());
				buf.writeInt(colour);
			}
			picture.pixels().forEach(p -> buf.writeVarInt(numbers.get(p)));
		}
	}

	private static AppPage.Picture readPicture(FriendlyByteBuf buf) {
		int width = count(buf, AppPage.MAX_PICTURE);
		if (width == 0) {
			return AppPage.Picture.NONE;
		}
		int size = width * count(buf, AppPage.MAX_PICTURE);
		int[] colours = new int[count(buf, size)];
		for (int i = 0; i < colours.length; i++) {
			colours[i] = buf.readInt();
		}
		List<Integer> pixels = new ArrayList<>(size);
		for (int i = 0; i < size; i++) {
			pixels.add(colours[count(buf, colours.length - 1)]);
		}
		return new AppPage.Picture(width, pixels);
	}

	/** Reads a view, refusing anything over the bounds. */
	public static AppView read(FriendlyByteBuf buf) {
		String title = buf.readUtf(MAX_TEXT);
		int n = count(buf, MAX_LINES);
		List<Line> lines = new ArrayList<>(n);
		for (int i = 0; i < n; i++) {
			int s = count(buf, 8);
			List<Span> spans = new ArrayList<>(s);
			for (int j = 0; j < s; j++) {
				spans.add(new Span(buf.readUtf(MAX_TEXT), buf.readEnum(Tone.class)));
			}
			lines.add(new Line(spans, readButtons(buf)));
		}
		int f = count(buf, MAX_FIELDS);
		List<Field> fields = new ArrayList<>(f);
		for (int i = 0; i < f; i++) {
			fields.add(new Field(buf.readUtf(MAX_TEXT), buf.readUtf(MAX_TEXT), buf.readUtf(MAX_TEXT), Math.min(MAX_TEXT, buf.readVarInt())));
		}
		List<Button> form = readButtons(buf);
		return new AppView(title, lines, fields, form, buf.readUtf(MAX_TEXT), buf.readBoolean(), readPicture(buf));
	}

	private static void buttons(FriendlyByteBuf buf, List<Button> buttons) {
		int b = Math.min(buttons.size(), MAX_BUTTONS);
		buf.writeVarInt(b);
		for (Button button : buttons.subList(0, b)) {
			utf(buf, button.label());
			utf(buf, button.action());
			buf.writeBoolean(button.enabled());
		}
	}

	private static List<Button> readButtons(FriendlyByteBuf buf) {
		int b = count(buf, MAX_BUTTONS);
		List<Button> out = new ArrayList<>(b);
		for (int i = 0; i < b; i++) {
			out.add(new Button(buf.readUtf(MAX_TEXT), buf.readUtf(MAX_TEXT), buf.readBoolean()));
		}
		return out;
	}

	private static int count(FriendlyByteBuf buf, int max) {
		int n = buf.readVarInt();
		if (n < 0 || n > max) {
			throw new IllegalArgumentException("Laptop app view: " + n + " entries (at most " + max + ")");
		}
		return n;
	}

	private static void utf(FriendlyByteBuf buf, String s) {
		buf.writeUtf(s.length() > MAX_TEXT ? s.substring(0, MAX_TEXT) : s, MAX_TEXT);
	}
}
