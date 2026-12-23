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
