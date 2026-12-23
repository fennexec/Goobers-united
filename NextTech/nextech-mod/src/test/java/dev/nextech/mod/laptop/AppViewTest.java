package dev.nextech.mod.laptop;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppViewTest {
	private static AppView roundTrip(AppView view) {
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		view.write(buf);
		return AppView.read(buf);
	}

	@Test
	void aViewSurvivesTheWire() {
		AppView view = AppView.builder("Router")
				.heading("Faces")
				.line(List.of(new AppView.Span("north ", AppView.Tone.TEXT), new AppView.Span("10.0.0.0/24", AppView.Tone.ACCENT)),
						List.of(new AppView.Button("Auto", "face:2:auto", true), new AppView.Button("Set", "face:2:subnet", false)))
				.field("subnet", "Subnet", "10.0.0.0/24", 18)
				.formButton("Rename", "ap:rename", true)
				.feedback("Only the owner or an operator can change this router", false)
				.build();
		assertEquals(view, roundTrip(view));
	}

	@Test
	void tooMuchIsCutOnWriteAndRefusedOnRead() {
		AppView.Builder builder = AppView.builder("x".repeat(500));
		for (int i = 0; i < AppView.MAX_LINES + 20; i++) {
			builder.text("line " + i, AppView.Tone.DIM);
		}
		AppView back = roundTrip(builder.build());
		assertEquals(AppView.MAX_LINES, back.lines().size());
		assertEquals(AppView.MAX_TEXT, back.title().length());

		FriendlyByteBuf forged = new FriendlyByteBuf(Unpooled.buffer());
		forged.writeUtf("t", AppView.MAX_TEXT);
		forged.writeVarInt(AppView.MAX_LINES + 1);
		assertThrows(IllegalArgumentException.class, () -> AppView.read(forged));
	}

	@Test
	void textFromPlayersIsCleaned() {
		assertEquals("Lcab", LaptopText.clean("  L\u00a7ca\u0007b  ", 32)); // the colour sign goes, not the letter after it
		assertTrue(LaptopText.clean("x".repeat(100), 10).length() == 10);
	}
}
