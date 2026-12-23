package dev.nextech.gametest;

import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlock;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.BatteryClaim;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.UUID;

/**
 * Battery banks, phase 7 review scene (docs/BATTERY_BANKS.md §12 H): joined casings, bank gauges and
 * the fault light in a real client. The {@code nextech-bank-*} screenshots are for the reviewer; the checks
 * guard the client's block states the pictures rely on. {@code NEXTECH_CLIENT_ONLY=banks} runs only this scene.
 */
public final class BatteryBankVisualClientTest implements FabricClientGameTest {
	private static final int Y = -60;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null) {
			return;
		}
		if (System.getenv("NEXTECH_CLIENT_ONLY") != null && !"banks".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamerule doDaylightCycle false");
			server.runCommand("gamerule doWeatherCycle false");
			server.runCommand("time set noon");
			server.runCommand("gamemode creative @a");
			server.runCommand("fill -20 " + (Y - 1) + " -8 20 " + (Y - 1) + " 20 minecraft:smooth_stone");
			server.runCommand("fill -20 " + Y + " -8 20 " + (Y + 7) + " 20 minecraft:air");

			fill(server, -9, Y, 0, -9, Y, 0);      // single cell
			fill(server, -7, Y, 0, -4, Y, 0);      // line of 4
			fill(server, -2, Y, 0, -1, Y + 1, 1);  // 2 x 2 x 2
			fill(server, 1, Y, 0, 3, Y, 0);        // L: 3 east, 2 more towards the viewer
			fill(server, 1, Y, -2, 1, Y, -1);
			fill(server, 5, Y, 0, 5, Y + 2, 0);    // tower of 3
			fill(server, 7, Y, 0, 10, Y, 0);       // row of 4, its east half to be unloaded
			fill(server, -2, Y, 9, 2, Y + 3, 12);  // 80 cells: over the limit
			fill(server, 12, Y, 0, 15, Y + 3, 3);  // 4 x 4 x 4
			for (int i = 0; i < 3; i++) {
				fill(server, -14 + i, Y, 0, -14 + i, Y + 2 - i, 0); // stairs 3, 2, 1 high
			}
			context.waitTicks(30);
			charge(server, new BlockPos(-9, Y, 0), 50_000);
			charge(server, new BlockPos(-7, Y, 0), 100_000); // mixed: 1 full cell, then 50,000, 0, 0 -> bank 37 %
			charge(server, new BlockPos(-6, Y, 0), 50_000);
			for (BlockPos p : BlockPos.betweenClosed(-2, Y, 0, -1, Y + 1, 1)) {
				charge(server, p.immutable(), 100_000);
			}
			charge(server, new BlockPos(3, Y, 0), 100_000);
			charge(server, new BlockPos(5, Y, 0), 100_000);
			charge(server, new BlockPos(5, Y + 1, 0), 100_000);
			charge(server, new BlockPos(7, Y, 0), 100_000);
			charge(server, new BlockPos(8, Y, 0), 100_000);
			charge(server, new BlockPos(0, Y + 1, 9), 100_000);
			for (BlockPos p : BlockPos.betweenClosed(12, Y, 0, 15, Y + 2, 3)) {
				charge(server, p.immutable(), 90_000);
			}
			for (int i = 0; i < 3; i++) {
				charge(server, new BlockPos(-14 + i, Y, 0), 90_000);
			}
			context.waitTicks(10);
			world.getClientWorld().waitForChunksRender();

			String particle = context.computeOnClient(c -> c.getBlockRenderer().getBlockModel(EnergyContent.BATTERY.defaultBlockState())
					.particleIcon().contents().name().toString());
			if (!particle.equals("nextech:block/battery_frame")) {
				throw new AssertionError("the battery's model did not load, its particle is " + particle);
			}
			expect(context, new BlockPos(-9, Y, 0), 4, false);
			expect(context, new BlockPos(-4, Y, 0), 3, false, Direction.WEST);
			expect(context, new BlockPos(-2, Y, 0), 8, false, Direction.EAST, Direction.UP, Direction.SOUTH);
			expect(context, new BlockPos(1, Y, 0), 2, false, Direction.EAST, Direction.NORTH);
			expect(context, new BlockPos(5, Y + 1, 0), 7, false, Direction.UP, Direction.DOWN);
			expect(context, new BlockPos(0, Y + 1, 9), 8, true);
			expect(context, new BlockPos(1, Y + 1, 9), 0, true);

			server.runCommand("setblock 8 " + (Y + 2) + " -6 minecraft:barrier"); // to stand on
			server.runCommand("setblock 14 " + (Y + 4) + " -3 minecraft:barrier");
			shot(context, server, "nextech-bank-overview", 0.5, Y + 3.0, -8.5, 0, 22);
			shot(context, server, "nextech-bank-single-and-line", -6.5, Y + 0.6, -3.2, 0, 20);
			shot(context, server, "nextech-bank-cube", -3.4, Y + 1.8, -2.4, -35, 32);
			shot(context, server, "nextech-bank-l-shape", 4.6, Y + 1.6, -3.6, 35, 32);
			shot(context, server, "nextech-bank-l-inner-corner", 3.0, Y + 0.4, -1.4, 50, 45);
			shot(context, server, "nextech-bank-tower", 5.5, Y + 0.8, -3.4, 0, 10);
			shot(context, server, "nextech-bank-stairs", -12.5, Y + 0.8, -3.6, 0, 12);
			shot(context, server, "nextech-bank-big", 8.5, Y + 3.0, -5.5, -40, 16);
			shot(context, server, "nextech-bank-top", 14.5, Y + 5.0, -2.5, 0, 38);
			shot(context, server, "nextech-bank-oversized", 0.5, Y + 2.0, 4.2, 0, 14);
			shot(context, server, "nextech-bank-far", 0.5, Y + 6.0, -40.5, 0, 10);

			// PARTIAL: two hosts leave as at a chunk unload; their blocks keep the last picture
			shot(context, server, "nextech-bank-before-partial", 9.0, Y + 0.8, -3.6, 0, 20);
			server.runOnServer(s -> {
				for (int x = 9; x <= 10; x++) {
					NexTechRuntime.devices().orElseThrow().hostUnloaded(s.overworld(), (DeviceHostBlockEntity) s.overworld().getBlockEntity(new BlockPos(x, Y, 0)));
				}
			});
			context.waitTicks(10);
			expect(context, new BlockPos(8, Y, 0), 8, false, Direction.WEST);
			shot(context, server, "nextech-bank-partial", 9.0, Y + 0.8, -3.6, 0, 20);

			// split the line: the full cell alone, the other two empty
			server.runCommand("setblock -6 " + Y + " 0 minecraft:air");
			context.waitTicks(10);
			expect(context, new BlockPos(-7, Y, 0), 8, false);
			expect(context, new BlockPos(-5, Y, 0), 0, false, Direction.EAST);
			shot(context, server, "nextech-bank-after-split", -6.5, Y + 0.6, -3.2, 0, 20);

			server.runCommand("time set midnight");
			context.waitTicks(5);
			shot(context, server, "nextech-bank-night", 0.5, Y + 3.0, -8.5, 0, 22);
			shot(context, server, "nextech-bank-night-big", 8.5, Y + 3.0, -5.5, -40, 16);
			shot(context, server, "nextech-bank-night-oversized", 0.5, Y + 2.0, 4.2, 0, 14);
			server.runCommand("time set noon");

			// a charged battery's item and tooltip
			server.runOnServer(s -> {
				ItemStack stack = new ItemStack(EnergyContent.BATTERY);
				stack.set(EnergyContent.BATTERY_CLAIM, new BatteryClaim(UUID.randomUUID(), 62_500, StorageMode.INPUT_ONLY));
				var player = s.getPlayerList().getPlayers().getFirst();
				player.getInventory().clearContent();
				player.getInventory().setItem(0, stack);
			});
			server.runCommand("gamemode survival @a");
			context.waitTicks(5);
			context.runOnClient(c -> c.setScreen(new InventoryScreen(c.player)));
			context.waitTicks(3);
			double[] slot = context.computeOnClient(c -> { // the first hotbar slot's centre in the 176 x 166 inventory
				double scale = c.getWindow().getGuiScale();
				return new double[] {((c.screen.width - 176) / 2 + 16) * scale, ((c.screen.height - 166) / 2 + 150) * scale};
			});
			context.getInput().setCursorPos(slot[0], slot[1]);
			context.waitTicks(5);
			context.takeScreenshot("nextech-bank-claimed-item");
			context.runOnClient(c -> c.setScreen(null));
		}
	}

	private static void fill(TestServerContext server, int x1, int y1, int z1, int x2, int y2, int z2) {
		server.runCommand("fill " + x1 + " " + y1 + " " + z1 + " " + x2 + " " + y2 + " " + z2 + " nextech:battery");
	}

	private static void charge(TestServerContext server, BlockPos pos, long fe) {
		server.runOnServer(s -> ((SimpleEnergyStorage) NexTechRuntime.energy().orElseThrow().nodeAt(s.overworld(), pos).orElseThrow()
				.endpoints().orElseThrow().storage()).restore(Math.min(fe, BatteryBlockEntity.CAPACITY), 0));
	}

	/** The client's own block state shows exactly this. */
	private static void expect(ClientGameTestContext context, BlockPos pos, int charge, boolean fault, Direction... joined) {
		BlockState have = context.computeOnClient(c -> c.level.getBlockState(pos));
		BlockState want = EnergyContent.BATTERY.defaultBlockState().setValue(BatteryBlock.CHARGE, charge).setValue(BatteryBlock.FAULT, fault);
		for (Direction d : joined) {
			want = want.setValue(BatteryBlock.JOINED.get(d), true);
		}
		if (have != want) {
			throw new AssertionError("client at " + pos.toShortString() + " shows " + have + ", expected " + want);
		}
	}

	private static void shot(ClientGameTestContext context, TestServerContext server, String name, double x, double y, double z,
			float yaw, float pitch) {
		server.runCommand("tp @p " + x + " " + y + " " + z + " " + yaw + " " + pitch);
		context.waitTicks(15);
		context.runOnClient(c -> c.gui.getChat().clearMessages(false));
		context.waitTick();
		context.takeScreenshot(name);
	}
}
