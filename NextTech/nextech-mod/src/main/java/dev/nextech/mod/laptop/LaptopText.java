package dev.nextech.mod.laptop;

/** Text cleaning for what players type into laptop apps. */
public final class LaptopText {
	private LaptopText() {
	}

	/**
	 * Removes control and formatting characters, trims and shortens.
	 *
	 * @param text the text
	 * @param max  most characters
	 * @return the cleaned text
	 */
	public static String clean(String text, int max) {
		StringBuilder out = new StringBuilder();
		text.codePoints().filter(c -> !Character.isISOControl(c) && c != '§').forEach(out::appendCodePoint);
		String s = out.toString().strip();
		return s.length() > max ? s.substring(0, max) : s;
	}
}
