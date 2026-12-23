package dev.nextech.gametest;

import dev.nextech.client.LaptopScreen;
import dev.nextech.mod.content.energy.PowerSwitchBlock;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.device.MovingPartHost;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import org.lwjgl.glfw.GLFW;

/**
 * Lids and levers in motion with the player's arm, through real "use" presses, filmed in stills
 * ({@code nextech-move-*}). {@code NEXTECH_CLIENT_ONLY=moving} runs only this scene.
 */
public final class MovingPartsClientTest implements FabricClientGameTest {
	private static final int Y = -60;
	private static final BlockPos LAPTOP = new BlockPos(0, Y, 0);
	private static final BlockPos SWITCH = new BlockPos(4, Y + 1, 0);
	private static final BlockPos BREAKER = new BlockPos(8, Y + 1, 0);

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null
				|| System.getenv("NEXTECH_CLIENT_ONLY") != null && !"moving".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamerule doDaylightCycle false");
			server.runCommand("time set noon");
			server.runCommand("fill -12 " + (Y - 2) + " -12 12 " + (Y - 1) + " 12 minecraft:smooth_stone");
			server.runCommand("fill -12 " + Y + " -12 12 " + (Y + 6) + " 12 minecraft:air");
			server.runCommand("fill 3 " + Y + " 1 9 " + (Y + 2) + " 1 minecraft:stone_bricks");
			set(server, LAPTOP, "nextech:laptop[facing=north]");
			set(server, SWITCH, "nextech:power_switch[face=wall,facing=north]");
			set(server, BREAKER, "nextech:circuit_breaker[face=wall,facing=north]");
			context.waitTicks(40);
			server.runOnServer(s -> ((LaptopBlockEntity) s.overworld().getBlockEntity(LAPTOP)).setCharge(LaptopBlockEntity.CAPACITY));
			world.getClientWorld().waitForChunksRender();

			look(context, server, "4.5 " + Y + " -1.0 0 5");
			boolean closed = switchClosed(server);
			film(context, "switch", SWITCH, 14, 2);
			check(switchClosed(server) != closed, "the switch changed");
			server.runCommand("item replace entity @p weapon.mainhand with minecraft:torch");
			context.waitTicks(15);
			film(context, "switch-back-item", SWITCH, 14, 2);
			server.runCommand("item replace entity @p weapon.mainhand with minecraft:air");
			look(context, server, "8.5 " + Y + " -1.0 0 -12");
			sneakUse(context, "breaker-trip", BREAKER);
			check(position(context, BREAKER) == 0, "the breaker's lever is down");
			look(context, server, "0.5 " + Y + " -1.1 0 42");
			film(context, "laptop-open", LAPTOP, 8, 2);
			check(context.computeOnClient(c -> c.screen == null), "the screen waits for the lid");
			context.waitTicks(10);
			check(context.computeOnClient(c -> c.screen instanceof LaptopScreen), "then it opens");
			check(position(context, LAPTOP) == 1, "the lid is open");
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(5);
			sneakUse(context, "laptop-close", LAPTOP);
			check(position(context, LAPTOP) == 0, "the lid is shut");
			context.takeScreenshot("nextech-move-laptop-shut");
		}
	}

	/** Presses "use" and takes a picture every few ticks; the part must be seen on its way. */
	private static void film(ClientGameTestContext context, String name, BlockPos pos, int ticks, int every) {
		context.getInput().pressKey(options -> options.keyUse);
		boolean between = false;
		for (int t = 0; t < ticks; t += every) {
			context.takeScreenshot("nextech-move-" + name + "-" + t);
			context.waitTicks(every);
			float p = position(context, pos);
			between |= p > 0 && p < 1;
		}
		check(between, name + ": the part moves, it does not jump");
	}

	private static void sneakUse(ClientGameTestContext context, String name, BlockPos pos) {
		context.getInput().holdKey(options -> options.keyShift);
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		for (int t = 0; t < 20; t += 2) {
			context.takeScreenshot("nextech-move-" + name + "-" + t);
			context.waitTicks(2);
		}
		context.getInput().releaseKey(options -> options.keyShift);
		context.waitTicks(5);
	}

	private static float position(ClientGameTestContext context, BlockPos pos) {
		return context.computeOnClient(c -> ((MovingPartHost) c.level.getBlockEntity(pos)).swing().position());
	}

	private static boolean switchClosed(TestServerContext server) {
		return server.computeOnServer(s -> s.overworld().getBlockState(SWITCH).getValue(PowerSwitchBlock.CLOSED));
	}

	private static void look(ClientGameTestContext context, TestServerContext server, String at) {
		server.runCommand("tp @p " + at);
		context.waitTicks(10);
		context.runOnClient(c -> c.gui.getChat().clearMessages(false));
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
