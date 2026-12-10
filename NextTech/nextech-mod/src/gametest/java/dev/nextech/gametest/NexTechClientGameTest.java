package dev.nextech.gametest;

import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.network.NetworkBlockEntity;
import dev.nextech.mod.content.network.TerminalBlock;
import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/**
 * A real client in a real singleplayer world: builds a small network the way a player would see
 * it, lets it run, and saves screenshots (not compared; they are evidence for humans). Run with
 * {@code ./gradlew :nextech-mod:runClientGameTest}; it opens a game window for about a minute.
 */
public final class NexTechClientGameTest implements FabricClientGameTest {
	private static final int Y = -60;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null) {
			return; // a multiplayer run (NexTechMultiplayerClientTest)
		}
		TestWorldSave save;
		String apName;
		java.util.List<String> before = new java.util.ArrayList<>();
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			save = world.getWorldSave();
			TestServerContext server = world.getServer();
			server.runCommand("gamerule doDaylightCycle false");
			server.runCommand("time set noon");
			server.runCommand("fill -10 " + (Y - 1) + " -10 12 " + (Y - 1) + " 12 minecraft:smooth_stone");
			server.runCommand("fill -10 " + Y + " -10 12 " + (Y + 6) + " 12 minecraft:air");
			server.runCommand("tp @p 1.5 " + (Y + 3) + " -6.5 0 30");
			server.runCommand("give @p nextech:network_cable 64");
			// T1 - cable - cable - ROUTER - cable - cable - SWITCH - cable - T2, switch south to T3, AP on the router, T4 wireless
			set(server, -3, Y, 0, "nextech:terminal");
			set(server, 0, Y, 0, "nextech:router");
			set(server, 3, Y, 0, "nextech:network_switch");
			set(server, 6, Y, 0, "nextech:terminal");
			set(server, 3, Y, 3, "nextech:terminal");
			set(server, 0, Y + 2, 0, "nextech:access_point");
			set(server, -5, Y, 5, "nextech:terminal");
			set(server, -1, Y, 0, "minecraft:glass"); // a cable runs inside this block
			context.waitTicks(10);
			for (int[] c : new int[][] {{-2, Y, 0}, {-1, Y, 0}, {1, Y, 0}, {2, Y, 0}, {4, Y, 0}, {5, Y, 0}, {3, Y, 1}, {3, Y, 2}, {0, Y + 1, 0}}) {
				server.runCommand("nextech cable place " + c[0] + " " + c[1] + " " + c[2]);
			}
			context.waitTicks(60); // links, addresses and the wireless join (every 20 ticks)
			world.getClientWorld().waitForChunksRender();
			context.takeScreenshot("nextech-network-overview");

			server.runOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
				if (s.overworld().getBlockEntity(new BlockPos(-3, Y, 0)) instanceof TerminalBlockEntity terminal) {
					terminal.showStatus(player);
					terminal.pingAll(player);
				}
			});
			context.waitTicks(10);
			context.takeScreenshot("nextech-terminal-ping");

			set(server, -4, Y, 0, "minecraft:redstone_block");
			context.waitTicks(5);
			boolean lit = server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(6, Y, 0)).getValue(TerminalBlock.LIT));
			context.takeScreenshot("nextech-redstone-signal");
			if (!lit) {
				throw new AssertionError("the far terminal did not light up from the redstone signal");
			}
			server.runCommand("nextech net wifi 0 " + (Y + 2) + " 0 open SaveTest");
			setChannel(server, 3, Y, 3, 5);
			context.waitTicks(5);
			apName = describe(server, 0, Y + 2, 0);
			for (int[] t : TERMINALS) {
				before.add(address(describe(server, t[0], t[1], t[2])));
			}
		}
		// Save and reload: cables are chunk data, the network file keeps links and settings, device state keeps the rest.
		try (TestSingleplayerContext world = save.open()) {
			TestServerContext server = world.getServer();
			context.waitTicks(60);
			world.getClientWorld().waitForChunksRender();
			String t1 = describe(server, -3, Y, 0);
			String t3 = describe(server, 3, Y, 3);
			String ap = describe(server, 0, Y + 2, 0);
			String cable = server.computeOnServer(s -> {
				StringBuilder out = new StringBuilder();
				NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(s.overworld())
						.describe(new CablePos(-1, Y, 0), (label, value) -> out.append(label).append('=').append(value).append("; "));
				return out.toString();
			});
			NexTechLog.MAIN.info("After reload: T1 [{}] T3 [{}] AP [{}] cable [{}]", t1, t3, ap, cable);
			check(t1.contains("address=192.168."), "terminal 1 addressed after reload: " + t1);
			check(t1.contains("connected=cable"), "terminal 1 cabled after reload: " + t1);
			check(t3.contains("redstone channel=5"), "terminal 3 kept its channel: " + t3);
			check(ap.equals(apName) && ap.contains("SaveTest"), "access point kept its network: " + ap + " vs " + apName);
			check(cable.contains("cable=linked"), "the cable inside the glass survived: " + cable);
			java.util.List<String> after = new java.util.ArrayList<>();
			for (int[] t : TERMINALS) {
				after.add(address(describe(server, t[0], t[1], t[2])));
			}
			NexTechLog.MAIN.info("Terminal addresses before {} after {}", before, after);
			check(before.equals(after), "terminals keep their addresses across a reload: " + before + " -> " + after);
			server.runOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
				if (s.overworld().getBlockEntity(new BlockPos(-3, Y, 0)) instanceof TerminalBlockEntity terminal) {
					terminal.showStatus(player);
					terminal.pingAll(player);
				}
			});
			context.waitTicks(10);
			context.takeScreenshot("nextech-after-reload");

			// A real player input: hold a cable, look at a stone block, press "use", then sneak-use.
			set(server, 9, Y, -3, "minecraft:stone");
			server.runCommand("tp @p 9.5 " + Y + " -5.5 0 25"); // eyes at Y+1.62, the stone's north face 2.5 blocks ahead
			context.waitTicks(5);
			int countBefore = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getMainHandItem().getCount());
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(12); // cables are shown every 10 ticks
			int placed = cellAt(server, 9, Y, -3);
			int countAfter = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getMainHandItem().getCount());
			context.takeScreenshot("nextech-cable-placed-by-player");
			check(placed >= 0, "use with a cable lays a cell inside the stone: " + placed);
			check(server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(9, Y, -3)).is(net.minecraft.world.level.block.Blocks.STONE)),
					"the stone is unchanged");
			context.getInput().holdShift();
			context.waitTicks(2);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(5);
			context.getInput().releaseShift();
			int removed = cellAt(server, 9, Y, -3);
			int countBack = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getMainHandItem().getCount());
			NexTechLog.MAIN.info("Player input: cable count {} -> {} -> {}, cell {} -> {}", countBefore, countAfter, countBack, placed, removed);
			check(removed == dev.nextech.core.network.cable.CableWorld.NO_CELL, "sneak-use takes the cell out: " + removed);

			// The analyzer, through real input: second hotbar slot, used on terminal 1.
			server.runCommand("give @p nextech:network_analyzer");
			server.runCommand("tp @p -2.5 " + Y + " -2.5 0 25");
			context.getInput().pressKey(options -> options.keyHotbarSlots[1]);
			context.waitTicks(5);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(5);
			context.takeScreenshot("nextech-analyzer");

			// Recovery command: the bare form only warns; "confirm" backs the index file up, then resets.
			java.nio.file.Path data = save.getSaveDirectory().resolve("data");
			server.runCommand("nextech cable reset-index");
			context.waitTicks(5);
			check(!hasBackup(data), "the warning alone changes nothing");
			server.runCommand("nextech cable reset-index confirm");
			context.waitTicks(5);
			check(hasBackup(data), "reset-index confirm keeps a backup of the index file in " + data);
		}
	}

	private static int cellAt(TestServerContext server, int x, int y, int z) {
		return server.computeOnServer(s -> NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow()
				.service(s.overworld()).world().cellAt(new CablePos(x, y, z)));
	}

	private static final int[][] TERMINALS = {{-3, Y, 0}, {6, Y, 0}, {3, Y, 3}, {-5, Y, 5}};

	private static String address(String description) {
		int i = description.indexOf("address=");
		return i < 0 ? "none" : description.substring(i + 8, description.indexOf(';', i));
	}

	private static boolean hasBackup(java.nio.file.Path dir) {
		try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.list(dir)) {
			return files.anyMatch(f -> f.getFileName().toString().startsWith("nextech_cable_chunks.idx.bak-"));
		} catch (java.io.IOException e) {
			return false;
		}
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	private static String describe(TestServerContext server, int x, int y, int z) {
		return server.computeOnServer(s -> {
			StringBuilder out = new StringBuilder();
			if (s.overworld().getBlockEntity(new BlockPos(x, y, z)) instanceof NetworkBlockEntity host) {
				host.describe((label, value) -> out.append(label).append('=').append(value).append("; "));
			}
			return out.toString();
		});
	}

	private static void setChannel(TestServerContext server, int x, int y, int z, int channel) {
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(x, y, z)) instanceof TerminalBlockEntity terminal) {
				terminal.setSettings(new TerminalState(channel, terminal.settings().wifiKey()));
			}
		});
	}

	private static void set(TestServerContext server, int x, int y, int z, String block) {
		server.runCommand("setblock " + x + " " + y + " " + z + " " + block);
	}
}
