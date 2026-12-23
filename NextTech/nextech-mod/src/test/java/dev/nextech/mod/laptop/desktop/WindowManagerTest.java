package dev.nextech.mod.laptop.desktop;

import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WindowManagerTest {
	/** Records the lifecycle events as "open:x", "close:x", "focus:x" ("focus:-" for the desktop). */
	static final class Log implements WindowManager.Listener {
		final List<String> events = new ArrayList<>();

		@Override
		public void opened(String app) {
			events.add("open:" + app);
		}

		@Override
		public void closed(String app) {
			events.add("close:" + app);
		}

		@Override
		public void focused(@Nullable String app) {
			events.add("focus:" + (app == null ? "-" : app));
		}
	}

	private static List<String> stack(WindowManager wm) {
		return wm.stack().stream().map(WindowManager.Window::app).toList();
	}

	@Test
	void openingFocusesTheNewWindowAndStartsItsSession() {
		Log log = new Log();
		WindowManager wm = new WindowManager(log);
		assertEquals(Optional.empty(), wm.focused());
		assertTrue(wm.open("status"));
		assertEquals(Optional.of("status"), wm.focused());
		assertTrue(wm.running("status"));
		assertEquals(List.of("open:status", "focus:status"), log.events);
	}

	@Test
	void oneWindowPerApplication() {
		Log log = new Log();
		WindowManager wm = new WindowManager(log);
		wm.open("status");
		wm.open("network");
		assertFalse(wm.open("status"), "a running application is focused, not opened twice");
		assertEquals(List.of("network", "status"), stack(wm));
		assertEquals(Optional.of("status"), wm.focused());
		assertEquals(1, log.events.stream().filter("open:status"::equals).count());
	}

	@Test
	void focusingRaisesTheWindow() {
		WindowManager wm = new WindowManager();
		wm.open("a");
		wm.open("b");
		wm.open("c");
		assertTrue(wm.focus("a"));
		assertEquals(List.of("b", "c", "a"), stack(wm));
		assertEquals(Optional.of("a"), wm.focused());
		assertFalse(wm.focus("nope"));
	}

	@Test
	void minimizingPassesTheFocusToTheTopmostShownWindow() {
		Log log = new Log();
		WindowManager wm = new WindowManager(log);
		wm.open("a");
		wm.open("b");
		assertTrue(wm.minimize("b"));
		assertTrue(wm.minimized("b"));
		assertTrue(wm.running("b"), "a minimized window still runs");
		assertEquals(Optional.of("a"), wm.focused());
		wm.minimize("a");
		assertEquals(Optional.empty(), wm.focused(), "nothing shown: the desktop has the focus");
		assertEquals("focus:-", log.events.getLast());
		assertFalse(log.events.contains("close:a"), "minimizing keeps the session");
	}

	@Test
	void restoringShowsAndFocusesTheWindow() {
		WindowManager wm = new WindowManager();
		wm.open("a");
		wm.open("b");
		wm.minimize("a");
		assertTrue(wm.restore("a"));
		assertFalse(wm.minimized("a"));
		assertEquals(Optional.of("a"), wm.focused());
		assertEquals(List.of("b", "a"), stack(wm));
	}

	@Test
	void closingEndsTheSessionAndPassesTheFocus() {
		Log log = new Log();
		WindowManager wm = new WindowManager(log);
		wm.open("a");
		wm.open("b");
		log.events.clear();
		assertTrue(wm.close("b"));
		assertFalse(wm.running("b"));
		assertEquals(List.of("close:b", "focus:a"), log.events);
		assertFalse(wm.close("b"), "closing twice does nothing");
		assertEquals(List.of("close:b", "focus:a"), log.events);
	}

	@Test
	void closingAnUnfocusedWindowKeepsTheFocus() {
		Log log = new Log();
		WindowManager wm = new WindowManager(log);
		wm.open("a");
		wm.open("b");
		log.events.clear();
		wm.close("a");
		assertEquals(Optional.of("b"), wm.focused());
		assertEquals(List.of("close:a"), log.events);
	}

	@Test
	void aLayoutPutsTheSameWindowsBack() {
		WindowManager wm = new WindowManager();
		wm.open("local:status");
		wm.open("power");
		wm.open("devices");
		wm.minimize("power");
		wm.focus("local:status");
		String layout = wm.layout();
		assertEquals("power|1|M|1;devices|2|N|2;local:status|0|N|0", layout);
		Log log = new Log();
		WindowManager back = new WindowManager(log);
		back.restore(layout, a -> true);
		assertEquals(wm.stack(), back.stack());
		assertEquals(Optional.of("local:status"), back.focused());
		assertEquals(List.of("open:local:status", "open:power", "open:devices", "focus:local:status"), log.events);
		assertEquals(layout, back.layout());
		back.open("files");
		assertEquals("files", back.byOpening().getLast().app(), "a new window opens after the restored ones");

		WindowManager without = new WindowManager();
		without.restore(layout, a -> !a.equals("local:status"));
		assertEquals(Optional.of("devices"), without.focused(), "an application no longer offered is left out");
		WindowManager empty = new WindowManager();
		empty.restore("", a -> true);
		assertEquals("", empty.layout());
	}

	@Test
	void aMalformedLayoutIsNeverTrusted() {
		assertEquals(List.of(), WindowManager.parse("a;b|1;c|9|N|0;d|0|X|0;E!|0|N|0;f|0|N|-1;|0|N|0;g|0|N|99999"));
		assertEquals("a|0|N|0", WindowManager.format(WindowManager.parse("a|0|N|7;a|1|M|8")), "one window per application, ranks from 0");
		StringBuilder many = new StringBuilder();
		for (int i = 0; i < 100; i++) {
			many.append("app").append(i).append("|0|N|").append(i).append(';');
		}
		assertEquals(WindowManager.MAX_LAYOUT_WINDOWS, WindowManager.parse(many.toString()).size());
	}

	@Test
	void closeAllEndsEverySession() {
		Log log = new Log();
		WindowManager wm = new WindowManager(log);
		wm.open("a");
		wm.open("b");
		wm.minimize("a");
		log.events.clear();
		wm.closeAll();
		assertTrue(wm.stack().isEmpty());
		assertEquals(Optional.empty(), wm.focused());
		assertEquals(List.of("close:a", "close:b", "focus:-"), log.events);
	}

	@Test
	void taskbarOpensFocusesThenMinimizes() {
		WindowManager wm = new WindowManager();
		wm.taskbar("a");
		assertEquals(Optional.of("a"), wm.focused());
		wm.taskbar("b");
		assertEquals(Optional.of("b"), wm.focused());
		wm.taskbar("a"); // running without focus: focus it
		assertEquals(Optional.of("a"), wm.focused());
		wm.taskbar("a"); // focused: minimize
		assertTrue(wm.minimized("a"));
		assertEquals(Optional.of("b"), wm.focused());
		wm.taskbar("a"); // minimized: restore
		assertFalse(wm.minimized("a"));
		assertEquals(Optional.of("a"), wm.focused());
	}

	@Test
	void cycleSwitchesInTaskbarOrderAndRestores() {
		WindowManager wm = new WindowManager();
		assertEquals(Optional.empty(), wm.cycle());
		wm.open("a");
		wm.open("b");
		wm.open("c");
		wm.minimize("a");
		assertEquals(Optional.of("a"), wm.cycle(), "from c, wrapping to a (restored)");
		assertFalse(wm.minimized("a"));
		assertEquals(Optional.of("b"), wm.cycle());
		assertEquals(Optional.of("c"), wm.cycle());
		wm.showDesktop();
		assertEquals(Optional.empty(), wm.focused());
		assertEquals(Optional.of("a"), wm.cycle(), "from the desktop: the first");
	}

	@Test
	void onlyTheFocusedWindowAcceptsInput() {
		WindowManager wm = new WindowManager();
		wm.open("a");
		wm.open("b");
		assertTrue(wm.accepts("b"));
		assertFalse(wm.accepts("a"));
		wm.minimize("b");
		assertFalse(wm.accepts("b"), "a minimized window takes no input");
		assertTrue(wm.accepts("a"));
		wm.showDesktop();
		assertFalse(wm.accepts("a"));
	}

	@Test
	void showDesktopKeepsEveryWindowRunning() {
		Log log = new Log();
		WindowManager wm = new WindowManager(log);
		wm.open("a");
		wm.open("b");
		wm.showDesktop();
		assertTrue(wm.minimized("a") && wm.minimized("b"));
		assertTrue(log.events.stream().noneMatch(e -> e.startsWith("close:")));
	}

	@Test
	void cascadeSlotsAreReused() {
		WindowManager wm = new WindowManager();
		wm.open("a");
		wm.open("b");
		wm.open("c");
		assertEquals(List.of(0, 1, 2), wm.stack().stream().map(WindowManager.Window::slot).toList());
		wm.close("b");
		wm.open("d");
		assertEquals(1, wm.window("d").orElseThrow().slot(), "the freed slot");
	}

	@Test
	void taskbarOrderIsOpeningOrder() {
		WindowManager wm = new WindowManager();
		wm.open("a");
		wm.open("b");
		wm.focus("a");
		assertEquals(List.of("a", "b"), wm.byOpening().stream().map(WindowManager.Window::app).toList());
	}

	@Test
	void unavailableApplicationsAreClosed() {
		Log log = new Log();
		WindowManager wm = new WindowManager(log);
		wm.open("a");
		wm.open("gone");
		wm.retain(app -> !app.equals("gone"));
		assertFalse(wm.running("gone"));
		assertTrue(log.events.contains("close:gone"));
		assertEquals(Optional.of("a"), wm.focused());
	}

	@Test
	void windowsMoveAndResizeWithinTheDesktop() {
		WindowManager wm = new WindowManager();
		wm.open("a");
		wm.open("b");
		WindowManager.Place cascade = wm.window("a").orElseThrow().place();
		assertTrue(wm.place("a", new WindowManager.Place(20, 30, 200, 100)));
		assertFalse(wm.place("a", new WindowManager.Place(20, 30, 200, 100)), "no change");
		assertFalse(wm.place("nobody", WindowManager.Place.FULL));
		wm.place("b", new WindowManager.Place(900, -50, 1, 5000));
		assertEquals(new WindowManager.Place(WindowManager.DESK_W - WindowManager.MIN_W, 0, WindowManager.MIN_W, WindowManager.DESK_H),
				wm.window("b").orElseThrow().place(), "made to fit");
		wm.minimize("a");
		wm.focus("a");
		assertEquals("b|1|N|1|258|0|150|198;a|0|N|0|20|30|200|100", wm.layout(), "it keeps its place");
		WindowManager back = new WindowManager();
		back.restore(wm.layout(), a -> true);
		assertEquals(wm.layout(), back.layout());
		wm.place("a", null);
		assertEquals(cascade, wm.window("a").orElseThrow().place());
		assertEquals(0, WindowManager.parse("a|0|N|0|1|2|3;a|0|N|0|x|2|3|4;a|0|N|0|1|2|3|-4").size(), "malformed places");
		assertEquals(new WindowManager.Place(0, 0, WindowManager.MIN_W, WindowManager.MIN_H), WindowManager.parse("a|0|N|0|0|0|1|1").getFirst().place());
	}
}
