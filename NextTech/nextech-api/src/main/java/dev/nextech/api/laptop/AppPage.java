package dev.nextech.api.laptop;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What a {@link LaptopApp} shows: lines of coloured text with buttons on the right, then text fields with the buttons that
 * send them, and one picture at most, such as a map. Texts longer than {@link #MAX_TEXT} are cut; a line wider than the window is cut there.
 *
 * @param title   the window's title
 * @param lines   the lines, top to bottom; longer pages scroll
 * @param fields  the text fields
 * @param submits the buttons under the fields
 * @param picture a picture on the right (API 1.2), or {@link Picture#NONE}
 */
public record AppPage(String title, List<Line> lines, List<Field> fields, List<Button> submits, Picture picture) {
	/** Most lines; the builder leaves out what is over it. */
	public static final int MAX_LINES = 96;
	/** Most pieces of text on a line. */
	public static final int MAX_TEXTS = 8;
	/** Most buttons on a line, and under the fields. */
	public static final int MAX_BUTTONS = 4;
	/** Most fields. */
	public static final int MAX_FIELDS = 4;
	/** Longest text, characters. */
	public static final int MAX_TEXT = 128;
	/** Largest width and height of a picture, pixels. */
	public static final int MAX_PICTURE = 64;
	/** Longest action, characters. */
	public static final int MAX_ACTION = 100;

	/** Colours. They follow the laptop's look. */
	public enum Tone {
		/** Normal. */
		TEXT,
		/** Secondary. */
		DIM,
		/** A heading. */
		HEADING,
		/** Good, green. */
		GOOD,
		/** Low or partly working, amber. */
		WARN,
		/** Failing, red. */
		BAD,
		/** A name or value, blue. */
		ACCENT
	}

	/**
	 * A piece of text.
	 *
	 * @param text the text
	 * @param tone its colour
	 */
	public record Text(String text, Tone tone) {
		/** Checks the parts. */
		public Text {
			Objects.requireNonNull(text, "text");
			Objects.requireNonNull(tone, "tone");
		}
	}

	/**
	 * A button.
	 *
	 * @param label   its label
	 * @param action  what {@link LaptopApp#press} gets, such as {@code open:<device id>}
	 * @param enabled whether it can be pressed
	 */
	public record Button(String label, String action, boolean enabled) {
		/** Checks the parts. */
		public Button {
			Objects.requireNonNull(label, "label");
			if (action.isEmpty() || action.length() > MAX_ACTION) {
				throw new IllegalArgumentException("A button's action has 1 to " + MAX_ACTION + " characters: '" + action + "'");
			}
		}

		/**
		 * A button that can be pressed.
		 *
		 * @param label  its label
		 * @param action its action
		 */
		public Button(String label, String action) {
			this(label, action, true);
		}
	}

	/**
	 * A line.
	 *
	 * @param texts   its texts, from the left
	 * @param buttons its buttons, on the right
	 */
	public record Line(List<Text> texts, List<Button> buttons) {
		/** Checks the limits. */
		public Line {
			texts = atMost(texts, MAX_TEXTS, "texts on a line");
			buttons = atMost(buttons, MAX_BUTTONS, "buttons on a line");
		}
	}

	/**
	 * A text field.
	 *
	 * @param id        names it in {@link LaptopApp#press}
	 * @param label     the words before it
	 * @param value     its text when the page opens
	 * @param maxLength the longest text, 1 to {@link #MAX_TEXT}
	 */
	public record Field(String id, String label, String value, int maxLength) {
		/** Checks the parts. */
		public Field {
			Objects.requireNonNull(label, "label");
			Objects.requireNonNull(value, "value");
			if (id.isEmpty() || id.length() > MAX_ACTION) {
				throw new IllegalArgumentException("A field's id has 1 to " + MAX_ACTION + " characters: '" + id + "'");
			}
			if (maxLength < 1 || maxLength > MAX_TEXT) {
				throw new IllegalArgumentException("Field " + id + ": 1 to " + MAX_TEXT + " characters, not " + maxLength);
			}
		}
	}

	/**
	 * A small picture, such as a map or a plan (API 1.2). NexTech draws it on the right of the page, as large as there is room for,
	 * with square pixels. Lines and their buttons end left of it. Give it few colours and the same content while nothing changes.
	 *
	 * @param width  its width, 0 to {@link #MAX_PICTURE}
	 * @param pixels its colours {@code 0xRRGGBB}, row by row from the upper left; {@link #CLEAR} shows the window behind it
	 */
	public record Picture(int width, List<Integer> pixels) {
		/** No picture. */
		public static final Picture NONE = new Picture(0, List.of());
		/** A pixel that is left out. */
		public static final int CLEAR = -1;

		/** Checks the limits. */
		public Picture {
			pixels = List.copyOf(pixels);
			boolean fits = width == 0 ? pixels.isEmpty() : width > 0 && width <= MAX_PICTURE && !pixels.isEmpty() && pixels.size() % width == 0 && pixels.size() / width <= MAX_PICTURE;
			if (!fits) {
				throw new IllegalArgumentException("A picture has whole rows and at most " + MAX_PICTURE + " x " + MAX_PICTURE + " pixels, not " + pixels.size() + " in rows of " + width);
			}
		}

		/** @return its height */
		public int height() {
			return width == 0 ? 0 : pixels.size() / width;
		}
	}

	/**
	 * A page without a picture.
	 *
	 * @param title   the window's title
	 * @param lines   the lines
	 * @param fields  the text fields
	 * @param submits the buttons under the fields
	 */
	public AppPage(String title, List<Line> lines, List<Field> fields, List<Button> submits) {
		this(title, lines, fields, submits, Picture.NONE);
	}

	/** Checks the limits. */
	public AppPage {
		Objects.requireNonNull(picture, "picture");
		Objects.requireNonNull(title, "title");
		lines = atMost(lines, MAX_LINES, "lines");
		fields = atMost(fields, MAX_FIELDS, "fields");
		submits = atMost(submits, MAX_BUTTONS, "buttons under the fields");
	}

	private static <T> List<T> atMost(List<T> list, int max, String what) {
		if (list.size() > max) {
			throw new IllegalArgumentException("At most " + max + " " + what + ", not " + list.size());
		}
		return List.copyOf(list);
	}

	/**
	 * Whether the page has a button with this action that can be pressed.
	 *
	 * @param action the action
	 * @return whether it does
	 */
	public boolean offers(String action) {
		return submits.stream().anyMatch(b -> b.enabled() && b.action().equals(action))
				|| lines.stream().flatMap(l -> l.buttons().stream()).anyMatch(b -> b.enabled() && b.action().equals(action));
	}

	/**
	 * Starts a page.
	 *
	 * @param title the window's title
	 * @return the builder
	 */
	public static Builder builder(String title) {
		return new Builder(title);
	}

	/** Builds a page from top to bottom. */
	public static final class Builder {
		private final String title;
		private final List<Line> lines = new ArrayList<>();
		private final List<Field> fields = new ArrayList<>();
		private final List<Button> submits = new ArrayList<>();
		private Picture picture = Picture.NONE;

		private Builder(String title) {
			this.title = title;
		}

		/**
		 * Adds a heading.
		 *
		 * @param text the text
		 * @return this
		 */
		public Builder heading(String text) {
			return text(text, Tone.HEADING);
		}

		/**
		 * Adds a line of one colour, with buttons if you like.
		 *
		 * @param text    the text
		 * @param tone    its colour
		 * @param buttons the buttons
		 * @return this
		 */
		public Builder text(String text, Tone tone, Button... buttons) {
			return line(List.of(new Text(text, tone)), List.of(buttons));
		}

		/**
		 * Adds a name and its value, with buttons if you like.
		 *
		 * @param name    the name, dim
		 * @param value   the value
		 * @param tone    the value's colour
		 * @param buttons the buttons
		 * @return this
		 */
		public Builder value(String name, String value, Tone tone, Button... buttons) {
			return line(List.of(new Text(name + " ", Tone.DIM), new Text(value, tone)), List.of(buttons));
		}

		/**
		 * Adds a line.
		 *
		 * @param texts   its texts
		 * @param buttons its buttons
		 * @return this
		 */
		public Builder line(List<Text> texts, List<Button> buttons) {
			Line line = new Line(texts, buttons);
			if (lines.size() < MAX_LINES) {
				lines.add(line);
			}
			return this;
		}

		/**
		 * Adds an empty line.
		 *
		 * @return this
		 */
		public Builder gap() {
			return line(List.of(), List.of());
		}

		/**
		 * Adds a text field at the bottom.
		 *
		 * @param id        its id
		 * @param label     the words before it
		 * @param value     its first text
		 * @param maxLength the longest text
		 * @return this
		 */
		public Builder field(String id, String label, String value, int maxLength) {
			fields.add(new Field(id, label, value, maxLength));
			return this;
		}

		/**
		 * Adds a button under the fields.
		 *
		 * @param button the button
		 * @return this
		 */
		public Builder submit(Button button) {
			submits.add(button);
			return this;
		}

		/**
		 * Shows a picture on the right (API 1.2).
		 *
		 * @param shown the picture
		 * @return this
		 */
		public Builder picture(Picture shown) {
			picture = Objects.requireNonNull(shown, "picture");
			return this;
		}

		/**
		 * Finishes the page.
		 *
		 * @return the page
		 */
		public AppPage build() {
			return new AppPage(title, lines, fields, submits, picture);
		}
	}
}
