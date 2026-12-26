package dev.nextech.mod.laptop;

import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.laptop.AppContext;
import dev.nextech.api.laptop.AppPage;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AddonAppTest {
	private static AddonApp app(String namespace, String path, String title, String icon) {
		return new AddonApp(new dev.nextech.api.laptop.LaptopApp() {
			@Override
			public NamespacedId id() {
				return NamespacedId.of(namespace, path);
			}

			@Override
			public String title() {
				return title;
			}

			@Override
			public String icon() {
				return icon;
			}

			@Override
			public AppPage page(AppContext context) {
				return AppPage.builder(title).build();
			}

			@Override
			public void press(AppContext context, String action, Map<String, String> fields) {
			}
		});
	}

	@Test
	void whatDoesNotFitIsRefusedAtTheStart() {
		assertEquals("example:doors", app("example", "doors", "Doors", "").id());
		assertThrows(IllegalArgumentException.class, () -> app("local", "status", "Doors", ""), "NexTech's own windows");
		assertThrows(IllegalArgumentException.class, () -> app("example", "a".repeat(60), "Doors", ""));
		assertThrows(IllegalArgumentException.class, () -> app("example", "doors", "", ""));
		assertThrows(IllegalArgumentException.class, () -> app("example", "doors", "Thirteen chars", ""));
		assertThrows(IllegalArgumentException.class, () -> app("example", "doors", "Doors", "x".repeat(65)));
	}

	@Test
	void aPictureArrivesAsItWasSent() {
		var picture = new AppPage.Picture(2, java.util.List.of(0xFF0000, AppPage.Picture.CLEAR, 0x00FF00, 0xFF0000));
		for (AppView view : new AppView[] {AppView.builder("t").picture(picture).build(), AppView.builder("t").text("x", AppView.Tone.TEXT).build()}) {
			var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
			view.write(buf);
			assertEquals(view, AppView.read(buf));
			assertEquals(0, buf.readableBytes());
		}
	}

	@Test
	void everyLaptopMessageHasRoomForAllApps() {
		int own = 7;
		assertTrue(own + LaptopApps.MAX_ADDON_APPS <= dev.nextech.mod.sync.LaptopScreenPayload.MAX_APPS);
		assertTrue(3 + LaptopApps.MAX_ADDON_APPS <= dev.nextech.mod.laptop.notify.LaptopPrefs.MAX_MUTED);
	}
}
