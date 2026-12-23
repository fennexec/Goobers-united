package dev.nextech.gametest;

import dev.nextech.client.LaptopScreen;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import org.lwjgl.glfw.GLFW;

/**
 * How a laptop in the hand looks (docs/COMPUTER_SYSTEM.md §2.14): carried, walking, opening and closing, for
 * its player and, on mannequins, for everyone else. {@code NEXTECH_CLIENT_ONLY=hold}.
 */
public final class HandLaptopClientTest implements FabricClientGameTest {
	private static final int Y = -60;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null
				|| System.getenv("NEXTECH_CLIENT_ONLY") != null && !"hold".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("time set noon");
			server.runCommand("fill -20 " + (Y - 2) + " -20 20 " + (Y - 1) + " 20 minecraft:smooth_stone");
			server.runCommand("fill -20 " + Y + " -20 20 " + (Y + 6) + " 20 minecraft:air");
			server.runCommand("setblock 0 " + Y + " 2 nextech:laptop[facing=north]");
			server.runCommand("gamemode survival @a");
			context.waitTicks(10);
			server.runOnServer(s -> {
				LaptopBlockEntity l = (LaptopBlockEntity) s.overworld().getBlockEntity(new BlockPos(0, Y, 2));
				l.setCharge(LaptopBlockEntity.CAPACITY);
				l.rename("roadster");
			});
			server.runCommand("setblock 0 " + Y + " 2 minecraft:air destroy");
			context.waitTicks(3);
			server.runCommand("tp @e[type=item] @p");
			context.waitTicks(20);
			context.getInput().pressKey(options -> options.keyHotbarSlots[0]);
			world.getClientWorld().waitForChunksRender();

			// everyone else's view: shut and open, from three sides
			String[] items = {"nextech:laptop", "nextech:laptop[nextech:laptop_open={}]"};
			for (int i = 0; i < 6; i++) {
				server.runCommand("summon minecraft:mannequin " + (-6 + i * 2.2) + " " + Y + " 8 {Rotation:[" + new int[] {180, 120, 0}[i % 3] + "f,0f],immovable:1b}");
				server.runCommand("item replace entity @e[type=mannequin,sort=nearest,limit=1,x=" + (-6 + i * 2.2) + ",y=" + Y + ",z=8] weapon.mainhand with " + items[i / 3]);
			}
			look(context, server, "-3.8 " + Y + " 4.6 0 14");
			context.waitTicks(30);
			context.takeScreenshot("nextech-hold-1-others-shut");
			look(context, server, "2.8 " + Y + " 4.6 0 14");
			context.takeScreenshot("nextech-hold-1-others-open");

			context.waitTicks(5);
			look(context, server, "0.5 " + Y + " -8 180 -5");
			context.takeScreenshot("nextech-hold-2-first-shut");
			context.getInput().pressKey(options -> options.keyUse);
			for (int i = 0; i < 3; i++) {
				context.waitTicks(i == 0 ? 4 : 3);
				check(context.computeOnClient(c -> c.screen == null), "the screen waits for the lid");
				context.takeScreenshot("nextech-hold-3-first-opening-" + i);
			}
			context.waitTicks(12);
			check(context.computeOnClient(c -> c.screen instanceof LaptopScreen l && l.data().on()), "then it opens");
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(6);
			context.takeScreenshot("nextech-hold-4-first-closing");
			context.waitTicks(20);

			context.runOnClient(c -> c.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
			look(context, server, "0.5 " + Y + " -8 180 -5");
			context.takeScreenshot("nextech-hold-5-third-shut");
			context.getInput().pressKey(options -> options.keyUse);
			for (int i = 0; i < 3; i++) {
				context.waitTicks(i == 0 ? 4 : 3);
				context.takeScreenshot("nextech-hold-6-third-opening-" + i);
			}
			context.waitTicks(12);
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(30);
			context.runOnClient(c -> c.options.setCameraType(CameraType.THIRD_PERSON_BACK));
			look(context, server, "0.5 " + Y + " -14 30 10");
			context.getInput().holdKey(options -> options.keyUp);
			for (int i = 0; i < 3; i++) {
				context.waitTicks(i == 0 ? 10 : 3);
				context.takeScreenshot("nextech-hold-7-walking-" + i);
			}
			context.getInput().releaseKey(options -> options.keyUp);
			context.runOnClient(c -> c.options.setCameraType(CameraType.FIRST_PERSON));
		}
	}

	private static void look(ClientGameTestContext context, TestServerContext server, String where) {
		server.runCommand("tp @p " + where);
		context.waitTicks(10);
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError(what);
		}
	}
}
