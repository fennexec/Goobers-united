package dev.nextech.gametest;

import dev.nextech.mod.NexTechLog;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.content.energy.BatteryBlock;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.mod.content.network.LaptopBlock;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkBlock;
import dev.nextech.mod.content.network.ServerBlock;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;

/**
 * M12.1 visual review scene: the laptop, server and battery models in a real client, in every
 * state and orientation the reviewer has to see (day and night), in the inventory and hotbar, and
 * broken and placed again through real input. The screenshots are evidence for humans
 * (docs/screenshots/nextech-hw-*.png); the checks only guard the block states the pictures rely on.
 */
public final class HardwareVisualClientTest implements FabricClientGameTest {
	private static final int Y = -60;
	private static final Direction[] FACINGS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null) {
			return; // a multiplayer run (NexTechMultiplayerClientTest)
		}
		if (System.getenv("NEXTECH_CLIENT_ONLY") != null && !"hardware".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamerule doDaylightCycle false");
			server.runCommand("gamerule doWeatherCycle false");
			server.runCommand("time set noon");
			server.runCommand("fill -12 " + (Y - 2) + " -12 12 " + (Y - 1) + " 12 minecraft:smooth_stone");
			server.runCommand("fill -12 " + Y + " -12 12 " + (Y + 6) + " 12 minecraft:air");
			server.runCommand("gamemode creative @a");

			// row z=0: laptops, off (closed) then on (open) in the four facings
			for (int i = 0; i < 4; i++) {
				set(server, -7 + i * 2, Y, 0, "nextech:laptop[facing=" + FACINGS[i].getSerializedName() + "]");
				set(server, 1 + i * 2, Y, 0, "nextech:laptop[facing=" + FACINGS[i].getSerializedName() + "]");
			}
			// row z=3: powered servers (fuelled generator below), row z=6: unpowered servers
			for (int i = 0; i < 4; i++) {
				String facing = FACINGS[i].getSerializedName();
				set(server, -5 + i * 3, Y - 1, 3, "nextech:generator");
				server.runCommand("nextech energy fuel " + (-5 + i * 3) + " " + (Y - 1) + " 3 2560000");
				set(server, -5 + i * 3, Y, 3, "nextech:server[facing=" + facing + "]");
				set(server, -5 + i * 3, Y, 6, "nextech:server[facing=" + facing + "]");
			}
			// row z=9: batteries 0..4
			for (int n = 0; n <= 4; n++) {
				set(server, -4 + n * 2, Y, 9, "nextech:battery");
			}
			context.waitTicks(60); // bound, powered
			server.runOnServer(s -> {
				for (int i = 0; i < 4; i++) {
					if (s.overworld().getBlockEntity(new BlockPos(1 + i * 2, Y, 0)) instanceof LaptopBlockEntity laptop) {
						laptop.setCharge(LaptopBlockEntity.CAPACITY);
						check(laptop.switchOn(), "laptop " + i + " switches on");
					}
				}
			});
			setCharges(server);
			context.waitTicks(20);
			verifyStates(server);
			world.getClientWorld().waitForChunksRender();

			// overview from the north (the laptops' and north-facing servers' front side)
			shot(context, server, "nextech-hw-overview", 0.5, Y + 3.5, -6.5, 0, 28);
			shot(context, server, "nextech-hw-laptops-off", -3.5, Y + 1.0, -2.2, 0, 32);
			shot(context, server, "nextech-hw-laptops-on", 4.5, Y + 1.0, -2.2, 0, 32);
			shot(context, server, "nextech-hw-laptop-hinge", 1.5, Y + 0.6, 1.9, 180, 30);
			shot(context, server, "nextech-hw-servers-north", -0.5, Y + 2.0, -0.6, 0, 30);
			shot(context, server, "nextech-hw-servers-south", -0.5, Y + 2.5, 11.8, 180, 30);
			shot(context, server, "nextech-hw-server-close", -4.5, Y + 0.3, 1.2, 0, 14);
			shot(context, server, "nextech-hw-batteries", 0.5, Y + 0.5, 6.6, 0, 15);
			shot(context, server, "nextech-hw-batteries-top", 0.5, Y + 2.6, 7.0, 0, 45);
			server.runCommand("time set midnight");
			context.waitTicks(5);
			shot(context, server, "nextech-hw-night", 0.5, Y + 2.5, -3.5, 0, 25);
			shot(context, server, "nextech-hw-night-servers", -0.5, Y + 2.0, -0.6, 0, 30);
			shot(context, server, "nextech-hw-night-batteries", 0.5, Y + 0.5, 6.6, 0, 15);
			server.runCommand("time set noon");

			// items: hotbar (each held) and the survival inventory
			server.runCommand("clear @a");
			server.runCommand("give @p nextech:laptop");
			server.runCommand("give @p nextech:server");
			server.runCommand("give @p nextech:battery");
			server.runCommand("tp @p 0.5 " + Y + " -9.5 0 20");
			for (int slot = 0; slot < 3; slot++) {
				final int s = slot;
				context.getInput().pressKey(options -> options.keyHotbarSlots[s]);
				context.waitTicks(15);
				clearChat(context);
				context.takeScreenshot("nextech-hw-hotbar-" + (slot + 1));
			}
			server.runCommand("gamemode survival @a");
			context.waitTicks(5);
			context.runOnClient(c -> c.setScreen(new InventoryScreen(c.player)));
			context.waitTicks(10);
			clearChat(context);
			context.takeScreenshot("nextech-hw-inventory");
			context.runOnClient(c -> c.setScreen(null));
			server.runCommand("gamemode creative @a");
			context.waitTicks(5);

			// break and place again with real input, on an empty patch south-west of the rows
			breakAndPlace(context, server, 0, "nextech:laptop", -9, 12);
			breakAndPlace(context, server, 1, "nextech:server", -6, 12);
			breakAndPlace(context, server, 2, "nextech:battery", -3, 12);
			shot(context, server, "nextech-hw-replaced", -5.5, Y + 1.6, 9.0, 0, 30);
		}
	}

	/** Charges battery n to level n: empty, a sixth, a half, five sixths, full (BatteryBlock.level). */
	private static void setCharges(TestServerContext server) {
		server.runOnServer(s -> {
			for (int n = 0; n <= 4; n++) {
				long fe = n == 0 ? 0 : n == 4 ? BatteryBlockEntity.CAPACITY : BatteryBlockEntity.CAPACITY * (2L * n - 1) / 6;
				if (s.overworld().getBlockEntity(new BlockPos(-4 + n * 2, Y, 9)) instanceof BatteryBlockEntity battery) {
					((SimpleEnergyStorage) battery.capabilities().get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow()).restore(fe, 0);
				}
			}
		});
	}

	private static void verifyStates(TestServerContext server) {
		server.runOnServer(s -> {
			for (int i = 0; i < 4; i++) {
				BlockState off = s.overworld().getBlockState(new BlockPos(-7 + i * 2, Y, 0));
				BlockState on = s.overworld().getBlockState(new BlockPos(1 + i * 2, Y, 0));
				check(!off.getValue(LaptopBlock.ON) && on.getValue(LaptopBlock.ON), "laptop " + i + " off/on: " + off + " " + on);
				check(on.getValue(LaptopBlock.FACING) == FACINGS[i], "laptop facing " + on);
				BlockState powered = s.overworld().getBlockState(new BlockPos(-5 + i * 3, Y, 3));
				BlockState unpowered = s.overworld().getBlockState(new BlockPos(-5 + i * 3, Y, 6));
				check(powered.getValue(NetworkBlock.POWERED) && !unpowered.getValue(NetworkBlock.POWERED),
						"server " + i + " powered/unpowered: " + powered + " " + unpowered);
				check(powered.getValue(ServerBlock.FACING) == FACINGS[i] && unpowered.getValue(ServerBlock.FACING) == FACINGS[i],
						"server facing " + powered);
			}
			for (int n = 0; n <= 4; n++) {
				BlockState b = s.overworld().getBlockState(new BlockPos(-4 + n * 2, Y, 9));
				check(b.getValue(BatteryBlock.CHARGE) == new int[] {0, 2, 4, 5, 8}[n], "battery " + n + " shows charge " + b);
			}
		});
	}

	/**
	 * Breaks a freshly set block with the attack key and places the held item back with the use
	 * key, standing south of the spot and looking north: a facing block then faces the player
	 * (south).
	 */
	private static void breakAndPlace(ClientGameTestContext context, TestServerContext server, int slot, String id, int x, int z) {
		set(server, x, Y, z, id);
		server.runCommand("tp @p " + (x + 0.5) + " " + Y + " " + (z + 2.3) + " 180 41");
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyAttack);
		context.waitTicks(10);
		check(server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(x, Y, z)).isAir()), id + " broken by the attack key");
		context.getInput().pressKey(options -> options.keyHotbarSlots[slot]);
		context.waitTicks(3);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(10);
		BlockState placed = server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(x, Y, z)));
		NexTechLog.MAIN.info("Placed again: {}", placed);
		check(BuiltInRegistries.BLOCK.getKey(placed.getBlock()).toString().equals(id), id + " placed by the use key: " + placed);
		if (placed.hasProperty(ServerBlock.FACING)) {
			check(placed.getValue(ServerBlock.FACING) == Direction.SOUTH, id + " faces the player: " + placed);
		}
	}

	private static void shot(ClientGameTestContext context, TestServerContext server, String name, double x, double y, double z,
			float yaw, float pitch) {
		server.runCommand("tp @p " + x + " " + y + " " + z + " " + yaw + " " + pitch);
		context.waitTicks(15);
		clearChat(context);
		context.takeScreenshot(name);
	}

	/** Command feedback ("game mode updated") would cover the models. */
	private static void clearChat(ClientGameTestContext context) {
		context.runOnClient(c -> c.gui.getChat().clearMessages(false));
		context.waitTick();
	}

	private static void set(TestServerContext server, int x, int y, int z, String block) {
		server.runCommand("setblock " + x + " " + y + " " + z + " " + block);
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}
