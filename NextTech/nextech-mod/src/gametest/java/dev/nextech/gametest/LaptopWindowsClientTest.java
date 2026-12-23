package dev.nextech.gametest;

import dev.nextech.client.LaptopScreen;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.laptop.desktop.WindowManager;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.core.BlockPos;
import org.lwjgl.glfw.GLFW;

/** Moving, resizing and maximizing the laptop's windows with the real mouse. {@code NEXTECH_CLIENT_ONLY=windows}. */
public final class LaptopWindowsClientTest implements FabricClientGameTest {
	private static final int Y = -60;
	private static final BlockPos LAPTOP = new BlockPos(3, Y, 0);
	private static final BlockPos OTHER = new BlockPos(-1, Y, 0);

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null
				|| System.getenv("NEXTECH_CLIENT_ONLY") != null && !"windows".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("time set noon");
			server.runCommand("fill -12 " + (Y - 2) + " -12 12 " + (Y - 1) + " 12 minecraft:smooth_stone");
			server.runCommand("setblock 3 " + Y + " 0 nextech:laptop[facing=north]");
			server.runCommand("setblock -1 " + Y + " 0 nextech:laptop[facing=north]");
			server.runCommand("setblock 1 " + (Y - 1) + " 0 nextech:generator");
			server.runCommand("nextech energy fuel 1 " + (Y - 1) + " 0 2560000");
			server.runCommand("setblock 1 " + Y + " 0 nextech:router");
			context.waitTicks(10);
			server.runCommand("nextech cable place 0 " + Y + " 0");
			server.runCommand("nextech cable place 2 " + Y + " 0");
			context.waitTicks(60);
			server.runOnServer(s -> {
				for (BlockPos p : new BlockPos[] {LAPTOP, OTHER}) {
					LaptopBlockEntity l = (LaptopBlockEntity) s.overworld().getBlockEntity(p);
					l.setCharge(LaptopBlockEntity.CAPACITY);
					check(l.switchOn(), "it starts");
				}
				((LaptopBlockEntity) s.overworld().getBlockEntity(OTHER)).rename("lab");
				((LaptopBlockEntity) s.overworld().getBlockEntity(LAPTOP)).createFile("shopping", "bread");
			});
			context.waitTicks(60);
			String saved = server.computeOnServer(s -> ((LaptopBlockEntity) s.overworld().getBlockEntity(LAPTOP))
					.addContact(s.overworld().getBlockEntity(OTHER) instanceof LaptopBlockEntity l ? l.deviceId().orElseThrow().uuid() : null));
			check(!saved.equals("unreachable"), "a contact: " + saved);
			world.getClientWorld().waitForChunksRender();
			use(context, server);
			launch(context, "Status");
			launch(context, "Power");
			context.waitTicks(25);

			// move by the title, then resize by the corner and the left edge
			int[] w = bounds(context, "power");
			drag(context, w[0] + 60, w[1] + 6, 0, 0);
			check(place(context, "power").equals(new WindowManager.Place(4, 14, 400, 170)), "a click moves nothing: " + place(context, "power"));
			drag(context, w[2] - 2, w[3] - 2, -200, -30);
			check(place(context, "power").equals(new WindowManager.Place(4, 14, 200, 140)), "resized by the corner: " + place(context, "power"));
			w = bounds(context, "power");
			drag(context, w[0] + 60, w[1] + 6, 500, 500);
			check(place(context, "power").equals(new WindowManager.Place(208, 58, 200, 140)), "moved, but not off the desktop: " + place(context, "power"));
			w = bounds(context, "power");
			drag(context, w[0] + 1, w[1] + 60, 20, 0);
			check(place(context, "power").equals(new WindowManager.Place(228, 58, 180, 140)), "its left edge: " + place(context, "power"));
			context.waitTicks(25);
			context.takeScreenshot("nextech-windows-1-moved");
			w = bounds(context, "local:status");
			drag(context, w[0] + 60, w[1] + 6, -20, -20); // a window behind comes to the front and moves at once
			check("local:status".equals(focused(context)), "dragging focuses it");
			w = bounds(context, "local:status");
			drag(context, w[2] - 2, w[3] - 60, -180, 0);
			check(place(context, "local:status").equals(new WindowManager.Place(0, 0, 220, 170)), "its right edge: " + place(context, "local:status"));
			context.takeScreenshot("nextech-windows-2-side-by-side");

			// what a window cuts off cannot be clicked: Send pulse in Redstone, with the window made low
			launch(context, "Redstone");
			int[] pulse = context.computeOnClient(c -> c.screen.children().stream().filter(x -> x instanceof AbstractWidget b && b.getMessage().getString().equals("Send pulse"))
					.map(x -> new int[] {((AbstractWidget) x).getX() + 5, ((AbstractWidget) x).getY() + 14}).findFirst().orElseThrow());
			check(context.computeOnClient(c -> c.screen.getChildAt(pulse[0], pulse[1])).isPresent(), "the button is there");
			w = bounds(context, "local:redstone");
			drag(context, w[0] + 30, w[3] - 2, 0, -150);
			check(context.computeOnClient(c -> c.screen.getChildAt(pulse[0], pulse[1])).isEmpty(), "a cut-off button is not there");
			context.takeScreenshot("nextech-windows-3-cut-off");
			w = bounds(context, "local:redstone");
			click(context, w[2] - 8, w[1] + 6);
			check("local:status".equals(focused(context)), "closed: " + focused(context));
			w = bounds(context, "local:status");
			drag(context, w[0] + 30, w[3] - 2, 0, -90);
			context.takeScreenshot("nextech-windows-3-small");

			// maximize and back: the button, and a double-click on the title
			WindowManager.Place small = place(context, "local:status");
			w = bounds(context, "local:status");
			click(context, w[2] - 22, w[1] + 6);
			check(place(context, "local:status").equals(WindowManager.Place.FULL), "maximized");
			context.takeScreenshot("nextech-windows-4-full");
			w = bounds(context, "local:status");
			click(context, w[0] + 60, w[1] + 6);
			check(place(context, "local:status").equals(WindowManager.Place.FULL), "one click changes nothing");
			context.waitTicks(8);
			cursor(context, w[0] + 60, w[1] + 6);
			for (int i = 0; i < 2; i++) {
				context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
				context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
			}
			context.waitTicks(3);
			check(place(context, "local:status").equals(small), "back where it was: " + place(context, "local:status"));

			String layout = context.computeOnClient(c -> ((LaptopScreen) c.screen).windows().layout());
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(10);
			check(server.computeOnServer(s -> ((LaptopBlockEntity) s.overworld().getBlockEntity(LAPTOP)).desk()).equals(layout), "the laptop keeps the places");
			server.runCommand("tp @p 3.5 " + (Y - 0.9) + " -0.35 0 14");
			context.waitTicks(15);
			context.takeScreenshot("nextech-windows-5-lid");
			server.runOnServer(s -> ((LaptopBlockEntity) s.overworld().getBlockEntity(OTHER)).setDesk("local:files|0|N|0|0|0|200|198;power|1|N|1|210|20|190|120"));
			server.runCommand("tp @p -0.5 " + (Y - 0.9) + " -0.35 0 14");
			context.waitTicks(15);
			context.takeScreenshot("nextech-windows-6-other-lid");

			// a file for a contact that is away
			server.runOnServer(s -> ((LaptopBlockEntity) s.overworld().getBlockEntity(OTHER)).switchOff("test"));
			use(context, server);
			context.waitTicks(20);
			check(context.computeOnClient(c -> ((LaptopScreen) c.screen).windows().layout()).equals(layout), "the same places again");
			launch(context, "Files");
			context.waitTicks(25);
			press(context, "Open");
			context.waitTicks(25);
			press(context, "Send");
			context.waitTicks(25);
			press(context, "Pick");
			context.takeScreenshot("nextech-windows-7-send-away");
			pressLast(context, "Send");
			context.waitTicks(25);
			context.takeScreenshot("nextech-windows-8-waiting");
			server.runOnServer(s -> ((LaptopBlockEntity) s.overworld().getBlockEntity(OTHER)).switchOn());
			context.waitTicks(120);
			check(server.computeOnServer(s -> ((LaptopBlockEntity) s.overworld().getBlockEntity(OTHER)).state().files().size()) == 1, "it arrived");
			context.takeScreenshot("nextech-windows-9-delivered");
		}
	}

	private static WindowManager.Place place(ClientGameTestContext context, String app) {
		return context.computeOnClient(c -> ((LaptopScreen) c.screen).windows().window(app).orElseThrow().place());
	}

	private static String focused(ClientGameTestContext context) {
		return context.computeOnClient(c -> ((LaptopScreen) c.screen).windows().focused().orElse(""));
	}

	private static int[] bounds(ClientGameTestContext context, String app) {
		return context.computeOnClient(c -> ((LaptopScreen) c.screen).windowBounds(app).orElseThrow());
	}

	private static void cursor(ClientGameTestContext context, int x, int y) {
		double scale = context.computeOnClient(c -> (double) c.getWindow().getGuiScale());
		context.getInput().setCursorPos((x + 0.5) * scale, (y + 0.5) * scale);
		context.waitTick();
	}

	private static void drag(ClientGameTestContext context, int x, int y, int dx, int dy) {
		context.waitTicks(8); // no double-click with the one before
		cursor(context, x, y);
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTick();
		for (int i = 1; i <= 4; i++) {
			cursor(context, Math.max(0, x + dx * i / 4), Math.max(0, y + dy * i / 4));
		}
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
	}

	private static void click(ClientGameTestContext context, int x, int y) {
		cursor(context, x, y);
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTick();
	}

	private static void click(ClientGameTestContext context, AbstractWidget b) {
		click(context, b.getX() + b.getWidth() / 2, b.getY() + b.getHeight() / 2);
		context.waitTicks(3);
	}

	private static void press(ClientGameTestContext context, String label) {
		click(context, context.computeOnClient(c -> c.screen.children().stream().filter(x -> x instanceof AbstractWidget b && b.visible && b.active
				&& !LaptopScreen.isShellWidget(b) && b.getMessage().getString().equals(label)).map(x -> (AbstractWidget) x).findFirst()
				.orElseThrow(() -> new AssertionError("no button " + label))));
	}

	private static void pressLast(ClientGameTestContext context, String label) {
		click(context, context.computeOnClient(c -> c.screen.children().stream().filter(x -> x instanceof AbstractWidget b && b.visible && b.active
				&& !LaptopScreen.isShellWidget(b) && b.getMessage().getString().equals(label)).map(x -> (AbstractWidget) x).reduce((a, b) -> b)
				.orElseThrow(() -> new AssertionError("no button " + label))));
	}

	private static void launch(ClientGameTestContext context, String title) {
		click(context, context.computeOnClient(c -> ((LaptopScreen) c.screen).shellButton("start", "Apps").orElseThrow()));
		click(context, context.computeOnClient(c -> ((LaptopScreen) c.screen).shellButton("launcher", title).orElseThrow()));
	}

	private static void use(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("tp @p 3.5 " + Y + " -1.5 0 33");
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(10);
		check(context.computeOnClient(c -> c.screen instanceof LaptopScreen), "the laptop's screen opens");
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError(what);
		}
	}
}
