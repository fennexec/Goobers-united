package dev.nextech.gametest;

import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.PresenceSensorBlockEntity;
import dev.nextech.mod.content.energy.PresenceSensorState;
import dev.nextech.mod.device.DeviceMounting;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;

/**
 * H3 visual review scene: the seven mounted devices in every mount they support (floor, wall,
 * ceiling), all four facings of each mount for the router, by day and night, and a wall mount
 * placed through real input. The screenshots ({@code nextech-mount-*}) are evidence for humans; the
 * checks guard the block states the pictures rely on.
 *
 * <p>M12.3 adds the hardware review ({@code nextech-m123-*}): a gallery of every state of every
 * device on the floor, facing south (the powered ones on fuelled generators), a close-up and an
 * angled view of each device, each device in its mounts, the ceiling-mounted markings from below, the
 * gallery at night, and the seven items held, in the hotbar and in the inventory. The states each
 * gallery block really has when photographed are logged. The presence sensors show all three real
 * states: unpowered (off), powered with its radius set to 1 block the way the Devices app sets it and
 * the camera farther away (active), and powered with the default radius and the camera inside it
 * (detecting).
 */
public final class MountedDeviceClientTest implements FabricClientGameTest {
	private static final int Y = -60;
	private static final String[] DEVICES = {"router", "network_switch", "access_point", "terminal", "circuit_breaker", "power_switch",
			"presence_sensor"};
	private static final boolean[] CEILING = {true, true, true, false, false, false, true};
	private static final String[] FACINGS = {"north", "east", "south", "west"};

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null) {
			return;
		}
		if (System.getenv("NEXTECH_CLIENT_ONLY") != null && !"mounting".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamerule doDaylightCycle false");
			server.runCommand("gamerule doWeatherCycle false");
			server.runCommand("time set noon");
			server.runCommand("fill -14 " + (Y - 2) + " -14 14 " + (Y - 1) + " 14 minecraft:smooth_stone");
			server.runCommand("fill -14 " + Y + " -14 14 " + (Y + 8) + " 14 minecraft:air");
			server.runCommand("gamemode creative @a");

			// the wall: stone at z = 4; the ceiling: a stone slab of blocks over z = 0..3 at Y + 4
			server.runCommand("fill -12 " + Y + " 4 12 " + (Y + 4) + " 4 minecraft:stone");
			server.runCommand("fill -12 " + (Y + 4) + " 0 12 " + (Y + 4) + " 3 minecraft:stone");
			for (int i = 0; i < DEVICES.length; i++) {
				int x = -9 + i * 3;
				set(server, x, Y, 0, "nextech:" + DEVICES[i] + "[face=floor,facing=north]");
				set(server, x, Y + 1, 3, "nextech:" + DEVICES[i] + "[face=wall,facing=north]");
				if (CEILING[i]) {
					set(server, x, Y + 3, 1, "nextech:" + DEVICES[i] + "[face=ceiling,facing=north]");
				}
			}
			// the router's four facings: floor row at z = -6, ceiling row at z = -6 (hanging from y + 4),
			// wall units on the four sides of a pillar at x = 9, z = -7
			server.runCommand("fill -12 " + (Y + 4) + " -8 4 " + (Y + 4) + " -5 minecraft:stone");
			server.runCommand("fill 9 " + Y + " -7 9 " + (Y + 3) + " -7 minecraft:stone");
			for (int f = 0; f < 4; f++) {
				set(server, -9 + f * 3, Y, -6, "nextech:router[face=floor,facing=" + FACINGS[f] + "]");
				set(server, -9 + f * 3, Y + 3, -6, "nextech:router[face=ceiling,facing=" + FACINGS[f] + "]");
			}
			set(server, 9, Y + 1, -8, "nextech:router[face=wall,facing=north]");
			set(server, 10, Y + 1, -7, "nextech:router[face=wall,facing=east]");
			set(server, 9, Y + 1, -6, "nextech:router[face=wall,facing=south]");
			set(server, 8, Y + 1, -7, "nextech:router[face=wall,facing=west]");
			context.waitTicks(40);
			verify(server);
			world.getClientWorld().waitForChunksRender();

			shot(context, server, "nextech-mount-overview", 0.5, Y + 2.2, -4.5, 0, 12);
			shot(context, server, "nextech-mount-floor", -3.5, Y + 1.2, -2.6, 0, 20);
			shot(context, server, "nextech-mount-floor-side", -11.5, Y + 1.0, 0.5, -90, 15);
			shot(context, server, "nextech-mount-wall", 0.5, Y + 1.6, -0.5, 0, 5);
			shot(context, server, "nextech-mount-wall-side", -12.5, Y + 1.8, 2.0, -60, 12);
			shot(context, server, "nextech-mount-ceiling", -3.5, Y + 0.5, -1.5, 0, -35);
			shot(context, server, "nextech-mount-router-floor-facings", -4.5, Y + 2.0, -10.0, 0, 30);
			shot(context, server, "nextech-mount-router-ceiling-facings", -4.5, Y + 0.2, -10.0, 0, -22);
			shot(context, server, "nextech-mount-router-wall-facings", 9.5, Y + 1.4, -11.5, 0, 12);
			shot(context, server, "nextech-mount-router-wall-facings-south", 9.5, Y + 1.4, -2.5, 180, 12);
			server.runCommand("time set midnight");
			context.waitTicks(5);
			shot(context, server, "nextech-mount-night", 0.5, Y + 2.2, -4.5, 0, 12);
			server.runCommand("time set noon");

			// real input: a router placed against the wall from the north (clicking its north face)
			server.runCommand("clear @a");
			server.runCommand("give @p nextech:router");
			server.runCommand("tp @p 11.5 " + Y + " 1.0 0 0"); // yaw 0 looks south: the wall's north face 2.5 blocks ahead at eye height
			context.waitTicks(10);
			context.getInput().pressKey(options -> options.keyHotbarSlots[0]);
			context.waitTicks(3);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(10);
			BlockState placed = server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(11, Y + 1, 3)));
			NexTechLog.MAIN.info("Mounted by the use key: {}", placed);
			check(BuiltInRegistries.BLOCK.getKey(placed.getBlock()).toString().equals("nextech:router")
					&& placed.getValue(DeviceMounting.ALL_MOUNTS) == AttachFace.WALL && placed.getValue(DeviceMounting.FACING) == Direction.NORTH,
					"the use key on a wall's face mounts the router on it, facing out: " + placed);
			shot(context, server, "nextech-mount-placed", 11.5, Y + 1.3, 0.5, 0, 8);

			hardwareReview(context, world, server);
		}
	}

	/** One gallery block: its x, the state set, and whether a fuelled generator sits under it. */
	private record Exhibit(int x, String state, boolean generator) {
	}

	private static final int GZ = 9; // the gallery row, fronts facing south (toward the open floor)
	private static final Exhibit[][] GALLERY = {
			{new Exhibit(-10, "router[face=floor,facing=south]", false), new Exhibit(-9, "router[face=floor,facing=south]", true)},
			{new Exhibit(-7, "network_switch[face=floor,facing=south]", false),
					new Exhibit(-6, "network_switch[face=floor,facing=south]", true)},
			{new Exhibit(-4, "access_point[face=floor,facing=south]", false), new Exhibit(-3, "access_point[face=floor,facing=south]", true)},
			{new Exhibit(-1, "terminal[face=floor,facing=south]", false),
					new Exhibit(0, "terminal[face=floor,facing=south,online=true]", true),
					new Exhibit(1, "terminal[face=floor,facing=south,online=true,lit=true]", true)},
			{new Exhibit(3, "circuit_breaker[face=floor,facing=south]", false),
					new Exhibit(4, "circuit_breaker[face=floor,facing=south,tripped=true]", false)},
			{new Exhibit(6, "power_switch[face=floor,facing=south]", false),
					new Exhibit(7, "power_switch[face=floor,facing=south,closed=true]", false)},
			{new Exhibit(9, "presence_sensor[face=floor,facing=south]", false),
					new Exhibit(10, "presence_sensor[face=floor,facing=south]", true),
					new Exhibit(11, "presence_sensor[face=floor,facing=south]", true)},
	};

	private static void hardwareReview(ClientGameTestContext context, TestSingleplayerContext world, TestServerContext server) {
		// more open floor south of the gallery, for the overview camera
		server.runCommand("fill -14 " + (Y - 2) + " 15 14 " + (Y - 1) + " 26 minecraft:smooth_stone");
		server.runCommand("fill -14 " + Y + " 15 14 " + (Y + 8) + " 26 minecraft:air");
		for (Exhibit[] device : GALLERY) {
			for (Exhibit e : device) {
				if (e.generator()) {
					set(server, e.x(), Y - 1, GZ, "nextech:generator");
					server.runCommand("nextech energy fuel " + e.x() + " " + (Y - 1) + " " + GZ + " 2560000");
				}
				set(server, e.x(), Y, GZ, "nextech:" + e.state());
			}
		}
		context.waitTicks(60);
		// states the game owns: the breaker is tripped the way a hand trips it; the terminal's signal
		// pulse is set again after binding (which scheduled the end of the first), so it lasts the photos
		server.runCommand("nextech energy breaker 4 " + Y + " " + GZ + " trip");
		set(server, 1, Y, GZ, "nextech:terminal[face=floor,facing=south,online=true,lit=true]");
		// the active sensor watches 1 block (as the Devices app sets a radius); the detecting one keeps 8
		server.runOnServer(s -> {
			BlockPos pos = new BlockPos(10, Y, GZ);
			if (s.overworld().getBlockEntity(pos) instanceof PresenceSensorBlockEntity sensor && sensor.deviceId().isPresent()) {
				NexTechRuntime.devices().orElseThrow().states().put(sensor.deviceId().get(), PresenceSensorState.SPEC, new PresenceSensorState(1));
				sensor.radiusChanged();
			} else {
				throw new AssertionError("the active presence sensor is not bound");
			}
		});
		context.waitTicks(10);
		logStates(server, "gallery set up");
		world.getClientWorld().waitForChunksRender();

		double back = GZ + 11.0; // the overview camera, south of the row, sees all of it
		shot(context, server, "nextech-m123-gallery", 0.5, Y + 4.0, back, 180, 20);
		String[] names = {"router", "switch", "access-point", "terminal", "breaker", "power-switch", "presence-sensor"};
		for (int i = 0; i < GALLERY.length; i++) {
			Exhibit[] device = GALLERY[i];
			double centre = (device[0].x() + device[device.length - 1].x()) / 2.0 + 0.5;
			shot(context, server, "nextech-m123-" + names[i], centre, Y + 0.1, GZ + 2.45, 180, 38);
			if (i == GALLERY.length - 1) {
				logStates(server, "presence sensors photographed");
			}
			shot(context, server, "nextech-m123-" + names[i] + "-angle", centre + 1.6, Y + 0.3, GZ + 2.3, 140, 34);
			// mounts: floor z = 0, ceiling z = 1 (y + 3), wall z = 3 (y + 1), from farther north, slightly west
			int x = -9 + i * 3;
			shot(context, server, "nextech-m123-" + names[i] + "-mounts", x - 0.6, Y + 0.6, -3.4, -12, 2);
		}
		// ceiling markings, read from below and in front (router, switch, access point)
		for (int i = 0; i < 3; i++) {
			int x = -9 + i * 3;
			shot(context, server, "nextech-m123-" + names[i] + "-ceiling", x + 0.5, Y + 1.0, -0.4, 0, -24);
			shot(context, server, "nextech-m123-" + names[i] + "-ceiling-close", x + 0.5, Y + 1.25, 0.15, 0, -55);
		}
		server.runCommand("time set midnight");
		context.waitTicks(5);
		shot(context, server, "nextech-m123-gallery-night", 0.5, Y + 4.0, back, 180, 20);
		shot(context, server, "nextech-m123-router-night", -9.0, Y + 0.1, GZ + 2.45, 180, 38);
		shot(context, server, "nextech-m123-terminal-night", 0.5, Y + 0.1, GZ + 2.45, 180, 38);
		shot(context, server, "nextech-m123-presence-sensor-night", 10.5, Y + 0.1, GZ + 2.45, 180, 38);
		server.runCommand("time set noon");

		// items: each held, then the survival inventory
		server.runCommand("clear @a");
		for (String item : DEVICES) {
			server.runCommand("give @p nextech:" + item);
		}
		server.runCommand("tp @p 0.5 " + Y + " -12.5 0 20");
		for (int slot = 0; slot < DEVICES.length; slot++) {
			final int n = slot;
			context.getInput().pressKey(options -> options.keyHotbarSlots[n]);
			context.waitTicks(15);
			context.runOnClient(c -> c.gui.getChat().clearMessages(false));
			context.waitTick();
			context.takeScreenshot("nextech-m123-hotbar-" + DEVICES[slot]);
		}
		server.runCommand("gamemode survival @a");
		context.waitTicks(5);
		context.runOnClient(c -> c.setScreen(new InventoryScreen(c.player)));
		context.waitTicks(10);
		context.runOnClient(c -> c.gui.getChat().clearMessages(false));
		context.waitTick();
		context.takeScreenshot("nextech-m123-inventory");
		context.runOnClient(c -> c.setScreen(null));
		server.runCommand("gamemode creative @a");
		context.waitTicks(5);
	}

	private static void logStates(TestServerContext server, String when) {
		server.runOnServer(s -> {
			for (Exhibit[] device : GALLERY) {
				for (Exhibit e : device) {
					BlockPos pos = new BlockPos(e.x(), Y, GZ);
					String radius = s.overworld().getBlockEntity(pos) instanceof PresenceSensorBlockEntity p ? " radius " + p.radius() : "";
					NexTechLog.MAIN.info("M12.3 gallery ({}) x={} set {} (generator {}): now {}{}", when, e.x(), e.state(), e.generator(),
							s.overworld().getBlockState(pos), radius);
				}
			}
		});
	}

	private static void verify(TestServerContext server) {
		server.runOnServer(s -> {
			for (int i = 0; i < DEVICES.length; i++) {
				int x = -9 + i * 3;
				state(s.overworld().getBlockState(new BlockPos(x, Y, 0)), DEVICES[i], "floor");
				state(s.overworld().getBlockState(new BlockPos(x, Y + 1, 3)), DEVICES[i], "wall");
				if (CEILING[i]) {
					state(s.overworld().getBlockState(new BlockPos(x, Y + 3, 1)), DEVICES[i], "ceiling");
				}
			}
		});
	}

	private static void state(BlockState state, String device, String mount) {
		String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
		check(id.equals(device), device + " " + mount + ": " + state);
		check(state.toString().contains("face=" + mount) && state.toString().contains("facing=north"), device + " " + mount + ": " + state);
	}

	private static void shot(ClientGameTestContext context, TestServerContext server, String name, double x, double y, double z,
			float yaw, float pitch) {
		server.runCommand("tp @p " + x + " " + y + " " + z + " " + yaw + " " + pitch);
		context.waitTicks(15);
		context.runOnClient(c -> c.gui.getChat().clearMessages(false));
		context.waitTick();
		context.takeScreenshot(name);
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
