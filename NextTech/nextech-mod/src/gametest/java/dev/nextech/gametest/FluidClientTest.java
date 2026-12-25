package dev.nextech.gametest;

import dev.nextech.client.PipeRenderer;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.fluid.FluidContent;
import dev.nextech.mod.content.fluid.FluidMachineMenu;
import dev.nextech.mod.content.fluid.TankBlockEntity;
import dev.nextech.mod.fluid.Pipe;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import org.lwjgl.glfw.GLFW;

/** Pipes, tanks, pumps and fluid machines on a real client, and after the world was closed and opened again. {@code NEXTECH_CLIENT_ONLY=fluids}. */
public final class FluidClientTest implements FabricClientGameTest {
	private static final int Y = -60;
	private static final BlockPos WALLED = new BlockPos(1, Y, 4);

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null
				|| System.getenv("NEXTECH_CLIENT_ONLY") != null && !"fluids".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		TestWorldSave save;
		int[] before;
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			save = world.getWorldSave();
			TestServerContext server = world.getServer();
			for (String c : new String[] {"gamerule doDaylightCycle false", "gamerule doFireTick false", "time set noon",
					"fill -12 " + (Y - 3) + " -12 12 " + (Y - 1) + " 12 smooth_stone", "fill -12 " + Y + " -12 12 " + (Y + 6) + " 12 air", "gamemode survival @a", "tp @p 0.5 " + Y + " 0.5",
					"setblock -3 " + Y + " -9 nextech:melter[facing=north]", "setblock 0 " + Y + " -9 nextech:mixer[facing=north]", "setblock 3 " + Y + " -9 nextech:bottler[facing=north]",
					// lava pool, pump, pipe through a wall, tanks
					"fill -6 " + (Y - 1) + " 3 -4 " + (Y - 1) + " 5 lava", "setblock -4 " + Y + " 4 nextech:pump", "setblock -4 " + Y + " 5 nextech:generator",
					"nextech energy fuel -4 " + Y + " 5 2560000", "fill -3 " + Y + " 4 2 " + Y + " 4 nextech:glass_pipe", "setblock -3 " + Y + " 4 nextech:metal_pipe", "setblock 0 " + Y + " 4 nextech:metal_pipe", "fill 3 " + Y + " 4 4 " + (Y + 1) + " 5 nextech:tank",
					"setblock -2 " + (Y + 1) + " 4 nextech:glass_pipe", "setblock -2 " + (Y + 2) + " 4 nextech:glass_pipe", "setblock -1 " + (Y + 2) + " 4 nextech:glass_pipe",
					// machines in a row
					"setblock -3 " + Y + " -4 nextech:melter[facing=south]", "setblock -3 " + Y + " -5 nextech:generator", "nextech energy fuel -3 " + Y + " -5 2560000",
					"setblock 0 " + Y + " -4 nextech:mixer[facing=south]", "setblock 0 " + Y + " -5 nextech:generator", "nextech energy fuel 0 " + Y + " -5 2560000",
					"setblock 3 " + Y + " -4 nextech:bottler[facing=south]", "setblock 3 " + Y + " -5 nextech:generator", "nextech energy fuel 3 " + Y + " -5 2560000",
					"setblock 1 " + Y + " -4 nextech:glass_pipe", "setblock -1 " + Y + " -4 nextech:glass_pipe", "setblock 6 " + Y + " -4 nextech:pump",
					"item replace entity @p hotbar.0 with air", "item replace entity @p hotbar.1 with nextech:glass_pipe 16", "item replace entity @p hotbar.2 with stone_bricks 16",
					"item replace entity @p hotbar.3 with lava_bucket", "item replace entity @p hotbar.4 with nextech:pump", "item replace entity @p hotbar.5 with nextech:melter",
					"item replace entity @p hotbar.6 with nextech:metal_pipe 16", "item replace entity @p hotbar.7 with nextech:magma_cream_bucket",
					"item replace entity @p hotbar.8 with nextech:liquid_slime_bucket"}) {
				server.runCommand(c);
			}
			context.waitTicks(10);
			server.runCommand("item replace block -3 " + Y + " -4 container.0 with slime_ball 40");
			server.runOnServer(s -> {
				fill(s.overworld(), new BlockPos(0, Y, -4), Fluids.LAVA);
				fill(s.overworld(), new BlockPos(0, Y, -4), FluidContent.LIQUID_SLIME);
				fill(s.overworld(), new BlockPos(3, Y, -4), FluidContent.MAGMA_CREAM);
			});
			context.getInput().pressKey(options -> options.keyHotbarSlots[2]);
			look(context, server, "1.5 " + Y + " 2.2 0 38");
			world.getClientWorld().waitForChunksRender();
			context.getInput().pressKey(options -> options.keyUse); // bricks onto the pipe
			context.waitTicks(8);
			check(server.computeOnServer(s -> s.overworld().getBlockState(WALLED).is(Blocks.STONE_BRICKS) && pipe(s.overworld(), WALLED).hidden()), "the bricks hide the pipe");
			context.getInput().pressKey(options -> options.keyHotbarSlots[0]);
			look(context, server, "-0.5 " + (Y + 1) + " -0.5 0 30");
			context.waitTicks(40);
			context.takeScreenshot("nextech-fluids-1-flowing");
			check(context.computeOnClient(c -> PipeRenderer.filled()) >= 4, "fluid is drawn");
			check(context.computeOnClient(c -> PipeRenderer.count()) == 0, "hidden pipes are not");
			look(context, server, "-1.5 " + Y + " 2 0 45");
			context.takeScreenshot("nextech-fluids-2-pipe-close");
			context.waitTicks(200);
			look(context, server, "4.0 " + (Y + 1) + " 1.4 0 30");
			context.takeScreenshot("nextech-fluids-3-tanks");
			context.getInput().pressKey(options -> options.keyHotbarSlots[1]);
			look(context, server, "0.5 " + (Y + 1) + " 0.5 0 30");
			context.takeScreenshot("nextech-fluids-4-hidden-shown");
			check(context.computeOnClient(c -> PipeRenderer.count()) == 1, "with a pipe in hand they are");

			context.getInput().pressKey(options -> options.keyHotbarSlots[0]);
			look(context, server, "0.5 " + (Y + 1) + " 0.5 180 25");
			context.takeScreenshot("nextech-fluids-5-machines");
			for (int i = 0; i < 3; i++) {
				look(context, server, (-2.5 + i * 3) + " " + Y + " -1.2 180 25");
				context.takeScreenshot("nextech-fluids-6-machine-" + i);
				look(context, server, (-2.5 + i * 3) + " " + Y + " -2.1 180 40"); // through a whole recipe
				for (int k = 0; k < 8; k++) {
					context.takeScreenshot("nextech-fluids-anim-" + i + "-" + k);
					context.waitTicks(i == 1 ? 11 : i == 2 ? 9 : 6);
				}
				look(context, server, (-2.5 + i * 3) + " " + Y + " -1.2 180 25");
				context.getInput().pressKey(options -> options.keyUse);
				context.waitTicks(10);
				check(context.computeOnClient(c -> c.screen instanceof AbstractContainerScreen<?> s && s.getMenu() instanceof FluidMachineMenu), "its screen opens");
				context.takeScreenshot("nextech-fluids-7-screen-" + i);
				context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
				context.waitTicks(5);
			}
			look(context, server, "0.5 " + (Y + 1) + " -6.2 180 25");
			context.takeScreenshot("nextech-fluids-6-machine-backs");
			look(context, server, "6.5 " + Y + " -2.0 180 45");
			context.takeScreenshot("nextech-fluids-6-pump");
			check(server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getHealth()) == 20, "nothing leaked, nobody burned");
			before = server.computeOnServer(s -> state(s.overworld()));
			check(before[0] > 0, "lava in the tanks");
		}
		try (TestSingleplayerContext world = save.open()) {
			TestServerContext server = world.getServer();
			world.getClientWorld().waitForChunksRender();
			context.waitTicks(20);
			int[] after = server.computeOnServer(s -> state(s.overworld()));
			check(after[1] == 1 && after[0] >= before[0] && after[2] == before[2], "all there after loading: " + java.util.Arrays.toString(before) + " " + java.util.Arrays.toString(after));
			look(context, server, "1.5 " + Y + " 2.2 0 38");
			context.takeScreenshot("nextech-fluids-8-loaded");
			look(context, server, "1.5 " + Y + " 2.2 0 24"); // sneaking lowers the eyes
			context.getInput().holdKey(options -> options.keyShift);
			context.waitTicks(5);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(5);
			context.getInput().releaseKey(options -> options.keyShift);
			context.waitTicks(5);
			check(server.computeOnServer(s -> pipe(s.overworld(), WALLED) == null && s.overworld().getBlockState(WALLED).is(Blocks.STONE_BRICKS)), "sneak-use takes the pipe out");
			context.getInput().pressKey(options -> options.keyInventory);
			context.waitTicks(5);
			context.takeScreenshot("nextech-fluids-9-items");
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(5);
		}
	}

	private static Pipe pipe(net.minecraft.server.level.ServerLevel level, BlockPos pos) {
		return NexTechRuntime.fluids().orElseThrow().of(level).pipe(pos);
	}

	/** Lava in the tanks (mB), whether the walled pipe is hidden, the number of pipes. */
	private static int[] state(net.minecraft.server.level.ServerLevel level) {
		Pipe walled = pipe(level, WALLED);
		return new int[] {(int) (((TankBlockEntity) level.getBlockEntity(new BlockPos(3, Y, 4))).storage().amount / 81), walled != null && walled.hidden() ? 1 : 0,
				NexTechRuntime.fluids().orElseThrow().of(level).counts()[0]};
	}

	private static void fill(net.minecraft.server.level.ServerLevel level, BlockPos pos, net.minecraft.world.level.material.Fluid fluid) {
		try (var transaction = net.fabricmc.fabric.api.transfer.v1.transaction.Transaction.openOuter()) {
			net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage.SIDED.find(level, pos, net.minecraft.core.Direction.UP)
					.insert(net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant.of(fluid), 6 * 81_000, transaction);
			transaction.commit();
		}
	}

	private static void look(ClientGameTestContext context, TestServerContext server, String where) {
		server.runCommand("tp @p " + where);
		context.waitTicks(12);
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError(what);
		}
	}
}
