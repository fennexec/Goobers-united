package dev.nextech.oil;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/** The real game with the oil mod: builds a pumpjack, watches it, asks the laptop. Pictures in build/run/clientGameTest/screenshots.
 * With NEXTECH_OIL_PART=pumpjack, survey or refinery only that part. */
public final class OilPictures implements FabricClientGameTest {
	private static final java.util.List<String> MATERIALS = java.util.List.of("nextech:iron_plate", "nextech:iron_rod", "nextech:bolts", "nextech:metal_pipe", "nextech:circuit_board");
	private static final int Y = -60;
	private static final BlockPos JACK = new BlockPos(0, Y, 6);

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			for (String c : new String[] {"gamerule doDaylightCycle false", "time set 5000", "gamemode creative @p"}) {
				server.runCommand(c);
			}
			server.runOnServer(s -> OilFields.of(s.overworld()).add(new OilField(1_000_000, 0, 30, 20, 60, 0.7f, 1, List.of())));
			world.getClientWorld().waitForChunksRender();
			server.runCommand("setblock 9 " + Y + " 0 nextech:machine_frame");
			String only = System.getenv().getOrDefault("NEXTECH_OIL_PART", "");
			if (only.isEmpty() || only.equals("pumpjack")) {
				pumpjack(context, server);
			}
			if (only.isEmpty() || only.equals("survey")) {
				survey(context, server);
			}
			if (only.isEmpty() || only.equals("refinery")) {
				refinery(context, server);
			}
		}
	}

	private static void pumpjack(ClientGameTestContext context, TestServerContext server) {
		server.runOnServer(s -> {
			s.overworld().setBlock(JACK, NexTechOil.PUMPJACK.block().defaultBlockState(), 3);
			PumpjackBlockEntity jack = jack(s);
			for (int i = 0; i < 11; i++) {
				jack.addNext();
			}
		});
		look(context, server, "2.5 " + (Y + 1) + " 0 0 -2");
		server.runCommand("item replace entity @p weapon.mainhand with nextech:iron_plate 64");
		context.waitTicks(40);
		context.takeScreenshot("oil-1-half-built-beam-in-hand");
		server.runOnServer(s -> {
			PumpjackBlockEntity jack = jack(s);
			jack.complete();
			s.overworld().setBlockAndUpdate(JACK.east(5), block("nextech", "tank"));
		});
		for (int z = 5; z > 2; z--) { // set by command, so that they join
			server.runCommand("setblock 4 " + Y + " " + z + " nextech:metal_pipe");
		}
		battery(context, server, JACK.west());
		server.runCommand("item replace entity @p weapon.mainhand with air");
		context.waitTicks(110);
		for (int i = 0; i < 6; i++) { // a stroke takes 57 ticks
			context.takeScreenshot("oil-2-pumping-" + i);
			context.waitTicks(10);
		}
		look(context, server, "5.5 " + (Y + 1) + " 3.4 18 -8");
		for (int i = 0; i < 6; i++) { // the cables stay on the beam's head all the way
			context.takeScreenshot("oil-3-cables-" + i);
			context.waitTicks(10);
		}
		look(context, server, "8 " + (Y + 3) + " 2 50 22");
		context.takeScreenshot("oil-3-well");
		look(context, server, "-3.5 " + (Y + 2) + " 1.5 -40 5");
		context.takeScreenshot("oil-3-motor");
		look(context, server, "3 " + (Y + 3) + " 13 180 10");
		context.takeScreenshot("oil-3-back");
		check(server.computeOnServer(s -> jack(s).running()), "it pumps");

		look(context, server, "1.5 " + Y + " 4 0 20");
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(15);
		context.takeScreenshot("oil-3-screen");
		context.setScreen(() -> null);
		look(context, server, "9.5 " + Y + " -1.6 0 45");
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		context.takeScreenshot("oil-3-menu");
		click(context, "Pumpjack");
		for (int i = 0; i < 5; i++) {
			context.waitTicks(i == 0 ? 60 : 130);
			context.takeScreenshot("oil-3-guide-" + i);
		}
		context.setScreen(() -> null);
	}

	private static void survey(ClientGameTestContext context, TestServerContext server) {
		server.runOnServer(s -> {
			BlockPos middle = new BlockPos(20, Y - 1, 6);
			OilSeepFeature.puddle(s.overworld(), new OilField.Seep(middle.getX(), middle.getZ(), 2.8f));
		});
		battery(context, server, new BlockPos(16, Y, 5));
		place(server, "nextech_oil:oil_surveyor", 17, 5);
		place(server, "nextech:laptop", 14, 5);
		battery(context, server, new BlockPos(13, Y, 5));
		look(context, server, "18.5 " + (Y + 1) + " 1.8 10 30");
		context.waitTicks(30);
		context.takeScreenshot("oil-4-surveyor-and-seep");
		context.waitTicks(200);
		for (int i = 0; i < MATERIALS.size(); i++) {
			server.runCommand("item replace entity @p hotbar." + i + " with " + MATERIALS.get(i));
		}
		server.runCommand("item replace entity @p hotbar.7 with nextech_oil:oil_surveyor");
		server.runCommand("item replace entity @p hotbar.8 with nextech_oil:crude_oil_bucket");
		context.waitTicks(10);
		context.takeScreenshot("oil-5-items");
		server.runCommand("item replace entity @p hotbar.1 with nextech_oil:heavy_burner");

		look(context, server, "14.5 " + Y + " 3.7 0 45");
		for (int i = 0; i < 3 && context.computeOnClient(c -> c.screen == null); i++) { // the first use may only switch it on
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(40);
		}
		click(context, "Apps");
		context.takeScreenshot("oil-6-apps");
		click(context, "Oil Survey");
		context.waitTicks(30);
		context.takeScreenshot("oil-6-survey");
	}

	private static void refinery(ClientGameTestContext context, TestServerContext server) {
		// a refinery that a pumpjack could feed
		BlockPos plant = new BlockPos(30, Y, 8);
		server.runOnServer(s -> {
			s.overworld().setBlock(plant, NexTechOil.REFINERY.block().defaultBlockState(), 3);
			RefineryBlockEntity refinery = (RefineryBlockEntity) s.overworld().getBlockEntity(plant);
			refinery.complete();
			refinery.tanks().getFirst().add(net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant.of(NexTechOil.CRUDE_OIL), 16_000 * 81);
			s.overworld().setBlockAndUpdate(plant.offset(1, 0, 3), block("nextech", "tank"));
			for (int x = 24; x < 42; x++) {
				for (int z = 2; z < 5; z++) {
					s.overworld().setBlockAndUpdate(new BlockPos(x, Y - 1, z), NexTechOil.ASPHALT.defaultBlockState());
				}
			}
		});
		server.runCommand("setblock 31 " + Y + " 10 nextech:metal_pipe");
		for (int z = 10; z < 14; z++) {
			server.runCommand("setblock 33 " + Y + " " + z + " nextech:glass_pipe");
		}
		for (int x = 34; x < 38; x++) {
			server.runCommand("setblock " + x + " " + Y + " 8 nextech:metal_pipe");
			server.runCommand("setblock " + (x - 8) + " " + Y + " 9 nextech:glass_pipe");
		}
		battery(context, server, plant.west());
		for (int i = 0; i < 5; i++) {
			server.runCommand("item replace entity @p hotbar." + i + " with " + MATERIALS.get(i));
		}
		int at = 5;
		for (String item : new String[] {"petrol_bucket", "bitumen_bucket", "bitumen_lump", "asphalt"}) {
			server.runCommand("item replace entity @p hotbar." + at++ + " with nextech_oil:" + item);
		}
		look(context, server, "32.5 " + (Y + 1) + " 1.5 0 -6");
		context.waitTicks(80);
		context.takeScreenshot("oil-7-refinery-front");
		look(context, server, "25.5 " + (Y + 3) + " 15.5 -132 8");
		context.takeScreenshot("oil-7-refinery-back");
		look(context, server, "38.5 " + (Y + 3) + " 14.5 135 14");
		context.takeScreenshot("oil-7-refinery-connections");
		server.runCommand("clear @p");
		look(context, server, "30.5 " + Y + " 5.7 0 10");
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(15);
		context.takeScreenshot("oil-7-refinery-screen");
		context.setScreen(() -> null);
		look(context, server, "9.5 " + Y + " -1.6 0 45");
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		context.takeScreenshot("oil-7-refinery-menu");
		click(context, "Refinery");
		context.waitTicks(420);
		context.takeScreenshot("oil-7-refinery-guide");
		context.setScreen(() -> null);
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	private static PumpjackBlockEntity jack(MinecraftServer server) {
		return (PumpjackBlockEntity) server.overworld().getBlockEntity(JACK);
	}

	private static net.minecraft.world.level.block.state.BlockState block(String mod, String name) {
		return BuiltInRegistries.BLOCK.getValue(ResourceLocation.fromNamespaceAndPath(mod, name)).defaultBlockState();
	}

	/** A full battery. */
	private static void battery(ClientGameTestContext context, TestServerContext test, BlockPos at) {
		test.runOnServer(s -> s.overworld().setBlock(at, block("nextech", "battery"), 3));
		context.waitTicks(3); // it becomes a device
		test.runOnServer(s -> {
			EnergyStorage storage = ((DeviceHostBlockEntity) s.overworld().getBlockEntity(at)).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow();
			for (int i = 0; i < 1000 && storage.chargeLimit() > 0; i++) {
				storage.charge(storage.chargeLimit());
			}
		});
	}

	private static void look(ClientGameTestContext context, TestServerContext server, String place) {
		server.runCommand("setblock " + String.join(" ", floor(place.split(" "))) + " minecraft:barrier keep");
		server.runCommand("tp @p " + place);
		context.waitTicks(12);
	}

	/** The block to stand on. */
	private static String[] floor(String[] at) {
		return new String[] {"" + (int) Math.floor(Double.parseDouble(at[0])), "" + (Integer.parseInt(at[1]) - 1), "" + (int) Math.floor(Double.parseDouble(at[2]))};
	}

	/** Places a block from an item, as the player does, so that it is theirs. */
	private static void place(TestServerContext server, String item, int x, int z) {
		server.runOnServer(s -> {
			var player = s.getPlayerList().getPlayers().getFirst();
			player.snapTo(x + 0.5, Y, z - 2.5, 0, 45);
			ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.getValue(ResourceLocation.parse(item)));
			player.setItemInHand(InteractionHand.MAIN_HAND, stack);
			BlockPos ground = new BlockPos(x, Y - 1, z);
			player.gameMode.useItemOn(player, player.level(), stack, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(ground).add(0, 0.5, 0), Direction.UP, ground, false));
			player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
			check(!s.overworld().getBlockState(ground.above()).is(Blocks.AIR), item + " is placed");
		});
	}

	/** Clicks the last button with a text on it. */
	private static void click(ClientGameTestContext context, String text) {
		context.runOnClient(c -> { // the menu is longer than the screen
			for (int i = 0; i < 40; i++) {
				var button = c.screen.children().stream().filter(w -> w instanceof AbstractWidget b && b.getMessage().getString().equals(text)).map(w -> (AbstractWidget) w).findFirst().orElse(null);
				if (button == null || button.getY() >= 0 && button.getY() + button.getHeight() < c.getWindow().getGuiScaledHeight()) {
					return;
				}
				c.screen.mouseScrolled(0, 0, 0, button.getY() < 0 ? 1 : -1);
			}
		});
		double[] at = context.computeOnClient(c -> {
			AbstractWidget button = c.screen.children().stream().filter(w -> w instanceof AbstractWidget b && b.visible && b.getMessage().getString().equals(text))
					.map(w -> (AbstractWidget) w).reduce((a, b) -> b).orElseThrow(() -> new AssertionError("no button " + text));
			double scale = c.getWindow().getGuiScale();
			return new double[] {(button.getX() + button.getWidth() / 2.0) * scale, (button.getY() + button.getHeight() / 2.0) * scale};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTick();
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(8);
	}
}
