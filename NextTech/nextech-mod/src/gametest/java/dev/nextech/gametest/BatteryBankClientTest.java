package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryClaim;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/**
 * Battery banks, phase 4 acceptance E2 (docs/BATTERY_BANKS.md §5.3, §12 E2): a refusal decided only on
 * the server, through the real client. The client has no group index, so it predicts the placement of
 * a 65th cell next to its player's 64-cell bank; the server refuses it. After the round trip the
 * client shows no block at the target, the client's stack equals the server's, and nothing was lost
 * or duplicated, for a plain stack and for a claim-bearing battery. The player is in survival, where the
 * client's prediction consumes the item. A placement away from the bank
 * (control) goes through the same input path and succeeds.
 */
public final class BatteryBankClientTest implements FabricClientGameTest {
	private static final int Y = -60;
	private static final BlockPos TARGET = new BlockPos(4, Y, 0);

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null || System.getenv("NEXTECH_CLIENT_ONLY") != null) {
			return;
		}
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamerule doDaylightCycle false");
			server.runCommand("gamemode survival @p"); // creative would restore the client's count by itself (MultiPlayerGameMode)
			server.runCommand("fill -6 " + (Y - 1) + " -6 12 " + (Y - 1) + " 12 minecraft:smooth_stone");
			server.runCommand("fill -6 " + Y + " -6 12 " + (Y + 6) + " 12 minecraft:air");
			server.runCommand("fill 0 " + Y + " 0 3 " + (Y + 3) + " 3 nextech:battery"); // 64 cells
			context.waitTicks(5);
			// the cube belongs to the client's player: the same key as a placement by that player
			server.runOnServer(s -> {
				UUID owner = s.getPlayerList().getPlayers().getFirst().getUUID();
				for (int x = 0; x <= 3; x++) {
					for (int y = Y; y <= Y + 3; y++) {
						for (int z = 0; z <= 3; z++) {
							DeviceId id = ((DeviceHostBlockEntity) s.overworld().getBlockEntity(new BlockPos(x, y, z))).deviceId().orElseThrow();
							NexTechRuntime.devices().orElseThrow().registry().setOwnership(id, OwnershipState.KNOWN_OWNER, owner);
						}
					}
				}
			});
			context.waitTicks(5);
			int members = server.computeOnServer(s -> NexTechRuntime.energy().orElseThrow()
					.bank(((DeviceHostBlockEntity) s.overworld().getBlockEntity(new BlockPos(0, Y, 0))).deviceId().orElseThrow())
					.map(v -> v.members().size()).orElse(0));
			check(members == 64, "the player's bank has " + members + " cells, not 64");
			world.getClientWorld().waitForChunksRender();

			refused(context, server, "plain stack", new ItemStack(EnergyContent.BATTERY, 3));
			ItemStack claimed = new ItemStack(EnergyContent.BATTERY, 1);
			claimed.set(EnergyContent.BATTERY_CLAIM, new BatteryClaim(UUID.randomUUID(), 12_345, dev.nextech.core.energy.StorageMode.INPUT_ONLY));
			refused(context, server, "claim-bearing item", claimed);

			// control: the same input path places a battery away from the bank
			hold(context, server, new ItemStack(EnergyContent.BATTERY, 3));
			server.runCommand("tp @p 11.5 " + Y + " 6.5 90 39"); // the same aim: the floor top at about x 9.5, placing at (9, Y, 6)
			context.waitTicks(5);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(10);
			boolean placed = server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(9, Y, 6)).is(EnergyContent.BATTERY));
			int serverCount = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getMainHandItem().getCount());
			int clientCount = context.computeOnClient(c -> c.player.getMainHandItem().getCount());
			check(placed && serverCount == 2 && clientCount == 2, "control placement: placed " + placed + ", server " + serverCount + ", client "
					+ clientCount);
			NexTechLog.MAIN.info("E2 control: placed away from the bank, stack 3 -> 2 on server and client");
		}
	}

	private static void hold(ClientGameTestContext context, TestServerContext server, ItemStack stack) {
		server.runOnServer(s -> {
			ServerPlayer p = s.getPlayerList().getPlayers().getFirst();
			p.getInventory().clearContent();
			p.getInventory().setSelectedSlot(0);
			p.setItemInHand(InteractionHand.MAIN_HAND, stack.copy());
			p.containerMenu.broadcastChanges();
		});
		context.waitTicks(5);
	}

	/**
	 * Looks at the floor's top face next to the bank from (6.5, Y, 0.5) and presses "use": the placement
	 * position is (4, Y, 0), beside the bank, and the server must refuse the 65th cell. (Aiming at a battery
	 * would inspect it instead of placing.)
	 */
	private static void refused(ClientGameTestContext context, TestServerContext server, String what, ItemStack stack) {
		hold(context, server, stack);
		server.runCommand("tp @p 6.5 " + Y + " 0.5 90 39"); // eyes at Y + 1.62; the ray meets the floor's top (y = Y) at x of about 4.5
		context.waitTicks(5);
		int before = context.computeOnClient(c -> c.player.getMainHandItem().getCount());
		check(before == stack.getCount(), what + ": the client holds " + before + " before the click");
		context.getInput().pressKey(options -> options.keyUse);
		StringBuilder seen = new StringBuilder(); // the client's count and target block, tick by tick: shows the prediction and its correction
		for (int t = 0; t < 10; t++) {
			int n = context.computeOnClient(c -> c.player.getMainHandItem().getCount());
			boolean b = context.computeOnClient(c -> !c.level.getBlockState(TARGET).isAir());
			seen.append(n).append(b ? "B " : " ");
			context.waitTicks(1);
		}
		NexTechLog.MAIN.info("E2 {}: client after the click, per tick (count, B = block shown): {}", what, seen);
		check(seen.toString().contains("B") || !seen.toString().startsWith(stack.getCount() + " "), what
				+ ": the click was no placement attempt (the client never predicted one): " + seen);
		boolean serverBlock = server.computeOnServer(s -> !s.overworld().getBlockState(TARGET).isAir());
		boolean clientBlock = context.computeOnClient(c -> !c.level.getBlockState(TARGET).isAir());
		ItemStack serverHand = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getMainHandItem().copy());
		ItemStack clientHand = context.computeOnClient(c -> c.player.getMainHandItem().copy());
		int serverTotal = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getInventory().countItem(EnergyContent.BATTERY.asItem()));
		int clientTotal = context.computeOnClient(c -> c.player.getInventory().countItem(EnergyContent.BATTERY.asItem()));
		NexTechLog.MAIN.info("E2 {}: server block {}, client block {}, server hand {}, client hand {}, totals {}/{}", what, serverBlock, clientBlock,
				serverHand, clientHand, serverTotal, clientTotal);
		check(!serverBlock, what + ": the server placed the 65th cell");
		check(!clientBlock, what + ": the client still shows its predicted block");
		check(ItemStack.matches(stack, serverHand), what + ": the server's stack changed: " + serverHand);
		check(ItemStack.matches(stack, clientHand), what + ": the client's stack was not corrected: " + clientHand);
		check(serverTotal == stack.getCount() && clientTotal == stack.getCount(), what + ": items lost or duplicated: server " + serverTotal
				+ ", client " + clientTotal);
	}
}
