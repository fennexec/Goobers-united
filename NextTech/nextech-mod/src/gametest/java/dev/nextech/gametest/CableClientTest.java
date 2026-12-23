package dev.nextech.gametest;

import dev.nextech.client.CableRenderer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;

/**
 * Hidden cables as a player sees them: not at all, in the open neither, and all of them while the
 * cable tool or a cable is held. {@code NEXTECH_CLIENT_ONLY=cable} runs only this scene.
 */
public final class CableClientTest implements FabricClientGameTest {
	private static final int Y = -60;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null
				|| System.getenv("NEXTECH_CLIENT_ONLY") != null && !"cable".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamerule doDaylightCycle false");
			server.runCommand("time set noon");
			server.runCommand("fill -14 " + (Y - 2) + " -14 14 " + (Y - 1) + " 14 minecraft:smooth_stone");
			server.runCommand("fill -14 " + Y + " -14 14 " + (Y + 6) + " 14 minecraft:air");
			server.runCommand("fill -6 " + Y + " 6 6 " + (Y + 3) + " 6 minecraft:oak_planks");
			server.runCommand("gamemode survival @a");
			set(server, -3, 0, 2, "nextech:generator[facing=north]");
			set(server, 3, 0, 2, "nextech:electric_lamp");
			// in the open: over the ground, up the wall, to a wall-mounted switch and a lamp; both tiers
			set(server, -4, 0, 4, "nextech:generator[facing=north]");
			for (int x = -3; x < 1; x++) {
				set(server, x, 0, 4, "nextech:copper_cable");
			}
			set(server, 0, 1, 4, "nextech:copper_cable");
			set(server, 0, 2, 4, "nextech:reinforced_cable");
			set(server, 1, 2, 4, "nextech:reinforced_cable");
			set(server, 2, 2, 4, "nextech:reinforced_cable");
			set(server, 3, 2, 4, "nextech:electric_lamp");
			set(server, -1, 0, 3, "nextech:laptop");
			for (int x = -2; x < 4; x++) {
				server.runCommand("nextech cable place " + x + " " + Y + " 5");
			}
			context.waitTicks(20);
			server.runCommand("nextech energy fuel -3 " + Y + " 2 1000000");
			server.runCommand("nextech energy fuel -4 " + Y + " 4 1000000");
			server.runCommand("item replace entity @p hotbar.0 with nextech:cable_tool[nextech:cable_layer=energy_copper]");
			server.runCommand("item replace entity @p hotbar.1 with minecraft:air");
			server.runCommand("item replace entity @p hotbar.2 with nextech:cable_tool");
			server.runCommand("item replace entity @p hotbar.3 with nextech:copper_cable 32");
			server.runCommand("item replace entity @p hotbar.4 with nextech:reinforced_cable 32");
			look(context, server, "0.5 " + Y + " -2.5 0 25");
			world.getClientWorld().waitForChunksRender();

			// from device to device with real clicks: through the floor
			look(context, server, "-2.5 " + Y + " 0.2 0 40");
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(15);
			context.takeScreenshot("nextech-cable-start");
			look(context, server, "3.5 " + Y + " 0.2 0 40");
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(15);
			int left = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getInventory()
					.countItem(dev.nextech.mod.content.energy.EnergyContent.COPPER_CABLE.asItem()));
			check(left < 32, "cables were used: " + left);
			check(server.computeOnServer(s -> dev.nextech.mod.NexTechRuntime.energy().orElseThrow().nodeAt(s.overworld(), new BlockPos(3, Y, 2))
					.map(n -> dev.nextech.mod.NexTechRuntime.energy().orElseThrow().status(n).received()).orElse(0L)) == 32, "the lamp burns");
			String[] views = {"0.5 " + Y + " -2.5 0 22", "-1.0 " + Y + " 1.6 0 40", "1.5 " + (Y + 1) + " 1.6 0 10"};
			for (int slot : new int[] {1, 0, 2}) {
				context.getInput().pressKey(options -> options.keyHotbarSlots[slot]);
				for (int v = 0; v < views.length; v++) {
					look(context, server, views[v]);
					context.takeScreenshot("nextech-cable-" + (slot == 1 ? "plain" : slot == 0 ? "tool-copper" : "tool-network") + "-" + v);
				}
				int drawn = context.computeOnClient(c -> CableRenderer.count());
				check(drawn > 0 == (slot != 1), "shown: " + drawn + ", slot " + slot);
			}
			context.getInput().pressKey(options -> options.keyHotbarSlots[3]);
			look(context, server, "0.5 " + Y + " -5.0 180 0");
			context.takeScreenshot("nextech-cable-item");
			server.runCommand("time set midnight");
			context.getInput().pressKey(options -> options.keyHotbarSlots[1]);
			look(context, server, views[0]);
			context.takeScreenshot("nextech-cable-night");
		}
	}

	private static void set(TestServerContext server, int x, int y, int z, String block) {
		server.runCommand("setblock " + x + " " + (Y + y) + " " + z + " " + block);
	}

	private static void look(ClientGameTestContext context, TestServerContext server, String where) {
		server.runCommand("tp @a " + where);
		context.waitTicks(15);
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError(what);
		}
	}
}
