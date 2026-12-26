package dev.nextech.api.laptop;

import dev.nextech.api.laptop.AppPage.Button;
import dev.nextech.api.laptop.AppPage.Tone;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppPageTest {
	@Test
	void offersOnlyEnabledButtonsOnThePage() {
		AppPage page = AppPage.builder("t").value("Lock", "open", Tone.GOOD, new Button("Close", "close"), new Button("Open", "open", false))
				.submit(new Button("Send", "send")).build();
		assertTrue(page.offers("close") && page.offers("send"));
		assertFalse(page.offers("open"), "disabled");
		assertFalse(page.offers("nope"));
	}

	@Test
	void aPictureHasWholeRowsAndALimit() {
		assertEquals(AppPage.Picture.NONE, AppPage.builder("t").build().picture());
		AppPage.Picture map = new AppPage.Picture(3, List.of(1, 2, 3, 4, 5, AppPage.Picture.CLEAR));
		assertEquals(2, AppPage.builder("t").picture(map).build().picture().height());
		assertThrows(IllegalArgumentException.class, () -> new AppPage.Picture(3, List.of(1, 2)));
		assertThrows(IllegalArgumentException.class, () -> new AppPage.Picture(3, List.of()));
		assertThrows(IllegalArgumentException.class, () -> new AppPage.Picture(65, java.util.Collections.nCopies(65, 0)));
		assertThrows(IllegalArgumentException.class, () -> new AppPage.Picture(1, java.util.Collections.nCopies(65, 0)));
	}

	@Test
	void limitsAreSaidAtOnceAndLongPagesEnd() {
		AppPage.Builder b = AppPage.builder("t");
		for (int i = 0; i < 200; i++) {
			b.text("x", Tone.TEXT);
		}
		assertEquals(AppPage.MAX_LINES, b.build().lines().size());
		Button x = new Button("x", "x");
		assertThrows(IllegalArgumentException.class, () -> AppPage.builder("t").line(List.of(), List.of(x, x, x, x, x)));
		assertThrows(IllegalArgumentException.class, () -> new Button("x", ""));
		assertThrows(IllegalArgumentException.class, () -> new Button("x", "a".repeat(101)));
		assertThrows(IllegalArgumentException.class, () -> new AppPage.Field("id", "l", "", 0));
	}
}
