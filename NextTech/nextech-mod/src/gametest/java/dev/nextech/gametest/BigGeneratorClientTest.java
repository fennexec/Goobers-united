package dev.nextech.gametest;

import dev.nextech.client.GeneratorScreen;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.GeneratorMenu;
import dev.nextech.mod.content.energy.GeneratorStarter;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import org.lwjgl.glfw.GLFW;

/**
 * Twin and quad generators and slanted solar panels: how they look, and the starting game played with the
 * real key. {@code NEXTECH_CLIENT_ONLY=big} runs only this scene.
 */
public final class BigGeneratorClientTest implements FabricClientGameTest {
	private static final int Y = -60;
	private static final BlockPos TWIN = new BlockPos(0, Y, 0);
	private static final BlockPos QUAD = new BlockPos(5, Y, 0);

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null
				|| System.getenv("NEXTECH_CLIENT_ONLY") != null && !"big".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamerule doDaylightCycle false");
			server.runCommand("gamerule doWeatherCycle false");
			server.runCommand("time set noon");
			server.runCommand("gamemode creative @a");
			server.runCommand("fill -14 " + (Y - 2) + " -14 14 " + (Y - 1) + " 14 minecraft:smooth_stone");
			server.runCommand("fill -14 " + Y + " -14 14 " + (Y + 8) + " 14 minecraft:air");
			// fronts to the north; batteries behind take the power
			server.runCommand("fill 0 " + Y + " 0 1 " + Y + " 0 nextech:generator[facing=north]");
			server.runCommand("fill 5 " + Y + " 0 6 " + (Y + 1) + " 0 nextech:generator[facing=north]");
			server.runCommand("setblock 0 " + Y + " 1 nextech:battery");
			server.runCommand("setblock 5 " + Y + " 1 nextech:battery");
			server.runCommand("setblock 6 " + (Y + 1) + " 1 nextech:battery");
			server.runCommand("setblock 3 " + Y + " 0 nextech:generator[facing=north]");
			// their backs and sides
			server.runCommand("fill -4 " + Y + " 0 -3 " + Y + " 0 nextech:generator[facing=south]");
			server.runCommand("fill -8 " + Y + " 0 -7 " + (Y + 1) + " 0 nextech:generator[facing=south]");
			context.waitTicks(20);
			server.runCommand("nextech energy fuel 0 " + Y + " 0 3000000");
			server.runCommand("nextech energy fuel 5 " + Y + " 0 9000000");
			server.runCommand("item replace entity @p hotbar.0 with minecraft:air");
			check(server.computeOnServer(s -> at(s, TWIN).size() == 2 && at(s, QUAD).size() == 4), "they formed");
			look(context, server, "1.0 " + Y + " -1.6 0 25");
			world.getClientWorld().waitForChunksRender();
			context.takeScreenshot("nextech-big-twin-off");
			play(context, server, TWIN, 2);
			look(context, server, "6.0 " + Y + " -1.6 0 10");
			play(context, server, QUAD, 4);
			context.waitTicks(10);
			look(context, server, "3.5 " + (Y + 1) + " -3.6 0 18");
			context.takeScreenshot("nextech-big-running");
			look(context, server, "-5.5 " + (Y + 1) + " -3.6 0 18");
			context.takeScreenshot("nextech-big-backs");
			look(context, server, "9.0 " + (Y + 2) + " -3.0 45 25");
			context.takeScreenshot("nextech-big-corner");

			// a gable roof of oak stairs, panels put on it as a player does
			server.runCommand("fill -6 " + (Y) + " 7 -1 " + (Y + 1) + " 11 minecraft:oak_planks");
			for (int i = 0; i < 3; i++) {
				server.runCommand("fill -6 " + (Y + 1 + i) + " " + (6 + i) + " -1 " + (Y + 1 + i) + " " + (6 + i) + " minecraft:oak_stairs[facing=south]");
				server.runCommand("fill -6 " + (Y + 1 + i) + " " + (12 - i) + " -1 " + (Y + 1 + i) + " " + (12 - i) + " minecraft:oak_stairs[facing=north]");
			}
			server.runCommand("fill -6 " + (Y + 3) + " 9 -1 " + (Y + 3) + " 9 minecraft:oak_planks");
			for (int i = 0; i < 3; i++) {
				server.runCommand("fill -5 " + (Y + 2 + i) + " " + (6 + i) + " -3 " + (Y + 2 + i) + " " + (6 + i) + " nextech:solar_panel[slope=south]");
			}
			server.runCommand("setblock -1 " + (Y + 2) + " 6 nextech:solar_panel[slope=south]");
			// the other three ways
			String[] ways = {"north", "east", "west"};
			for (int i = 0; i < 3; i++) {
				int x = 3 + 3 * i;
				server.runCommand("setblock " + x + " " + Y + " 7 minecraft:oak_stairs[facing=" + ways[i] + "]");
				server.runCommand("setblock " + x + " " + (Y + 1) + " 7 nextech:solar_panel[slope=" + ways[i] + "]");
			}
			context.waitTicks(40);
			look(context, server, "-2.5 " + (Y + 6) + " 1.5 10 38");
			world.getClientWorld().waitForChunksRender();
			context.takeScreenshot("nextech-slanted-roof");
			look(context, server, "1.2 " + (Y + 2) + " 4.6 70 20");
			context.takeScreenshot("nextech-slanted-side");
			look(context, server, "6.5 " + (Y + 1) + " 3.4 0 25");
			context.takeScreenshot("nextech-slanted-ways");
		}
	}

	/** Opens a generator and starts it, pressing Space as a player does, from what the screen shows. */
	private static void play(ClientGameTestContext context, TestServerContext server, BlockPos pos, int size) {
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(10);
		check(context.computeOnClient(c -> c.screen instanceof GeneratorScreen s && s.getMenu().playing() && s.getMenu().size() == size), "the game is on");
		boolean shown = false;
		for (int tick = 0; tick < 600 && !server.computeOnServer(s -> at(s, pos).started()); tick++) {
			boolean now = context.computeOnClient(c -> {
				GeneratorMenu m = ((GeneratorScreen) c.screen).getMenu();
				float needle = GeneratorStarter.needle(size, m.pulls(), m.turn());
				int width = GeneratorStarter.zoneWidth(size, m.pulls());
				return m.playing() && needle > m.zone() + width * 0.25 && needle < m.zone() + width * 0.75;
			});
			if (now) {
				if (!shown && context.computeOnClient(c -> ((GeneratorScreen) c.screen).getMenu().pulls()) == 2) {
					shown = true;
					context.takeScreenshot("nextech-big-game-" + size);
				}
				context.getInput().pressKey(GLFW.GLFW_KEY_SPACE);
			}
			context.waitTick();
		}
		check(server.computeOnServer(s -> at(s, pos).started()), "started by hand");
		context.waitTicks(10);
		check(server.computeOnServer(s -> at(s, pos).produced()) > 0, "and it gives power");
		context.takeScreenshot("nextech-big-screen-" + size);
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitTicks(5);
	}

	private static GeneratorBlockEntity at(net.minecraft.server.MinecraftServer server, BlockPos pos) {
		return (GeneratorBlockEntity) server.overworld().getBlockEntity(pos);
	}

	private static void look(ClientGameTestContext context, TestServerContext server, String at) {
		server.runCommand("tp @p " + at);
		context.runOnClient(c -> c.player.getAbilities().flying = true);
		context.waitTicks(10);
		context.runOnClient(c -> c.gui.getChat().clearMessages(false));
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}
