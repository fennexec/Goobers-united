package dev.malady.test;

import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

/** Starts the real game: {@code ./gradlew runClientGameTest}, pictures in build/run/clientGameTest/screenshots. MALADY_SCENE=needs takes only a part. */
public final class MaladyPictures implements FabricClientGameTest {
	private static final int Y = -60;
	/** For CameraTestMixin. */
	public static volatile boolean fromTheSide;

	@Override
	public void runTest(ClientGameTestContext context) {
		TestWorldSave save;
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			save = world.getWorldSave();
			TestServerContext server = world.getServer();
			server.runCommand("gamemode survival @p");
			server.runCommand("item replace entity @p armor.chest with minecraft:iron_chestplate");
			server.runCommand("damage @p 5");
			server.runCommand("malady body reset @p");
			world.getClientWorld().waitForChunksRender();
			context.waitTicks(40);
			context.takeScreenshot("malady-hud");

			String scene = System.getenv("MALADY_SCENE"); // only one part, while working on it
			if (scene == null || scene.equals("needs")) {
				needs(context, server);
			}
			if (scene == null || scene.equals("injuries")) {
				injuries(context, server);
			}
			if (scene != null) {
				return;
			}
			server.runCommand("tp @p 0.5 " + Y + " 0.5 0 40");
			server.runCommand("setblock 0 " + Y + " 2 minecraft:enchanting_table");
			for (int x = -2; x <= 2; x++) {
				server.runCommand("fill " + x + " " + Y + " 4 " + x + " " + (Y + 1) + " 4 minecraft:bookshelf");
			}
			server.runCommand("give @p minecraft:diamond_sword");
			server.runCommand("give @p minecraft:lapis_lazuli 32");
			server.runCommand("give @p minecraft:amethyst_shard 3");
			context.waitTicks(10);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(20);
			server.runOnServer(s -> {
				var player = s.getPlayerList().getPlayers().getFirst();
				var menu = player.containerMenu;
				for (int slot = 2; slot < menu.slots.size(); slot++) {
					if (!menu.getSlot(slot).getItem().is(net.minecraft.world.item.Items.AMETHYST_SHARD)) {
						menu.quickMoveStack(player, slot);
					}
				}
			});
			context.waitTicks(10);
			hover(context, 2);
			context.takeScreenshot("malady-enchanting-cost");
			server.runOnServer(s -> {
				var player = s.getPlayerList().getPlayers().getFirst();
				if (!player.containerMenu.clickMenuButton(player, 1)) {
					throw new AssertionError("the table did not start");
				}
			});
			context.waitTicks(150);
			hover(context, 1);
			context.takeScreenshot("malady-enchanting-progress");
			context.setScreen(() -> null);
			server.runCommand("gamemode creative @p"); // stops the clock of the body
			server.runCommand("malady body set @p hydration 42");
			context.waitTicks(5);
		}
		try (TestSingleplayerContext world = save.open()) {
			world.getClientWorld().waitForChunksRender();
			context.waitTicks(20);
			checkHydration(context); // saved with the world
		}
	}

	private static void checkHydration(ClientGameTestContext context) {
		float hydration = context.computeOnClient(client -> Bodies.get(client.player).get(BodyStat.HYDRATION));
		if (hydration != 42) {
			throw new AssertionError("the client knows hydration " + hydration + ", not 42");
		}
	}

	/** Puts the mouse on one of the table's offers. */
	private static void hover(ClientGameTestContext context, int offer) {
		double[] at = context.computeOnClient(client -> {
			if (!(client.screen instanceof AbstractContainerScreen<?>)) {
				throw new AssertionError("no enchanting screen, but " + client.screen);
			}
			double scale = client.getWindow().getGuiScale();
			return new double[] {((client.screen.width - 176) / 2 + 100) * scale, ((client.screen.height - 166) / 2 + 22 + 19 * offer) * scale};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(3);
	}

	/** The icons, and drinking from a pond in first and third person. */
	private static void needs(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("malady body set @p hydration 20");
		server.runCommand("malady body set @p nutrition 45");
		server.runCommand("malady body set @p fatigue 70");
		server.runCommand("malady body set @p protein 8");
		server.runCommand("malady body set @p vitamins 20");
		server.runCommand("malady body set @p carbohydrates 20");
		context.waitTicks(10);
		context.takeScreenshot("malady-conditions");
		String[] worse = {"hydration 46", "nutrition 38", "fatigue 78", "protein 10", "vitamins 5", "carbohydrates 0"};
		for (String value : worse) {
			server.runCommand("malady body set @p " + value);
		}
		context.waitTicks(5);
		context.takeScreenshot("malady-conditions-red");
		server.runCommand("malady body set @p hydration 20");

		server.runCommand("fill 20 " + (Y - 1) + " 2 24 " + (Y - 1) + " 6 minecraft:water");
		server.runCommand("clear @p");
		server.runCommand("tp @p 22.5 " + Y + " 1.4 0 50");
		context.waitTicks(20);
		float before = hydration(context);
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(13);
		context.takeScreenshot("malady-drink-scoop");
		context.waitTicks(12);
		context.takeScreenshot("malady-drink-mouth");
		context.runOnClient(client -> { // as another player sees it, from the side
			fromTheSide = true;
			client.options.hideGui = true;
		});
		context.waitTicks(15);
		context.takeScreenshot("malady-drink-side-scoop");
		context.waitTicks(12);
		context.takeScreenshot("malady-drink-side-mouth");
		context.runOnClient(client -> {
			fromTheSide = false;
			client.options.hideGui = false;
		});
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitTicks(45);
		if (hydration(context) < before + 10) {
			throw new AssertionError("drinking did not help: " + before + " to " + hydration(context));
		}
		if (context.computeOnClient(client -> dev.malady.drinking.Drinking.startedAt(client.player)) != null) {
			throw new AssertionError("still drinking");
		}
	}

	private static float hydration(ClientGameTestContext context) {
		return context.computeOnClient(client -> Bodies.get(client.player).get(BodyStat.HYDRATION));
	}

	private static void side(ClientGameTestContext context, boolean on) {
		context.runOnClient(client -> {
			fromTheSide = on;
			client.options.hideGui = on;
		});
	}

	/** Wounds on the screen, limping, blurred sight and a collapse. */
	private static void injuries(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("malady body reset @p");
		server.runCommand("tp @p 40.5 " + Y + " 0.5 0 10");
		context.waitTicks(20);
		server.runCommand("malady injure @p broken_bone right_leg 60");
		server.runCommand("malady injure @p laceration left_arm 70");
		server.runCommand("malady body set @p blood 66");
		server.runCommand("malady body set @p vitality 40");
		context.waitTicks(25);
		context.takeScreenshot("malady-injured");
		side(context, true);
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(25);
		for (int i = 0; i < 6; i++) {
			context.waitTicks(4);
			context.takeScreenshot("malady-limp-" + i);
		}
		context.getInput().releaseKey(options -> options.keyUp);
		side(context, false);
		server.runCommand("malady injure @p bruise head 90");
		context.waitTicks(5);
		context.waitFor(client -> client.gameRenderer.currentPostEffect() != null);
		context.takeScreenshot("malady-concussion");

		server.runCommand("malady body reset @p");
		context.waitTicks(10);
		server.runCommand("malady body set @p vitality 3");
		side(context, true);
		server.runCommand("damage @p 4 minecraft:generic");
		context.waitFor(client -> dev.malady.injury.Trauma.collapsed(client.player));
		for (int i = 0; i < 6; i++) {
			context.waitTicks(4);
			context.takeScreenshot("malady-collapse-" + i);
		}
		side(context, false);
		context.waitTicks(5);
		context.takeScreenshot("malady-unconscious");
		double z = context.computeOnClient(client -> client.player.getZ());
		context.getInput().holdKeyFor(options -> options.keyUp, 20);
		if (Math.abs(context.computeOnClient(client -> client.player.getZ()) - z) > 0.1) {
			throw new AssertionError("walks while unconscious");
		}
		server.runCommand("malady body reset @p");
		context.waitTicks(10);
		if (context.computeOnClient(client -> client.gameRenderer.currentPostEffect() != null || dev.malady.injury.Trauma.collapsed(client.player))) {
			throw new AssertionError("still hurt after a reset");
		}
	}
}
