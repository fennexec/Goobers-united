package dev.malady.test;

import dev.malady.body.Bodies;
import com.mojang.blaze3d.platform.InputConstants;
import dev.malady.body.BodyStat;
import dev.malady.client.minigame.Minigame;
import dev.malady.client.screen.BodyScreen;
import dev.malady.client.screen.TreatmentScreen;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Care;
import dev.malady.injury.Injuries;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import dev.malady.treatment.Medicine;
import dev.malady.treatment.Treating;
import dev.malady.treatment.Treatment;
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
	public static volatile double[] camera;
	/** For CameraTestMixin. */
	public static volatile boolean fromTheSide;

	@Override
	public void runTest(ClientGameTestContext context) {
		if ("together".equals(System.getenv("MALADY_SCENE"))) {
			TwoPlayers.run(context);
			return;
		}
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
			if (scene == null || scene.equals("items")) {
				items(context, server);
			}
			if (scene == null || scene.equals("treatment")) {
				treatment(context, server);
			}
			if (scene == null || scene.equals("climate")) {
				climate(context, server);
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

	/** Every item in the hands, quiet, played with and used, from one's own eyes and the side. */
	private static void items(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("malady body reset @p");
		server.runCommand("item replace entity @p armor.chest with minecraft:air");
		server.runCommand("clear @p");
		server.runCommand("tp @p 60.5 " + Y + " 0.5 0 5");
		String[] items = {"bandage", "splint", "rag", "dirty_rag", "disinfectant", "tweezers", "suture_kit", "burn_salve", "painkillers", "antibiotics", "clean_water_bottle"};
		for (int i = 0; i < items.length; i++) {
			server.runCommand("item replace entity @p " + (i < 9 ? "hotbar." + i : "inventory." + (i - 9)) + " with malady:" + items[i]);
			server.runCommand("summon minecraft:item " + (57.5 + i * 0.6) + " " + Y + " 4 {Item:{id:\"malady:" + items[i] + "\",count:1},PickupDelay:32767}");
		}
		context.waitTicks(10);
		context.setScreen(() -> new net.minecraft.client.gui.screens.inventory.InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
		context.waitTicks(5);
		context.takeScreenshot("malady-items-slots");
		context.setScreen(() -> null);
		for (String item : items) {
			server.runCommand("item replace entity @p hotbar.0 with minecraft:air");
			context.runOnClient(client -> client.player.getInventory().setSelectedSlot(0));
			context.waitTicks(4);
			server.runCommand("item replace entity @p hotbar.0 with malady:" + item);
			context.waitTicks(13);
			hold(context, item + "-0");
			context.waitTicks(item.equals("burn_salve") ? 5 : 16);
			hold(context, item + "-1");
		}
		for (String item : new String[] {"painkillers", "antibiotics"}) {
			server.runCommand("item replace entity @p hotbar.0 with malady:" + item);
			context.waitTicks(12);
			for (int pill = 0; pill < 2; pill++) { // the second time from the front
				boolean front = pill == 1;
				context.runOnClient(client -> {
					client.options.hideGui = front;
					camera = front ? new double[] {client.player.getX() - 0.9, client.player.getY() + 1.7, client.player.getZ() + 1.8, 205, 8} : null;
				});
				context.getInput().holdKey(options -> options.keyUse);
				context.waitFor(client -> client.player.isUsingItem());
				int ticks = 0;
				for (int at : new int[] {4, 11, 14, 19, 26, 31}) {
					context.waitTicks(at - ticks);
					ticks = at;
					context.takeScreenshot("malady-pill-" + item + "-" + pill + "-" + at);
				}
				int left = Medicine.PILLS - pill - 1;
				context.waitFor(client -> Medicine.left(client.player.getMainHandItem()) == left);
				context.waitTicks(30);
				if (context.computeOnClient(client -> client.player.isUsingItem() || Medicine.left(client.player.getMainHandItem()) != left)) {
					throw new AssertionError("took another one without a new press");
				}
				context.getInput().releaseKey(options -> options.keyUse);
				context.waitTicks(3);
			}
			context.runOnClient(client -> {
				client.options.hideGui = false;
				camera = null;
			});
		}
		context.takeScreenshot("malady-pill-left");
		server.runCommand("item replace entity @p hotbar.0 with malady:clean_water_bottle 2");
		context.waitTicks(10);
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(13);
		hold(context, "clean_water_bottle-2");
		context.waitTicks(10);
		hold(context, "clean_water_bottle-3");
		context.waitFor(client -> client.player.getInventory().getItem(0).getCount() == 1);
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitTicks(3);
		for (int left = 0; left < 2; left++) { // both hands, from the front
			var arm = left == 0 ? net.minecraft.world.entity.HumanoidArm.RIGHT : net.minecraft.world.entity.HumanoidArm.LEFT;
			context.runOnClient(client -> client.options.mainHand().set(arm));
			context.runOnClient(client -> client.options.broadcastOptions());
			for (String item : new String[] {"bandage", "splint", "tweezers", "painkillers"}) {
				server.runCommand("item replace entity @p hotbar.0 with minecraft:air");
				context.waitTicks(4);
				server.runCommand("item replace entity @p hotbar.0 with malady:" + item);
				context.waitTicks(33);
				context.takeScreenshot("malady-front-" + item + "-" + left + "-own");
				context.runOnClient(client -> {
					client.options.hideGui = true;
					camera = new double[] {client.player.getX() - 0.5, client.player.getY() + 1.6, client.player.getZ() + 2.2, 193, 10};
				});
				context.takeScreenshot("malady-front-" + item + "-" + left);
				context.runOnClient(client -> {
					client.options.hideGui = false;
					camera = null;
				});
			}
		}
		context.runOnClient(client -> client.options.mainHand().set(net.minecraft.world.entity.HumanoidArm.RIGHT));
		context.runOnClient(client -> client.options.broadcastOptions());
		server.runCommand("kill @e[type=item]");
		server.runCommand("clear @p");
		server.runCommand("item replace entity @p armor.chest with minecraft:iron_chestplate");
		server.runCommand("malady body reset @p");
	}

	private static void hold(ClientGameTestContext context, String name) {
		context.takeScreenshot("malady-hold-" + name);
		side(context, true);
		context.takeScreenshot("malady-hold-" + name + "-side");
		side(context, false);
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

	/** Presses H, clicks a treatment, and does it with a steady hand; or in a hurry, with pictures of the hands and from the side. */
	private static void treat(ClientGameTestContext context, BodyPart part, Treatment treatment, String name, boolean quick) {
		if (context.computeOnClient(client -> client.screen == null)) {
			context.getInput().pressKey(InputConstants.KEY_H);
			context.waitTicks(3);
		}
		double[] at = context.computeOnClient(client -> {
			if (!(client.screen instanceof BodyScreen screen)) {
				throw new AssertionError("no body screen, but " + client.screen);
			}
			int[] button = screen.find(part, treatment);
			if (button == null) {
				throw new AssertionError("no button for " + treatment + ": " + Trauma.injuries(client.player));
			}
			double scale = client.getWindow().getGuiScale();
			return new double[] {button[0] * scale, button[1] * scale};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(3);
		context.takeScreenshot("malady-body-" + name);
		if (quick) {
			context.getInput().holdShift();
		}
		context.getInput().pressMouse(0);
		if (quick) {
			context.getInput().releaseShift();
			context.waitTicks(18);
			context.takeScreenshot("malady-hands-" + name);
			side(context, true);
			context.waitTicks(8);
			context.takeScreenshot("malady-tend-" + name);
			side(context, false);
		} else {
			play(context, name);
		}
		context.waitFor(client -> Treating.active(client.player) == null && client.screen instanceof BodyScreen);
	}

	/** Moves the mouse as {@link Minigame#aim()} says. */
	private static void play(ClientGameTestContext context, String name) {
		play(context, name, picture -> { });
	}

	/** @param meanwhile is told of every picture, to take another one elsewhere */
	static void play(ClientGameTestContext context, String name, java.util.function.Consumer<String> meanwhile) {
		context.waitTicks(2);
		double[] hand = {Minigame.WIDTH / 2.0, Minigame.HEIGHT - 6};
		boolean held = false;
		int pictures = 0;
		for (int tick = 0; tick < 600; tick++) {
			Object[] now = context.computeOnClient(client -> client.screen instanceof TreatmentScreen screen
					? new Object[] {screen.game().aim(), screen.game().done(), screen.game().progress(), screen.game().well(), client.getWindow().getGuiScale(), screen.game().hint()} : null);
			if (now == null) {
				throw new AssertionError(name + ": the screen closed too early");
			}
			if ((boolean) now[1]) {
				context.waitTicks(4);
				context.takeScreenshot("malady-game-" + name + "-done");
				if ((float) now[3] < 0.75f) {
					throw new AssertionError(name + ": a steady hand did only " + now[3]);
				}
				if (held) {
					context.getInput().releaseMouse(0);
				}
				return;
			}
			if ((float) now[2] > 0.2f + 0.4f * pictures && pictures < 2) {
				context.takeScreenshot("malady-game-" + name + "-" + pictures);
				meanwhile.accept(name + "-" + pictures++);
			}
			Minigame.Aim aim = (Minigame.Aim) now[0];
			double dx = aim.x() - hand[0];
			double dy = aim.y() - hand[1];
			double distance = Math.hypot(dx, dy);
			double step = distance < 1e-6 ? 0 : Math.min(1, aim.speed() / distance);
			hand[0] += dx * step;
			hand[1] += dy * step;
			double[] at = context.computeOnClient(client -> client.screen instanceof TreatmentScreen screen ? screen.onScreen(hand[0], hand[1]) : null);
			if (at == null) {
				throw new AssertionError(name + ": the screen closed too early");
			}
			double scale = ((Number) now[4]).doubleValue();
			context.getInput().setCursorPos(at[0] * scale, at[1] * scale);
			boolean stitching = now[5].equals("stitch");
			boolean hold = aim.hold() && (!stitching || distance < 1 && !held);
			if (hold != held) {
				context.waitTick();
				if (hold) {
					context.getInput().holdMouse(0);
				} else {
					context.getInput().releaseMouse(0);
				}
				held = hold;
			}
			context.waitTick();
		}
		throw new AssertionError(name + ": never done");
	}

	/** Cold, heat, rain and wind, wool clothes, the line in the body screen in both units, and warming frozen skin. */
	private static void climate(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("malady body reset @p");
		server.runCommand("clear @p");
		server.runCommand("tp @p 80.5 " + Y + " 0.5 0 5");
		context.waitTicks(20);
		context.getInput().pressKey(InputConstants.KEY_H);
		context.waitTicks(5);
		hoverClimate(context);
		context.takeScreenshot("malady-climate-celsius");
		context.getInput().pressMouse(0);
		context.waitTicks(3);
		context.takeScreenshot("malady-climate-fahrenheit");
		if (!context.computeOnClient(client -> dev.malady.client.climate.Settings.temperature(37, 1).equals("98.6 °F"))) {
			throw new AssertionError("no Fahrenheit");
		}
		context.getInput().pressMouse(0);
		context.waitTicks(3);
		if (!context.computeOnClient(client -> dev.malady.client.climate.Settings.temperature(37, 1).equals("37.0 °C"))) {
			throw new AssertionError("no Celsius");
		}
		context.setScreen(() -> null);

		// A cabin with a window, a door and a fire: closed, then with the door open
		server.runCommand("fill 77 " + (Y - 1) + " -3 83 " + (Y + 3) + " 4 minecraft:spruce_planks hollow");
		server.runCommand("setblock 80 " + (Y + 1) + " 4 minecraft:glass_pane[east=true,west=true]");
		server.runCommand("setblock 82 " + Y + " 4 minecraft:spruce_door[facing=north,half=lower]");
		server.runCommand("setblock 82 " + (Y + 1) + " 4 minecraft:spruce_door[facing=north,half=upper]");
		server.runCommand("setblock 78 " + Y + " 2 minecraft:campfire");
		context.waitTicks(45);
		context.takeScreenshot("malady-room");
		shelter(context, "room");
		server.runCommand("setblock 82 " + Y + " 4 minecraft:spruce_door[facing=north,half=lower,open=true]");
		server.runCommand("setblock 82 " + (Y + 1) + " 4 minecraft:spruce_door[facing=north,half=upper,open=true]");
		context.waitTicks(45);
		shelter(context, "sheltered");
		server.runCommand("fill 77 " + Y + " -3 83 " + (Y + 3) + " 4 minecraft:air");
		server.runCommand("fill 77 " + (Y - 1) + " -3 83 " + (Y - 1) + " 4 minecraft:grass_block");
		context.waitTicks(45);
		shelter(context, "outside");

		// Snow, at night
		server.runCommand("fillbiome 64 -64 -16 96 -40 16 minecraft:snowy_plains");
		server.runCommand("fill 64 " + Y + " -16 96 " + Y + " 16 minecraft:snow");
		server.runCommand("time set 14000");
		server.runCommand("malady body set @p temperature 33.5");
		context.waitTicks(60);
		for (int i = 0; i < 4; i++) {
			context.waitTicks(9);
			context.takeScreenshot("malady-cold-" + i);
		}
		context.runOnClient(client -> { // breath, as others see it
			client.options.hideGui = true;
			client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
			camera = new double[] {client.player.getX() + 1.3, client.player.getY() + 1.7, client.player.getZ() + 1.3, 115, 8};
		});
		server.runCommand("time set 13000");
		server.runCommand("fill 77 " + Y + " -6 77 " + (Y + 4) + " 2 minecraft:spruce_planks");
		for (int i = 0; i < 8; i++) {
			context.waitTicks(8);
			context.takeScreenshot("malady-breath-" + i);
		}
		server.runCommand("fill 77 " + Y + " -6 77 " + (Y + 4) + " 2 minecraft:air");
		server.runCommand("time set 6000");
		String[] clothes = {"head", "chest", "legs", "feet"};
		String[] wool = {"cap", "coat", "trousers", "boots"};
		for (int i = 0; i < 4; i++) {
			server.runCommand("item replace entity @p armor." + clothes[i] + " with malady:wool_" + wool[i]);
			server.runCommand("item replace entity @p hotbar." + (i + 1) + " with malady:wool_" + wool[i]);
		}
		for (int i = 0; i < 6; i++) {
			context.waitTicks(11);
			double angle = i * Math.PI / 3;
			context.runOnClient(client -> {
				client.options.hideGui = true;
				camera = new double[] {client.player.getX() + 2.2 * Math.sin(angle), client.player.getY() + 1.5, client.player.getZ() + 2.2 * Math.cos(angle), 180 - Math.toDegrees(angle), 12};
			});
			context.waitTicks(2);
			context.takeScreenshot("malady-wool-" + i);
		}
		context.runOnClient(client -> {
			camera = null;
			client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
			client.options.hideGui = false;
		});
		context.setScreen(() -> new net.minecraft.client.gui.screens.inventory.InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
		context.waitTicks(5);
		context.takeScreenshot("malady-wool-slots");
		context.setScreen(() -> null);
		server.runCommand("clear @p");

		// Frozen hands
		server.runCommand("malady injure @p frostbite right_arm 60");
		server.runCommand("malady injure @p frostbite left_leg 25");
		server.runCommand("malady body set @p temperature 37");
		context.waitTicks(10);
		context.takeScreenshot("malady-frostbite-own");
		side(context, true);
		context.waitTicks(3);
		context.takeScreenshot("malady-frostbite-side");
		side(context, false);
		treat(context, BodyPart.RIGHT_ARM, Treatment.WARM, "warm", false);
		context.takeScreenshot("malady-body-warmed");
		context.setScreen(() -> null);
		server.runCommand("malady body reset @p");

		// Rain, and a storm over sand
		server.runCommand("fillbiome 64 -64 -16 96 -40 16 minecraft:plains");
		server.runCommand("weather thunder");
		server.runCommand("malady body set @p wetness 90");
		context.waitTicks(120);
		context.takeScreenshot("malady-wet");
		side(context, true);
		context.waitTicks(10);
		context.takeScreenshot("malady-wet-side");
		side(context, false);
		float wind = context.computeOnClient(client -> dev.malady.climate.Climate.around(client.player).wind());
		if (wind < 4) {
			throw new AssertionError("a storm without wind: " + wind);
		}
		server.runCommand("fillbiome 64 -64 -16 96 -40 16 minecraft:desert");
		server.runCommand("fill 64 " + Y + " -16 96 " + Y + " 16 minecraft:air");
		server.runCommand("fill 64 " + (Y - 1) + " -16 96 " + (Y - 1) + " 16 minecraft:sand");
		context.waitTicks(40);
		context.takeScreenshot("malady-sandstorm");
		server.runCommand("weather clear");
		server.runCommand("time set 8000");
		server.runCommand("malady body reset @p");
		context.waitTicks(130); // the rain ends slowly
		server.runCommand("malady body set @p temperature 40.3");
		context.waitTicks(20);
		context.takeScreenshot("malady-hot");
		context.getInput().pressKey(InputConstants.KEY_H);
		context.waitTicks(5);
		hoverClimate(context);
		context.takeScreenshot("malady-hot-body");
		context.setScreen(() -> null);
		float[] now = context.computeOnClient(client -> new float[] {dev.malady.climate.Climate.around(client.player).air(), dev.malady.climate.Climate.around(client.player).feels()});
		if (now[0] < 38 || now[1] < now[0]) {
			throw new AssertionError("a desert at noon has " + now[0] + ", feels like " + now[1]);
		}
		server.runCommand("time set 6000");
		server.runCommand("fillbiome 64 -64 -16 96 -40 16 minecraft:plains");
		server.runCommand("malady body reset @p");
		context.waitTicks(10);
	}

	/** Looks up in the body screen where the player is. */
	private static void shelter(ClientGameTestContext context, String expected) {
		context.getInput().pressKey(InputConstants.KEY_H);
		context.waitTicks(5);
		hoverClimate(context);
		context.takeScreenshot("malady-shelter-" + expected);
		String now = context.computeOnClient(client -> dev.malady.climate.Climate.around(client.player).shelter());
		if (!now.equals(expected)) {
			throw new AssertionError("this is " + now + ", not " + expected);
		}
		context.setScreen(() -> null);
	}

	private static void hoverClimate(ClientGameTestContext context) {
		double[] at = context.computeOnClient(client -> {
			int[] line = ((BodyScreen) client.screen).findClimate();
			double scale = client.getWindow().getGuiScale();
			return new double[] {line[0] * scale, line[1] * scale};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(3);
	}

	private static void treatment(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("malady body reset @p");
		server.runCommand("clear @p");
		server.runCommand("tp @p 40.5 " + Y + " 0.5 0 20");
		for (String item : new String[] {"disinfectant", "bandage", "suture_kit", "splint", "tweezers", "rag", "burn_salve"}) {
			server.runCommand("give @p malady:" + item + " 3");
		}
		server.runCommand("malady injure @p laceration left_arm 70");
		server.runCommand("malady injure @p bite left_arm 25");
		server.runCommand("malady injure @p broken_bone right_leg 60");
		server.runCommand("malady injure @p burn head 40");
		server.runOnServer(s -> Trauma.injure(s.getPlayerList().getPlayers().getFirst(), Injury.fresh(InjuryType.DEEP_WOUND, BodyPart.TORSO, 45).lodged()));
		server.runCommand("malady infect @p 30");
		server.runCommand("malady body set @p pain_relief 100"); // no shaking hands
		context.waitTicks(15);
		treat(context, BodyPart.LEFT_ARM, Treatment.DISINFECT, "disinfect", false);
		treat(context, BodyPart.LEFT_ARM, Treatment.STITCH, "stitch", false);
		treat(context, BodyPart.LEFT_ARM, Treatment.BANDAGE, "bandage", false);
		treat(context, BodyPart.TORSO, Treatment.EXTRACT, "extract", false);
		treat(context, BodyPart.TORSO, Treatment.RAG, "rag", false);
		treat(context, BodyPart.HEAD, Treatment.SALVE, "salve", false);
		treat(context, BodyPart.HEAD, Treatment.BANDAGE, "head", true);
		treat(context, BodyPart.RIGHT_LEG, Treatment.SPLINT, "splint", false);
		context.takeScreenshot("malady-body-after");
		context.setScreen(() -> null);
		for (int dirt = 0; dirt <= 90; dirt += 45) {
			float now = dirt;
			server.runOnServer(s -> Trauma.change(s.getPlayerList().getPlayers().getFirst(), injuries -> new Injuries(injuries.list().stream().map(injury -> {
				var care = injury.care();
				return injury.withCare(new Care(care.lodged(), care.cleaned(), care.closed(), care.dressing(), now, care.infection(), care.closedWell(), care.dressedWell()));
			}).toList())));
			side(context, true);
			context.waitTicks(10);
			context.takeScreenshot("malady-dressed-" + dirt);
			side(context, false);
		}
		treat(context, BodyPart.TORSO, Treatment.UNDRESS, "undress", false);
		context.setScreen(() -> null);
		server.runCommand("malady injure @p scratch right_arm 60");
		server.runOnServer(s -> Trauma.change(s.getPlayerList().getPlayers().getFirst(), injuries ->
				injuries.with(injuries.list().size() - 1, Treatment.BANDAGE.apply(injuries.list().getLast()))));
		server.runCommand("clear @p");
		context.waitTicks(15);
		context.takeScreenshot("malady-own-arm");
		server.runCommand("malady body reset @p");
		context.waitTicks(10);
	}
}
