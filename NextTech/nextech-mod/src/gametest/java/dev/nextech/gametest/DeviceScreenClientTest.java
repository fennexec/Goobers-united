package dev.nextech.gametest;

import dev.nextech.client.LaptopScreen;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import org.lwjgl.glfw.GLFW;

/**
 * What laptops and terminals show in the world: a laptop left open keeps its windows, shows them on
 * its lid and continues there when used again, also after the world was closed; shutting it down
 * clears them. A terminal shows its console. {@code NEXTECH_CLIENT_ONLY=screens} runs only this scene.
 */
public final class DeviceScreenClientTest implements FabricClientGameTest {
	private static final int Y = -60;
	private static final BlockPos MINE = new BlockPos(3, Y, 0);
	private static final BlockPos OTHER = new BlockPos(5, Y, 0);
	private static final BlockPos EMPTY = new BlockPos(7, Y, 0);
	private static final BlockPos TERMINAL = new BlockPos(-4, Y, 0);

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null
				|| System.getenv("NEXTECH_CLIENT_ONLY") != null && !"screens".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		TestWorldSave save;
		String layout;
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			save = world.getWorldSave();
			TestServerContext server = world.getServer();
			server.runCommand("gamerule doDaylightCycle false");
			server.runCommand("time set noon");
			server.runCommand("fill -12 " + (Y - 2) + " -12 12 " + (Y - 1) + " 12 minecraft:smooth_stone");
			server.runCommand("fill -12 " + Y + " -12 12 " + (Y + 6) + " 12 minecraft:air");
			set(server, MINE, "nextech:laptop[facing=north]");
			set(server, OTHER, "nextech:laptop[facing=north]");
			set(server, EMPTY, "nextech:laptop[facing=west]");
			set(server, TERMINAL, "nextech:terminal[facing=north]");
			set(server, new BlockPos(-2, Y, 0), "nextech:router[facing=north]");
			set(server, new BlockPos(0, Y, 1), "minecraft:smooth_stone");
			set(server, new BlockPos(0, Y, 0), "nextech:terminal[face=wall,facing=north]");
			for (int x : new int[] {-4, -2, 0}) {
				set(server, new BlockPos(x, Y - 1, 0), "nextech:generator");
				server.runCommand("nextech energy fuel " + x + " " + (Y - 1) + " 0 2560000");
			}
			context.waitTicks(10);
			server.runCommand("nextech cable place -3 " + Y + " 0");
			server.runCommand("nextech cable place -1 " + Y + " 0");
			context.waitTicks(80);
			server.runOnServer(s -> {
				for (BlockPos p : new BlockPos[] {MINE, OTHER, EMPTY}) {
					LaptopBlockEntity l = (LaptopBlockEntity) s.overworld().getBlockEntity(p);
					l.setCharge(LaptopBlockEntity.CAPACITY);
					check(l.switchOn(), "the laptop at " + p + " starts");
				}
				((LaptopBlockEntity) s.overworld().getBlockEntity(OTHER)).setDesk("power|0|N|0;local:messages|1|N|1"); // as left by another player
				((TerminalBlockEntity) s.overworld().getBlockEntity(TERMINAL)).pingAll(s.getPlayerList().getPlayers().getFirst());
			});
			world.getClientWorld().waitForChunksRender();

			use(context, server);
			launch(context, "Status");
			launch(context, "Power");
			context.waitTicks(30);
			context.takeScreenshot("nextech-screens-1-gui");
			layout = context.computeOnClient(c -> ((LaptopScreen) c.screen).windows().layout());
			String page = context.computeOnClient(c -> ((LaptopScreen) c.screen).openApp());
			check("power".equals(page), "Power has the focus: " + page);
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(10);
			check(desk(server).equals(layout), "the laptop keeps the windows: " + desk(server) + " vs " + layout);
			shot(context, server, "nextech-screens-2-left-open", 3.5, Y - 0.9, -0.35, 0, 14);
			shot(context, server, "nextech-screens-3-other-player", 5.5, Y - 0.9, -0.35, 0, 14);
			shot(context, server, "nextech-screens-4-empty-desktop", 6.0, Y - 0.9, 0.5, -90, 14);
			shot(context, server, "nextech-screens-5-row", 5.0, Y, -2.5, 0, 25);
			shot(context, server, "nextech-screens-6-terminal", -3.5, Y - 1.0, -0.5, 0, 8);
			shot(context, server, "nextech-screens-7-terminal-wall", 0.5, Y - 1.0, -0.2, 0, 3);
			java.util.List<String> console = context.computeOnClient(c -> ((TerminalBlockEntity) c.level.getBlockEntity(TERMINAL)).console());
			check(console.contains("w> ping") && console.stream().anyMatch(l -> l.startsWith("g192.168.")), "the terminal shows the ping and its reply: " + console);

			use(context, server);
			String again = context.computeOnClient(c -> ((LaptopScreen) c.screen).windows().layout());
			check(again.equals(layout), "using it again continues with the same windows: " + again);
			check(context.computeOnClient(c -> ((LaptopScreen) c.screen).appView() != null), "the Power page is there at once");
			context.waitTicks(20);
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(10);
		}
		try (TestSingleplayerContext world = save.open()) {
			TestServerContext server = world.getServer();
			context.waitTicks(60);
			world.getClientWorld().waitForChunksRender();
			shot(context, server, "nextech-screens-8-after-rejoin", 3.5, Y - 0.9, -0.35, 0, 14);
			use(context, server);
			context.waitTicks(20);
			String back = context.computeOnClient(c -> ((LaptopScreen) c.screen).windows().layout());
			check(back.equals(layout), "the windows survive closing the world: " + back);
			check(context.computeOnClient(c -> ((LaptopScreen) c.screen).appView() != null), "the restored Power window got its page");
			context.takeScreenshot("nextech-screens-9-restored-gui");
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(10);
			server.runOnServer(s -> {
				LaptopBlockEntity l = (LaptopBlockEntity) s.overworld().getBlockEntity(MINE);
				l.switchOff("test");
				check(l.switchOn(), "it starts again");
			});
			context.waitTicks(5);
			use(context, server);
			String fresh = context.computeOnClient(c -> ((LaptopScreen) c.screen).windows().layout());
			check(fresh.isEmpty(), "after a shutdown the desktop is empty: " + fresh);
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(5);
			cost(context, server);
		}
	}

	/** Logs the frame rate in front of 64 open laptops, and with the same laptops off (information, not a check). */
	private static void cost(ClientGameTestContext context, TestServerContext server) {
		for (int i = 0; i < 64; i++) {
			set(server, new BlockPos(-4 + i % 8, Y + 1 + i / 8, 8), "nextech:laptop[facing=north]");
		}
		server.runCommand("tp @p 0 " + (Y + 3) + " 0 0 0");
		context.waitTicks(40);
		int[] fps = new int[2];
		for (int on = 0; on < 2; on++) {
			boolean start = on == 1;
			server.runOnServer(s -> {
				for (int i = 0; i < 64; i++) {
					LaptopBlockEntity l = (LaptopBlockEntity) s.overworld().getBlockEntity(new BlockPos(-4 + i % 8, Y + 1 + i / 8, 8));
					l.setCharge(LaptopBlockEntity.CAPACITY);
					if (start) {
						check(l.switchOn(), "it starts");
						l.setDesk("power|0|N|0;local:messages|1|N|1");
					}
				}
			});
			context.waitTicks(20);
			long[] time = context.computeOnClient(c -> {
				long t = System.nanoTime();
				for (int f = 0; f < 200; f++) {
					c.gameRenderer.render(c.getDeltaTracker(), true);
				}
				return new long[] {System.nanoTime() - t};
			});
			fps[on] = (int) (time[0] / 200 / 1000);
		}
		context.takeScreenshot("nextech-screens-10-many");
		NexTechLog.MAIN.info("SCREENS COST: frame {} us with 64 laptops off, {} us with 64 open", fps[0], fps[1]);
	}

	private static String desk(TestServerContext server) {
		return server.computeOnServer(s -> ((LaptopBlockEntity) s.overworld().getBlockEntity(MINE)).desk());
	}

	/** Stands before the laptop and presses "use". */
	private static void use(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("tp @p 3.5 " + Y + " -1.5 0 33");
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(10);
		check(context.computeOnClient(c -> c.screen instanceof LaptopScreen l && l.data().pos().equals(MINE)), "the laptop's screen opens");
	}

	private static void launch(ClientGameTestContext context, String title) {
		click(context, "start", "Apps");
		click(context, "launcher", title);
	}

	private static void click(ClientGameTestContext context, String kind, String label) {
		double[] at = context.computeOnClient(c -> ((LaptopScreen) c.screen).shellButton(kind, label).map(b -> new double[] {
				(b.getX() + b.getWidth() / 2.0) * c.getWindow().getGuiScale(), (b.getY() + b.getHeight() / 2.0) * c.getWindow().getGuiScale()}).orElse(null));
		check(at != null, "the " + kind + " button " + label + " is shown");
		context.getInput().setCursorPos(at[0], at[1]);
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(5);
	}

	/** Close pictures need the eyes at the screen's height: spectators fly and pass through the floor. */
	private static void shot(ClientGameTestContext context, TestServerContext server, String name, double x, double y, double z, float yaw, float pitch) {
		server.runCommand("gamemode spectator @p");
		server.runCommand("tp @p " + x + " " + y + " " + z + " " + yaw + " " + pitch);
		context.waitTicks(10);
		context.runOnClient(c -> c.gui.getChat().clearMessages(false));
		context.waitTick();
		context.takeScreenshot(name);
		server.runCommand("gamemode creative @p");
	}

	private static void set(TestServerContext server, BlockPos p, String block) {
		server.runCommand("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " " + block);
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}
