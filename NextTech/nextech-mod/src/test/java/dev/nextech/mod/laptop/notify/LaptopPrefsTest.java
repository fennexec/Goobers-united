package dev.nextech.mod.laptop.notify;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LaptopPrefsTest {
	static final String M = Notification.MESSAGES;
	static final String A = Notification.AUTOMATE;

	@Test
	void defaultsToastEverything() {
		LaptopPrefs d = LaptopPrefs.DEFAULTS;
		assertTrue(d.normalToasts() && d.importantToasts() && !d.dnd() && d.importantInDnd() && d.muted().isEmpty());
		assertTrue(d.toast(M, false));
		assertTrue(d.toast(A, true));
		assertTrue(d.toast("anything-else", false));
		assertTrue(d.isDefault());
	}

	@Test
	void typeSwitches() {
		LaptopPrefs p = LaptopPrefs.DEFAULTS.withNormalToasts(false);
		assertFalse(p.toast(M, false));
		assertTrue(p.toast(M, true), "important ones are their own switch");
		p = LaptopPrefs.DEFAULTS.withImportantToasts(false);
		assertTrue(p.toast(M, false));
		assertFalse(p.toast(A, true));
	}

	@Test
	void doNotDisturbHoldsBackNormalAndLetsImportantThroughIfAllowed() {
		LaptopPrefs p = LaptopPrefs.DEFAULTS.withDnd(true);
		assertFalse(p.toast(M, false));
		assertTrue(p.toast(A, true), "important ones pass by default");
		p = p.withImportantInDnd(false);
		assertFalse(p.toast(A, true), "unless that is switched off too");
		assertTrue(p.withDnd(false).toast(A, true), "the exception only matters during Do not disturb");
	}

	@Test
	void importantOffWinsOverTheDoNotDisturbException() {
		LaptopPrefs p = LaptopPrefs.DEFAULTS.withDnd(true).withImportantInDnd(true).withImportantToasts(false);
		assertFalse(p.toast(A, true), "type off comes before Do not disturb");
	}

	@Test
	void aMutedApplicationNeverPopsUp() {
		LaptopPrefs p = LaptopPrefs.DEFAULTS.withApp(A, false);
		assertFalse(p.toast(A, true), "muting beats everything, important too");
		assertFalse(p.toast(A, false));
		assertTrue(p.toast(M, false), "other applications unaffected");
		assertFalse(p.allows(A));
		assertTrue(p.withApp(A, true).isDefault(), "allowing it again is back to the defaults");
	}

	@Test
	void mutedSetIsBounded() {
		java.util.Set<String> many = new java.util.HashSet<>();
		for (int i = 0; i < 40; i++) {
			many.add("app" + i);
		}
		many.add("x".repeat(LaptopPrefs.MAX_ID + 1));
		many.add("");
		LaptopPrefs p = new LaptopPrefs(true, true, false, true, many);
		assertEquals(LaptopPrefs.MAX_MUTED, p.muted().size());
		assertTrue(p.muted().stream().allMatch(id -> !id.isEmpty() && id.length() <= LaptopPrefs.MAX_ID));
		assertEquals(Set.of(), new LaptopPrefs(true, true, false, true, null).muted());
	}
}
