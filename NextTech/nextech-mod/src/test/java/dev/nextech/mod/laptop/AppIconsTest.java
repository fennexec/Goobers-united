package dev.nextech.mod.laptop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** Every laptop application has its own dedicated icon (M12.2), and every icon exists as a 16 × 16 sprite. */
class AppIconsTest {
	@Test
	void everyRegisteredAppHasADedicatedSpriteIcon() {
		LaptopApps.registerBuiltins();
		Set<String> used = new HashSet<>();
		for (LaptopApp app : LaptopApps.all()) {
			assertTrue(AppIcons.isSprite(app.icon()), app.id() + " icon is a sprite, not an item: " + app.icon());
			assertTrue(AppIcons.ALL.contains(app.icon()), app.id() + " icon is one of NexTech's: " + app.icon());
			assertTrue(used.add(app.icon()), app.id() + " shares its icon " + app.icon());
		}
		assertEquals(7, used.size(), "the seven server apps");
	}

	@Test
	void everyIconIsA16By16Png() throws IOException {
		assertEquals(AppIcons.ALL.size(), new HashSet<>(AppIcons.ALL).size(), "no duplicate icon ids");
		for (String icon : AppIcons.ALL) {
			assertTrue(AppIcons.isSprite(icon), icon);
			String path = AppIcons.texturePath(icon);
			try (InputStream in = AppIconsTest.class.getClassLoader().getResourceAsStream(path)) {
				assertNotNull(in, "missing texture " + path);
				byte[] header = in.readNBytes(24);
				assertEquals(0x89, header[0] & 0xFF, path + " is a PNG");
				assertEquals(16, readInt(header, 16), path + " width");
				assertEquals(16, readInt(header, 20), path + " height");
			}
		}
	}

	@Test
	void spriteIdsAreToldApartFromItemIds() {
		assertTrue(AppIcons.isSprite("nextech:app/power"));
		assertTrue(AppIcons.isSprite("othermod:app/x"));
		assertFalse(AppIcons.isSprite("minecraft:compass"));
		assertFalse(AppIcons.isSprite("nextech:app/"));
		assertFalse(AppIcons.isSprite(""));
		assertFalse(AppIcons.isSprite("app/power"));
		assertEquals("assets/nextech/textures/gui/sprites/app/power.png", AppIcons.texturePath("nextech:app/power"));
	}

	private static int readInt(byte[] b, int at) {
		return ((b[at] & 0xFF) << 24) | ((b[at + 1] & 0xFF) << 16) | ((b[at + 2] & 0xFF) << 8) | (b[at + 3] & 0xFF);
	}
}
