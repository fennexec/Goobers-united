package com.example.moodlamp;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/** Starts the real game and takes pictures: {@code ./gradlew runClientGameTest}, then look in build/run/clientGameTest/screenshots. */
public final class MoodLampPictures implements FabricClientGameTest {
	private static final int Y = -60;

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			for (int x = 0; x < 8; x += 2) {
				place(server, "nextech:generator", x, 5);
				place(server, "moodlamp:mood_lamp", x, 4);
			}
			place(server, "nextech:generator", 9, 3);
			place(server, "nextech:laptop", 9, 2);
			context.waitTicks(10);
			String[] colours = {"white", "red", "green", "blue"};
			for (int i = 0; i < 4; i++) {
				String colour = colours[i];
				BlockPos lamp = new BlockPos(i * 2, Y, 4);
				server.runOnServer(s -> ((LampBlockEntity) s.overworld().getBlockEntity(lamp)).set("colour", colour));
				server.runCommand("nextech energy fuel " + i * 2 + " " + Y + " 5 100000");
			}
			server.runCommand("nextech energy fuel 9 " + Y + " 3 1000000");
			server.runCommand("clear @p");
			server.runCommand("give @p moodlamp:mood_lamp");
			server.runCommand("give @p moodlamp:gold_cable 8");
			server.runCommand("give @p moodlamp:energy_cell[moodlamp:energy=12000L]");
			server.runCommand("tp @p 3.5 " + Y + " -1.5 0 5");
			world.getClientWorld().waitForChunksRender();
			context.waitTicks(30);
			context.takeScreenshot("moodlamp-lamps");

			server.runCommand("item replace entity @p weapon.mainhand with air");
			server.runCommand("tp @p 9.5 " + Y + " 0.6 0 45");
			context.waitTicks(20);
			for (int i = 0; i < 3 && context.computeOnClient(c -> c.screen == null); i++) { // the first use may only switch it on
				context.getInput().pressKey(options -> options.keyUse);
				context.waitTicks(40);
			}
			click(context, "Apps");
			click(context, "Lamps");
			context.waitTicks(20);
			click(context, "Colour");
			context.waitTicks(20);
			context.takeScreenshot("moodlamp-app");
		}
	}

	/** Places a block from an item, as the player does, so that it is theirs. */
	private static void place(TestServerContext server, String item, int x, int z) {
		server.runOnServer(s -> {
			var player = s.getPlayerList().getPlayers().getFirst();
			player.snapTo(x + 0.5, Y, z - 2.5, 0, 45);
			ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.getValue(ResourceLocation.parse(item)));
			player.setItemInHand(InteractionHand.MAIN_HAND, stack);
			BlockPos ground = new BlockPos(x, Y - 1, z);
			player.gameMode.useItemOn(player, player.level(), stack, InteractionHand.MAIN_HAND,
					new BlockHitResult(Vec3.atCenterOf(ground).add(0, 0.5, 0), Direction.UP, ground, false));
		});
	}

	/** Clicks the last button with a text on it. */
	private static void click(ClientGameTestContext context, String text) {
		double[] at = context.computeOnClient(c -> {
			AbstractWidget button = c.screen.children().stream().filter(w -> w instanceof AbstractWidget b && b.visible && b.getMessage().getString().equals(text))
					.map(w -> (AbstractWidget) w).reduce((a, b) -> b).orElseThrow(() -> new AssertionError("no button " + text));
			double scale = c.getWindow().getGuiScale();
			return new double[] {(button.getX() + button.getWidth() / 2.0) * scale, (button.getY() + button.getHeight() / 2.0) * scale};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTick();
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(5);
	}
}
