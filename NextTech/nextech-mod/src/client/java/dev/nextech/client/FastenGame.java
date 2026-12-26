package dev.nextech.client;

import dev.nextech.mod.api.machine.Fastening;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import org.joml.Vector2d;

import java.util.List;

/** A small game with which a part is fastened, on a board of {@link #WIDE} x {@link #HIGH}: everything is done with one mouse button. */
abstract class FastenGame {
	static final int WIDE = 236;
	static final int HIGH = 140;
	/** Ticks something flashes. */
	static final int FLASH = 8;

	static FastenGame of(Fastening kind, long seed) {
		return switch (kind) {
			case PIPES -> new PlugGame(true, seed);
			case WIRES -> new PlugGame(false, seed);
			default -> new BoltGame();
		};
	}

	abstract String hint();

	/** The button goes down. */
	abstract void press(double x, double y);

	/** The mouse moves while the button is down. */
	abstract void drag(double x, double y);

	abstract void release();

	/** Twenty times a second. */
	abstract void tick();

	/** @return how much is done, 0 to 1 */
	abstract float progress();

	/** Where a hand that knows the game would press, move, and let go next. */
	abstract List<Vector2d> next();

	abstract void render(GuiGraphics g, double mouseX, double mouseY, float partial);

	final boolean done() {
		return progress() >= 1;
	}

	static void sound(SoundEvent sound, float pitch, float volume) {
		Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
	}

	/** How far the mouse went around a point, clockwise, as an angle. */
	static double around(double x, double y, double fromX, double fromY, double toX, double toY) {
		if (Math.hypot(fromX - x, fromY - y) < 3 || Math.hypot(toX - x, toY - y) < 3) {
			return 0; // too near to tell
		}
		double angle = Math.atan2(toY - y, toX - x) - Math.atan2(fromY - y, fromX - x);
		angle -= Mth.TWO_PI * Math.round(angle / Mth.TWO_PI);
		return Math.abs(angle) > 2.6 ? 0 : angle;
	}

	/** A round of dots that light up as something is turned tight. */
	static void ring(GuiGraphics g, double x, double y, int radius, float full) {
		for (int i = 0; i < 16; i++) {
			double a = i * Mth.TWO_PI / 16 - Mth.HALF_PI;
			int px = (int) Math.round(x + radius * Math.cos(a));
			int py = (int) Math.round(y + radius * Math.sin(a));
			g.fill(px - 1, py - 1, px + 1, py + 1, full >= 1 ? DevicePanel.GREEN : i < full * 16 ? DevicePanel.AMBER : 0xFF4A4F58);
		}
	}

	/** Something hexagonal, turned: three bars across each other. */
	static void hexagon(GuiGraphics g, double x, double y, float angle, int size, int colour) {
		int half = Math.round(size * 0.577f);
		for (int i = 0; i < 3; i++) {
			g.pose().pushMatrix();
			g.pose().translate((float) x, (float) y);
			g.pose().rotate(angle + i * Mth.PI / 3);
			g.fill(-half, -size, half, size, colour);
			g.pose().popMatrix();
		}
	}

	/** Places on a way around a point, for {@link #next()}. */
	static List<Vector2d> circle(double x, double y, double radius, double turns) {
		int steps = (int) Math.ceil(turns * 8);
		return java.util.stream.IntStream.rangeClosed(0, steps).mapToObj(i -> new Vector2d(x + radius * Math.cos(i * Math.PI / 4), y + radius * Math.sin(i * Math.PI / 4))).toList();
	}
}
