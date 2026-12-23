package dev.nextech.gametest;

import dev.nextech.client.LaptopScreen;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import org.lwjgl.glfw.GLFW;

/** Carrying a laptop with real input: mine it, look at the item, put it down, go on. {@code NEXTECH_CLIENT_ONLY=carry}. */
public final class CarriedLaptopClientTest implements FabricClientGameTest {
	private static final int Y = -60;
	private static final BlockPos FIRST = new BlockPos(0, Y, 2);
	private static final BlockPos SECOND = new BlockPos(5, Y, 2);

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null
				|| System.getenv("NEXTECH_CLIENT_ONLY") != null && !"carry".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("time set noon");
			server.runCommand("fill -12 " + (Y - 2) + " -12 12 " + (Y - 1) + " 12 minecraft:smooth_stone");
			server.runCommand("fill -12 " + Y + " -12 12 " + (Y + 6) + " 12 minecraft:air");
			server.runCommand("setblock 0 " + Y + " 2 nextech:laptop[facing=north]");
			server.runCommand("gamemode survival @a");
			context.waitTicks(10);
			String id = server.computeOnServer(s -> {
				LaptopBlockEntity l = at(s, FIRST);
				l.setCharge(LaptopBlockEntity.CAPACITY * 4 / 5);
				l.rename("roadster");
				l.createFile("plans", "dig here");
				l.switchOn();
				l.setDesk("local:files|0|N|0");
				return l.deviceId().orElseThrow().toString();
			});
			world.getClientWorld().waitForChunksRender();
			look(context, server, "0.5 " + Y + " 0.6 0 45");
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(20);
			context.takeScreenshot("nextech-carry-1-files");
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(10);
			context.getInput().holdKeyFor(options -> options.keyAttack, 120);
			check(server.computeOnServer(s -> s.overworld().getBlockState(FIRST).isAir()), "mined");
			context.waitTicks(5);
			look(context, server, "0.5 " + Y + " 2.0 0 20"); // walk over the item
			server.runCommand("tp @e[type=item] @p"); // wherever it hopped to
			context.waitTicks(20);
			check(server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getInventory().countItem(NetworkContent.LAPTOP.asItem())) == 1, "picked up: " + server.computeOnServer(s -> {
				StringBuilder b = new StringBuilder("player " + s.getPlayerList().getPlayers().getFirst().position());
				s.overworld().getAllEntities().forEach(e -> b.append("; ").append(e.getType().toShortString()).append(' ').append(e.position()));
				return b.toString();
			}));
			context.getInput().pressKey(options -> options.keyInventory);
			context.waitTicks(5);
			// over the first hotbar slot
			double scale = context.computeOnClient(c -> (double) c.getWindow().getGuiScale());
			int[] corner = context.computeOnClient(c -> new int[] {(c.getWindow().getGuiScaledWidth() - 176) / 2, (c.getWindow().getGuiScaledHeight() - 166) / 2});
			context.getInput().setCursorPos((corner[0] + 16) * scale, (corner[1] + 150) * scale);
			context.waitTicks(5);
			context.takeScreenshot("nextech-carry-2-item");
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(5);
			context.getInput().pressKey(options -> options.keyHotbarSlots[0]);
			// in the hand: used looking at the sky, walking off with it, folded and opened again
			look(context, server, "2.5 " + Y + " 0.6 0 -40");
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(30);
			check(context.computeOnClient(c -> c.screen instanceof LaptopScreen l && l.data().on() && l.windows().layout().startsWith("local:files")
					&& l.data().hostname().equals("roadster")), "it opens in the hand, where it was left");
			context.takeScreenshot("nextech-carry-3-in-hand");
			context.waitTicks(120);
			check(context.computeOnClient(c -> c.screen instanceof LaptopScreen l && l.data().on()), "and stays on while it is used");
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(10);
			check(server.computeOnServer(s -> dev.nextech.mod.content.network.HeldLaptops.heard(s.getPlayerList().getPlayers().getFirst()) == null), "closed: asleep");
			context.waitTicks(20); // the lid shuts
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(30);
			check(context.computeOnClient(c -> c.screen instanceof LaptopScreen l && l.windows().layout().startsWith("local:files")), "opened again");
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(10);
			look(context, server, "5.5 " + Y + " 0.6 0 43");
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(20);
			context.takeScreenshot("nextech-carry-4-placed");
			check(server.computeOnServer(s -> s.overworld().getBlockEntity(SECOND) instanceof LaptopBlockEntity l
					&& l.deviceId().orElseThrow().toString().equals(id) && l.hostname().equals("roadster")), "the same laptop, elsewhere");
			look(context, server, "5.5 " + Y + " 0.6 0 45");
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(40);
			check(context.computeOnClient(c -> c.screen instanceof LaptopScreen l && l.windows().layout().startsWith("local:files")), "it opens where it was left");
			context.takeScreenshot("nextech-carry-5-open-again");
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(5);
		}
	}

	private static LaptopBlockEntity at(net.minecraft.server.MinecraftServer server, BlockPos pos) {
		return (LaptopBlockEntity) server.overworld().getBlockEntity(pos);
	}

	private static void look(ClientGameTestContext context, TestServerContext server, String where) {
		server.runCommand("tp @a " + where);
		context.waitTicks(10);
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError(what);
		}
	}
}
