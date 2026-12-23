package dev.nextech.gametest;

import dev.nextech.client.GeneratorScreen;
import dev.nextech.mod.content.energy.GeneratorBlock;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.GeneratorMenu;
import dev.nextech.mod.content.energy.RedstoneControl;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.PipeBlock;
import org.lwjgl.glfw.GLFW;

/**
 * Generator and solar panels: how they look (every side, fuel levels, joined panels, day and night)
 * and the generator's screen through real clicks. {@code NEXTECH_CLIENT_ONLY=power} runs only this scene.
 */
public final class PowerDeviceClientTest implements FabricClientGameTest {
	private static final int Y = -60;
	private static final BlockPos GENERATOR = new BlockPos(0, Y, 0);

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null
				|| System.getenv("NEXTECH_CLIENT_ONLY") != null && !"power".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamerule doDaylightCycle false");
			server.runCommand("gamerule doWeatherCycle false");
			server.runCommand("time set noon");
			server.runCommand("fill -14 " + (Y - 2) + " -14 14 " + (Y - 1) + " 14 minecraft:smooth_stone");
			server.runCommand("fill -14 " + Y + " -14 14 " + (Y + 6) + " 14 minecraft:air");
			server.runCommand("gamemode survival @a");
			set(server, GENERATOR, "nextech:generator[facing=north]");
			// a lamp takes its power, so it burns
			set(server, GENERATOR.south(), "nextech:electric_lamp");
			String[] facings = {"north", "east", "south", "west"};
			for (int i = 0; i < 4; i++) {
				set(server, new BlockPos(-8 + i * 2, Y, 4), "nextech:generator[facing=" + facings[i] + "]");
			}
			for (int x = 3; x < 6; x++) {
				for (int z = 3; z < 5; z++) {
					set(server, new BlockPos(x, Y, z), "nextech:solar_panel");
				}
			}
			set(server, new BlockPos(5, Y, 5), "nextech:solar_panel");
			set(server, new BlockPos(8, Y, 3), "nextech:solar_panel");
			context.waitTicks(40);
			for (int i = 0; i < 4; i++) {
				server.runCommand("nextech energy fuel " + (-8 + i * 2) + " " + Y + " 4 " + (500000 + i * 650000));
			}
			server.runCommand("item replace entity @p hotbar.0 with minecraft:coal 24");
			server.runCommand("item replace entity @p hotbar.1 with minecraft:air");
			look(context, server, "0.5 " + Y + " -1.6 0 30");
			world.getClientWorld().waitForChunksRender();
			context.getInput().pressKey(options -> options.keyHotbarSlots[1]);

			// the screen: fuel by shift-click, then both buttons
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(10);
			check(context.computeOnClient(c -> c.screen instanceof GeneratorScreen), "the generator's screen opens");
			context.takeScreenshot("nextech-power-screen-empty");
			clickAt(context, GeneratorMenu.INVENTORY_X + 8, GeneratorMenu.INVENTORY_Y + 58 + 8);
			clickAt(context, GeneratorMenu.SLOT_X + 8, GeneratorMenu.SLOT_Y + 8);
			context.waitTicks(20);
			long fuel = server.computeOnServer(s -> generator(s).fuel());
			check(fuel > GeneratorBlockEntity.MAX_FUEL * 9 / 10, "20 of 24 coal went in: " + fuel);
			check(context.computeOnClient(c -> ((GeneratorScreen) c.screen).getMenu().slots.getFirst().getItem().getCount()) == 4, "4 coal wait in the slot");
			check(server.computeOnServer(s -> generator(s).getBlockState().getValue(GeneratorBlock.FUEL)) == 4, "the gauge is full");
			context.takeScreenshot("nextech-power-screen-running");
			// a shift-click takes the rest back (the request the game sends for it), another brings it in again
			for (int slot : new int[] {0, 28}) {
				context.runOnClient(c -> c.gameMode.handleInventoryMouseClick(((GeneratorScreen) c.screen).getMenu().containerId,
						slot == 0 ? 0 : firstCoal(((GeneratorScreen) c.screen).getMenu()), 0, net.minecraft.world.inventory.ClickType.QUICK_MOVE, c.player));
				context.waitTicks(5);
				check((context.computeOnClient(c -> firstCoal(((GeneratorScreen) c.screen).getMenu())) == 0) == (slot != 0), "shift-click from " + slot);
			}
			moveTo(context, 50, 40);
			context.waitTicks(3);
			context.takeScreenshot("nextech-power-screen-tooltip");
			clickAt(context, 30, 83);
			context.waitTicks(10);
			check(!server.computeOnServer(s -> generator(s).isEnabled()), "switched off");
			clickAt(context, 110, 83);
			context.waitTicks(10);
			check(server.computeOnServer(s -> generator(s).getBlockState().getValue(RedstoneControl.PROPERTY)) == RedstoneControl.ON_WHEN_POWERED, "redstone mode");
			context.takeScreenshot("nextech-power-screen-off");
			server.runOnServer(s -> {
				GeneratorBlock.setRedstone(s.overworld(), GENERATOR, RedstoneControl.IGNORE);
				generator(s).setEnabled(true);
			});
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(10);
			check(server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getInventory().countItem(net.minecraft.world.item.Items.COAL)) == 4,
					"the coal that did not fit comes back");

			var panel = server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(4, Y, 3)));
			check(panel.getValue(PipeBlock.EAST) && panel.getValue(PipeBlock.WEST) && panel.getValue(PipeBlock.SOUTH) && !panel.getValue(PipeBlock.NORTH),
					"the panels know their neighbours: " + panel);
			shots(context, server, "");
			server.runCommand("time set midnight");
			context.waitTicks(40);
			shots(context, server, "-night");
			server.runCommand("time set noon");
			server.runCommand("item replace entity @p hotbar.0 with nextech:generator");
			server.runCommand("item replace entity @p hotbar.1 with nextech:solar_panel");
			lampsAndAnalyzer(context, server);
			for (int i = 0; i < 2; i++) {
				int slot = i;
				context.getInput().pressKey(options -> options.keyHotbarSlots[slot]);
				look(context, server, "0.5 " + Y + " -4.0 0 10");
				context.takeScreenshot("nextech-power-item-" + i);
			}
		}
	}

	/** Lit and dark lamps on floor, wall and ceiling, by day and night, and the analyzer in the hand and the inventory. */
	private static void lampsAndAnalyzer(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("fill -5 " + Y + " -8 5 " + (Y + 4) + " -8 minecraft:oak_planks");
		server.runCommand("fill -5 " + (Y + 4) + " -9 5 " + (Y + 4) + " -5 minecraft:oak_planks");
		BlockPos source = new BlockPos(-2, Y, -7);
		set(server, source, "nextech:generator[facing=south]");
		server.runCommand("nextech energy fuel -2 " + Y + " -7 1000000");
		set(server, source.east(), "nextech:electric_lamp");
		set(server, source.above(), "nextech:electric_lamp");
		set(server, new BlockPos(1, Y, -7), "nextech:electric_lamp");
		set(server, new BlockPos(2, Y + 2, -7), "nextech:electric_lamp");
		set(server, new BlockPos(3, Y + 3, -6), "nextech:electric_lamp");
		server.runCommand("item replace entity @p hotbar.0 with nextech:network_analyzer");
		server.runCommand("item replace entity @p hotbar.1 with nextech:electric_lamp");
		context.waitTicks(20);
		for (String when : new String[] {"noon", "midnight"}) {
			server.runCommand("time set " + when);
			context.getInput().pressKey(options -> options.keyHotbarSlots[2]);
			look(context, server, "0.5 " + Y + " -3.0 180 0");
			context.takeScreenshot("nextech-lamp-" + when);
			context.getInput().pressKey(options -> options.keyHotbarSlots[0]);
			look(context, server, "0.5 " + Y + " -3.0 180 20");
			context.takeScreenshot("nextech-analyzer-" + when);
		}
		server.runCommand("time set noon");
		look(context, server, "-0.6 " + Y + " -4.9 150 25");
		context.takeScreenshot("nextech-lamp-close");
		context.runOnClient(c -> c.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
		look(context, server, "0.5 " + Y + " -4.0 0 10");
		context.takeScreenshot("nextech-analyzer-third");
		context.runOnClient(c -> c.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
		context.getInput().pressKey(options -> options.keyInventory);
		context.waitTicks(5);
		context.takeScreenshot("nextech-lamp-analyzer-inventory");
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitTicks(5);
		server.runCommand("item replace entity @p hotbar.0 with nextech:generator");
		server.runCommand("item replace entity @p hotbar.1 with nextech:solar_panel");
	}

	private static void shots(ClientGameTestContext context, TestServerContext server, String when) {
		look(context, server, "0.5 " + Y + " -1.4 0 35");
		context.takeScreenshot("nextech-power-generator" + when);
		look(context, server, "-4.5 " + (Y + 1) + " 0.5 0 32");
		context.takeScreenshot("nextech-power-generators" + when);
		look(context, server, "5.5 " + (Y + 1) + " -0.2 0 35");
		context.takeScreenshot("nextech-power-panels" + when);
	}

	private static GeneratorBlockEntity generator(net.minecraft.server.MinecraftServer server) {
		return (GeneratorBlockEntity) server.overworld().getBlockEntity(GENERATOR);
	}

	private static int firstCoal(GeneratorMenu menu) {
		for (int i = 0; i < menu.slots.size(); i++) {
			if (menu.slots.get(i).getItem().is(net.minecraft.world.item.Items.COAL)) {
				return i;
			}
		}
		return -1;
	}

	/** Moves the pointer to a place in the open generator screen (its own coordinates). */
	private static void moveTo(ClientGameTestContext context, int x, int y) {
		double[] at = context.computeOnClient(c -> {
			double scale = c.getWindow().getGuiScale();
			return new double[] {((c.screen.width - 176) / 2 + x) * scale, ((c.screen.height - 186) / 2 + y) * scale};
		});
		context.getInput().setCursorPos(at[0], at[1]);
	}

	private static void clickAt(ClientGameTestContext context, int x, int y) {
		moveTo(context, x, y);
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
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
