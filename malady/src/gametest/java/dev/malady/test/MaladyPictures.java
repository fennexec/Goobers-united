package dev.malady.test;

import dev.malady.body.Bodies;
import com.mojang.blaze3d.platform.InputConstants;
import dev.malady.body.BodyStat;
import dev.malady.client.minigame.Minigame;
import dev.malady.client.screen.BodyScreen;
import dev.malady.client.screen.TreatmentScreen;
import dev.malady.client.screen.WatchScreen;
import dev.malady.device.AirVent;
import dev.malady.device.DeviceBlock;
import dev.malady.device.CentralAir;
import dev.malady.device.ClimateDevice;
import dev.malady.device.Devices;
import dev.malady.device.MedicalFridge;
import dev.malady.device.Sterilizer;
import dev.malady.device.WaterPurifierBlock;
import dev.malady.food.MaladyItems;
import dev.malady.injury.BodyPart;
import dev.malady.treatment.Kept;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import dev.malady.injury.Care;
import dev.malady.injury.Injuries;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import dev.malady.treatment.Medicine;
import dev.malady.treatment.Treating;
import dev.malady.treatment.Treatment;
import dev.malady.device.HiddenDucts;
import dev.malady.wear.SmartWatch;
import dev.malady.wear.WearMenu;
import dev.malady.wear.WearSlot;
import dev.malady.wear.WearSlots;
import dev.malady.wear.Wearing;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

/** Starts the real game: {@code ./gradlew runClientGameTest}, pictures in build/run/clientGameTest/screenshots. MALADY_SCENE=needs,items takes only these parts. */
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

			String only = System.getenv("MALADY_SCENE"); // some parts, while working on them, or in two games at once
			java.util.List<String> scenes = only == null ? java.util.List.of() : java.util.List.of(only.split(","));
			if (scenes.isEmpty() || scenes.contains("needs")) {
				needs(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("injuries")) {
				injuries(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("items")) {
				items(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("treatment")) {
				treatment(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("inside")) {
				inside(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("shards")) {
				shards(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("climate")) {
				climate(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("wear")) {
				wear(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("watch")) {
				watch(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("ducts")) {
				ducts(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("water")) {
				water(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("hearth")) {
				hearth(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("herbs")) {
				herbs(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("anatomy")) {
				anatomy(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("hunting")) {
				hunting(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("pets")) {
				pets(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("pulse")) {
				pulse(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("doors")) {
				doors(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("agility")) {
				agility(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("running") || scenes.contains("gaits")) {
				gaits(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("running")) {
				running(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("rules")) {
				rules(context, server);
			}
			if (scenes.isEmpty() || scenes.contains("devices")) {
				devices(context, server);
			}
			if (!scenes.isEmpty() && !scenes.contains("devices")) { // these are looked at again after the world was closed
				return;
			}
			server.runCommand("tp @p 0.5 " + Y + " 0.5 0 40");
			context.waitTicks(20); // from far away: nothing can be placed before it is loaded
			world.getClientWorld().waitForChunksRender();
			server.runCommand("setblock 0 " + Y + " 2 minecraft:enchanting_table");
			for (int x = -2; x <= 2; x++) {
				server.runCommand("fill " + x + " " + Y + " 4 " + x + " " + (Y + 1) + " 4 minecraft:bookshelf");
			}
			server.runCommand("give @p minecraft:diamond_sword");
			server.runCommand("give @p minecraft:lapis_lazuli 32");
			server.runCommand("give @p minecraft:amethyst_shard 3");
			context.waitFor(client -> client.level.getBlockState(new BlockPos(0, Y, 2)).is(net.minecraft.world.level.block.Blocks.ENCHANTING_TABLE)); // it comes from far away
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
			world.getServer().runOnServer(s -> {
				if (!(s.overworld().getBlockEntity(new BlockPos(125, Y, 7)) instanceof MedicalFridge fridge) || !fridge.getItem(0).is(MaladyItems.BLOOD_BAG)
						|| !(s.overworld().getBlockEntity(new BlockPos(129, Y, 7)) instanceof ClimateDevice heater) || heater.target() != 23) {
					throw new AssertionError("the devices were not saved");
				}
				if (!HiddenDucts.at(s.overworld(), new BlockPos(125, Y + 2, 8)) || !HiddenDucts.at(s.overworld(), new BlockPos(125, Y + 3, 8))) {
					throw new AssertionError("the hidden ducts were not saved");
				}
				if (!Wearing.get(s.getPlayerList().getPlayers().getFirst(), WearSlots.LEFT_WRIST).is(MaladyItems.SMART_WATCH)) {
					throw new AssertionError("the watch was not saved");
				}
			});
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

	/** At certain ticks of a player's work, as one sees it oneself or from the side. */
	private static void moments(ClientGameTestContext context, String name, dev.malady.hearth.Work.Kind kind, boolean fromTheSide, int... ticks) {
		side(context, fromTheSide);
		for (int tick : ticks) {
			context.waitFor(client -> {
				var doing = dev.malady.hearth.Work.of(client.player);
				return doing != null && doing.kind() == kind && client.level.getGameTime() - doing.since() == tick;
			}, 200);
			context.takeScreenshot("malady-at-" + name + (fromTheSide ? "-side-" : "-") + (tick < 10 ? "0" : "") + tick);
		}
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
			Object[] now = context.computeOnClient(client -> client.screen instanceof dev.malady.client.screen.WoundScreen screen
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
			double[] at = context.computeOnClient(client -> client.screen instanceof dev.malady.client.screen.WoundScreen screen ? screen.onScreen(hand[0], hand[1]) : null);
			if (at == null) {
				throw new AssertionError(name + ": the screen closed too early");
			}
			double scale = ((Number) now[4]).doubleValue();
			context.getInput().setCursorPos(at[0] * scale, at[1] * scale);
			boolean stitching = now[5].equals("stitch") || now[5].equals("sew");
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

	private static void wear(TestServerContext server, WearSlot slot, ItemStack stack) {
		server.runOnServer(s -> Wearing.set(s.getPlayerList().getPlayers().getFirst(), slot, stack));
	}

	/** Clicks a slot of the open inventory by its number in the player's own menu. */
	private static void click(ClientGameTestContext context, int slot, boolean creative) {
		double[] at = context.computeOnClient(client -> {
			var place = ((AbstractContainerScreen<?>) client.screen).getMenu().slots.get(slot);
			double scale = client.getWindow().getGuiScale();
			return new double[] {((client.screen.width - (creative ? 195 : 176)) / 2 + place.x + 8) * scale, ((client.screen.height - (creative ? 136 : 166)) / 2 + place.y + 8) * scale};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(2);
		context.getInput().pressMouse(0);
		context.waitTicks(3);
	}

	private static int slot(ClientGameTestContext context, WearSlot slot) {
		return context.computeOnClient(client -> client.player.inventoryMenu.slots.stream().filter(each -> each instanceof WearMenu.Place place && place.slot() == slot).findFirst().orElseThrow().index);
	}

	private static void worn(TestServerContext server, WearSlot slot, net.minecraft.world.item.Item item) {
		server.runOnServer(s -> {
			ItemStack is = Wearing.get(s.getPlayerList().getPlayers().getFirst(), slot);
			if (!is.is(item)) {
				throw new AssertionError(slot.id() + " has " + is + ", not " + item);
			}
		});
	}

	/** Things to wear: put on with the mouse and from the hand, seen from all sides, with armor and without. */
	private static void wear(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("malady body reset @p");
		server.runCommand("clear @p");
		server.runCommand("item replace entity @p armor.chest with minecraft:air");
		server.runCommand("time set 6000");
		server.runCommand("tp @p 170.5 " + Y + " 0.5 0 0");
		context.waitTicks(20);
		String[] things = {"malady:smart_watch", "malady:surgical_mask", "malady-test:shirt", "malady-test:raincoat"};
		for (int i = 0; i < things.length; i++) {
			server.runCommand("item replace entity @p hotbar." + i + " with " + things[i]);
		}
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyInventory);
		context.waitTicks(5);
		click(context, slot(context, WearSlots.LEFT_WRIST), false);
		context.takeScreenshot("malady-wear-empty");
		click(context, 36, false);
		click(context, slot(context, WearSlots.FACE), false); // a watch does not go there
		click(context, slot(context, WearSlots.LEFT_WRIST), false);
		worn(server, WearSlots.LEFT_WRIST, MaladyItems.SMART_WATCH);
		worn(server, WearSlots.FACE, net.minecraft.world.item.Items.AIR);
		context.runOnClient(client -> client.gameMode.handleInventoryMouseClick(client.player.inventoryMenu.containerId, 37, 0, // as the screen does it with shift
				net.minecraft.world.inventory.ClickType.QUICK_MOVE, client.player));
		context.waitTicks(3);
		worn(server, WearSlots.FACE, MaladyItems.SURGICAL_MASK);
		context.takeScreenshot("malady-wear-inventory");
		double[] book = context.computeOnClient(client -> new double[] {((client.screen.width - 176) / 2 + 114) * (double) client.getWindow().getGuiScale(), (client.screen.height / 2 - 13) * (double) client.getWindow().getGuiScale()});
		context.getInput().setCursorPos(book[0], book[1]);
		context.getInput().pressMouse(0);
		context.waitTicks(5);
		context.takeScreenshot("malady-wear-recipe-book");
		context.runOnClient(client -> {
			if (!WearMenu.covered) {
				throw new AssertionError("the recipe book did not open");
			}
		});
		double[] open = context.computeOnClient(client -> new double[] {((177 + (client.screen.width - 176 - 200) / 2) + 114) * (double) client.getWindow().getGuiScale()});
		context.getInput().setCursorPos(open[0], book[1]);
		context.getInput().pressMouse(0);
		context.waitTicks(3);
		context.setScreen(() -> null);

		look(context, 170.5, Y + 1.7, 1.9, 180, 8);
		context.takeScreenshot("malady-wear-mask");
		look(context, 171.9, Y + 1.7, 1.5, 125, 10);
		context.takeScreenshot("malady-wear-mask-side");
		look(context, 171.75, Y + 1, 0.9, 110, 12);
		context.takeScreenshot("malady-wear-watch");
		wear(server, WearSlots.NECK, new ItemStack(MaladyItems.SCARF));
		wear(server, WearSlots.EYES, new ItemStack(MaladyItems.SUNGLASSES));
		context.waitTicks(5);
		look(context, 170.5, Y + 1.7, 1.9, 180, 8);
		context.takeScreenshot("malady-wear-scarf-mask");
		wear(server, WearSlots.FACE, ItemStack.EMPTY);
		context.waitTicks(5);
		look(context, 170.5, Y + 1.7, 1.9, 180, 8);
		context.takeScreenshot("malady-wear-scarf");
		look(context, 171.9, Y + 1.7, 1.5, 125, 10);
		context.takeScreenshot("malady-wear-scarf-side");
		look(context, 171.6, Y + 1.8, -1.1, 35, 10);
		context.takeScreenshot("malady-wear-scarf-back");
		for (String[] outfit : new String[][] {{"malady:wool_cap", "malady:wool_coat"}, {"minecraft:iron_helmet", "minecraft:diamond_chestplate"}}) {
			server.runCommand("item replace entity @p armor.head with " + outfit[0]);
			server.runCommand("item replace entity @p armor.chest with " + outfit[1]);
			context.waitTicks(5);
			look(context, 171.5, Y + 1.7, 1.9, 145, 8);
			context.takeScreenshot("malady-wear-scarf-" + outfit[1].substring(outfit[1].indexOf(':') + 1));
		}
		server.runCommand("item replace entity @p armor.head with minecraft:air");
		server.runCommand("item replace entity @p armor.chest with minecraft:air");
		context.runOnClient(client -> {
			camera = null;
			client.options.hideGui = false;
		});
		server.runCommand("fill 160 " + (Y - 1) + " -10 180 " + (Y - 1) + " 10 minecraft:sand replace #minecraft:dirt");
		server.runCommand("time set 9500");
		for (String eyes : new String[] {"sunglasses", "glare"}) {
			server.runCommand("tp @p 170.5 " + Y + " 0.5 90 -30"); // to the west, where the sun is
			context.waitTicks(60);
			context.takeScreenshot("malady-wear-eyes-" + eyes);
			wear(server, WearSlots.EYES, ItemStack.EMPTY);
		}
		server.runCommand("time set 6000");
		server.runCommand("tp @p 170.5 " + Y + " 0.5 0 0");
		wear(server, WearSlots.NECK, ItemStack.EMPTY);
		wear(server, WearSlots.FACE, new ItemStack(MaladyItems.SURGICAL_MASK));
		context.waitTicks(5);
		for (int slot = 2; slot < 4; slot++) {
			int now = slot;
			context.runOnClient(client -> client.player.getInventory().setSelectedSlot(now));
			context.waitTicks(3);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(10);
			look(context, 171.7, Y + 1.6, 2.7, 150, 12);
			context.takeScreenshot("malady-wear-" + (slot == 2 ? "shirt" : "raincoat"));
		}
		worn(server, WearSlots.UNDERWEAR, dev.malady.wear.TestClothes.SHIRT);
		worn(server, WearSlots.OUTERWEAR, dev.malady.wear.TestClothes.RAINCOAT);
		server.runCommand("item replace entity @p armor.chest with minecraft:diamond_chestplate");
		server.runCommand("item replace entity @p armor.head with minecraft:iron_helmet");
		context.waitTicks(5);
		look(context, 171.7, Y + 1.6, 2.7, 150, 12);
		context.takeScreenshot("malady-wear-over-armor");
		wear(server, WearSlots.OUTERWEAR, ItemStack.EMPTY);
		context.waitTicks(5);
		context.takeScreenshot("malady-wear-under-armor");
		wear(server, WearSlots.RIGHT_WRIST, new ItemStack(MaladyItems.SMART_WATCH));
		context.runOnClient(client -> {
			camera = null;
			client.options.hideGui = false;
		});
		context.waitTicks(10);
		context.takeScreenshot("malady-wear-first-person");

		server.runCommand("item replace entity @p armor.chest with minecraft:air");
		server.runCommand("item replace entity @p armor.head with minecraft:air");
		wear(server, WearSlots.LEFT_WRIST, ItemStack.EMPTY);
		server.runCommand("item replace entity @p hotbar.0 with malady:smart_watch");
		server.runCommand("gamemode creative @p");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyInventory);
		context.waitTicks(5);
		double[] tab = context.computeOnClient(client -> new double[] {((client.screen.width - 195) / 2 + 182) * (double) client.getWindow().getGuiScale(), ((client.screen.height - 136) / 2 + 150) * (double) client.getWindow().getGuiScale()});
		context.getInput().setCursorPos(tab[0], tab[1]);
		context.getInput().pressMouse(0);
		context.waitTicks(5);
		click(context, 36, true);
		click(context, slot(context, WearSlots.LEFT_WRIST), true);
		worn(server, WearSlots.LEFT_WRIST, MaladyItems.SMART_WATCH);
		context.takeScreenshot("malady-wear-creative");
		context.setScreen(() -> null);
		server.runCommand("gamemode survival @p");
		for (WearSlot slot : WearSlots.REGISTRY) {
			wear(server, slot, ItemStack.EMPTY);
		}
		server.runCommand("clear @p");
		context.waitTicks(5);
	}

	/** A tree is chopped and falls, a log is split, a campfire laid; fireplaces with all that belongs to them. */
	private static void hearth(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("malady body reset @p");
		server.runCommand("clear @p");
		server.runCommand("time set 6000");
		server.runCommand("tp @p 240.5 " + Y + " 0.5 0 10");
		context.waitTicks(20);
		server.runCommand("setblock 240 " + (Y - 1) + " 3 minecraft:dirt");
		// Always the same tree: grown ones have their branches where they like
		server.runCommand("fill 238 " + (Y + 3) + " 1 242 " + (Y + 4) + " 5 minecraft:oak_leaves[distance=2]");
		server.runCommand("fill 239 " + (Y + 5) + " 2 241 " + (Y + 6) + " 4 minecraft:oak_leaves[distance=1]");
		server.runCommand("fill 240 " + Y + " 3 240 " + (Y + 5) + " 3 minecraft:oak_log");
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(0));
		server.runCommand("item replace entity @p hotbar.0 with minecraft:iron_axe");
		context.waitTicks(15);
		context.takeScreenshot("malady-tree");
		context.getInput().holdKey(options -> options.keyAttack);
		moments(context, "chop", dev.malady.hearth.Work.Kind.CHOP, false, 2, 5, 7, 8, 9, 13);
		moments(context, "chop", dev.malady.hearth.Work.Kind.CHOP, true, 2, 6, 8, 9, 11, 14);
		context.getInput().releaseKey(options -> options.keyAttack);
		context.waitTicks(20);
		look(context, 241.6, Y + 1.9, 1.6, 40, 10);
		context.takeScreenshot("malady-tree-notched");
		context.runOnClient(client -> {
			camera = null;
			client.options.hideGui = false;
		});
		context.getInput().holdKey(options -> options.keyAttack);
		context.waitFor(client -> dev.malady.client.hearth.FallingTrees.count() > 0, 400);
		context.getInput().releaseKey(options -> options.keyAttack);
		look(context, 250, Y + 3, 4, 90, 5);
		for (int i = 0; i < 6; i++) {
			context.takeScreenshot("malady-tree-falls-" + i);
			context.waitTicks(9);
		}
		context.waitFor(client -> dev.malady.client.hearth.FallingTrees.count() == 0, 200);
		context.takeScreenshot("malady-tree-fallen");
		server.runCommand("kill @e[type=item]");
		server.runCommand("fill 236 " + Y + " 1 246 " + (Y + 8) + " 12 minecraft:air");

		// Splitting
		server.runCommand("setblock 240 " + Y + " 2 minecraft:oak_log");
		server.runCommand("tp @p 240.5 " + Y + " 0.9 0 21");
		context.runOnClient(client -> {
			camera = null;
			client.options.hideGui = false;
		});
		context.waitTicks(10);
		context.getInput().holdKey(options -> options.keyAttack);
		moments(context, "split", dev.malady.hearth.Work.Kind.SPLIT, false, 4, 8, 10, 12, 15);
		moments(context, "split", dev.malady.hearth.Work.Kind.SPLIT, true, 4, 8, 11);
		context.waitFor(client -> client.level.getBlockState(new BlockPos(240, Y, 2)).isAir(), 200);
		context.getInput().releaseKey(options -> options.keyAttack);
		context.waitTicks(6);
		context.takeScreenshot("malady-split-done");
		context.waitTicks(20);
		server.runCommand("kill @e[type=item]");
		server.runCommand("tp @p 240.5 " + Y + " 0.9 0 45");

		// A campfire
		server.runCommand("item replace entity @p hotbar.0 with malady:split_log 2");
		server.runCommand("item replace entity @p hotbar.1 with malady:split_log[malady:wood=\"minecraft:birch_log\"] 9");
		server.runCommand("item replace entity @p hotbar.2 with malady:split_log[malady:wood=\"minecraft:dark_oak_log\"] 9");
		server.runCommand("item replace entity @p hotbar.3 with malady:trowel");
		server.runCommand("item replace entity @p hotbar.4 with minecraft:stick 9");
		context.waitTicks(10);
		hold(context, "split-log");
		context.getInput().pressKey(options -> options.keyUse);
		moments(context, "lay", dev.malady.hearth.Work.Kind.LAY, false, 2, 5, 8, 12);
		context.waitTicks(20);
		context.takeScreenshot("malady-campfire-1");
		for (int i = 0; i < 3; i++) {
			int slot = i == 0 ? 0 : i;
			context.runOnClient(client -> client.player.getInventory().setSelectedSlot(slot));
			context.waitTicks(3);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(24);
		}
		context.takeScreenshot("malady-campfire-4");
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(4));
		context.waitTicks(3);
		context.getInput().pressKey(options -> options.keyUse);
		moments(context, "drill", dev.malady.hearth.Work.Kind.DRILL, false, 8, 14, 45);
		moments(context, "drill", dev.malady.hearth.Work.Kind.DRILL, true, 60);
		context.waitTicks(60);
		server.runCommand("setblock 240 " + Y + " 2 malady:campfire[lit=true]{wood:[{wood:\"minecraft:oak_log\"},{wood:\"minecraft:birch_log\"},{wood:\"minecraft:oak_log\"},{wood:\"minecraft:dark_oak_log\",burnt:800}],ash:1b}");
		context.waitTicks(30);
		context.takeScreenshot("malady-campfire-lit");

		// Fireplaces in a row: with a trowel from the player's hand first
		server.runCommand("fill 230 " + Y + " 14 250 " + (Y + 3) + " 14 minecraft:stone_bricks");
		server.runCommand("tp @p 240.5 " + Y + " 11.5 0 20");
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(3));
		context.waitTicks(15);
		context.getInput().pressKey(options -> options.keyUse);
		moments(context, "mason", dev.malady.hearth.Work.Kind.MASON, false, 8, 12, 14, 18);
		moments(context, "mason", dev.malady.hearth.Work.Kind.MASON, true, 23);
		context.waitTicks(40);
		context.takeScreenshot("malady-fireplace-fresh");
		String wood = "wood:[{wood:\"minecraft:oak_log\"},{wood:\"minecraft:birch_log\"},{wood:\"minecraft:oak_log\"},{wood:\"minecraft:spruce_log\"}]";
		String[][] made = {
				{"231", "single", "true", "bricks", ""}, {"233", "single", "true", "stone_bricks", ",trim:{id:\"minecraft:gold_ingot\",count:1},mantel:{id:\"minecraft:oak_slab\",count:1}"},
				{"235", "right_of_two", "true", "deepslate_bricks", ",front:{id:\"minecraft:iron_bars\",count:1}"}, {"236", "left_of_two", "true", "deepslate_bricks", ",front:{id:\"minecraft:iron_bars\",count:1}"},
				{"239", "right_of_three", "true", "white_concrete", ",mantel:{id:\"minecraft:dark_oak_slab\",count:1}"},
				{"240", "middle", "true", "white_concrete", ",mantel:{id:\"minecraft:dark_oak_slab\",count:1}"},
				{"241", "left_of_three", "true", "white_concrete", ",mantel:{id:\"minecraft:dark_oak_slab\",count:1}"},
				{"244", "right_of_two", "true", "sandstone", ",front:{id:\"minecraft:orange_stained_glass_pane\",count:1},trim:{id:\"minecraft:copper_ingot\",count:1}"},
				{"245", "left_of_two", "true", "sandstone", ",front:{id:\"minecraft:orange_stained_glass_pane\",count:1},trim:{id:\"minecraft:copper_ingot\",count:1}"},
				{"247", "single", "true", "bricks", ",front:{id:\"minecraft:light_blue_stained_glass\",count:1}"}, {"249", "single", "true", "bricks", ",open:1b,front:{id:\"minecraft:glass_pane\",count:1}"}};
		for (String[] each : made) {
			server.runCommand("setblock " + each[0] + " " + Y + " 14 malady:fireplace[facing=north,part=" + each[1] + ",lit=" + each[2] + "]{material:{Name:\"minecraft:" + each[3] + "\"}," + wood + each[4] + "}");
		}
		for (int x : new int[] {231, 233, 235, 236, 239, 241, 244, 249}) {
			for (int y = 1; y < 6; y++) {
				server.runCommand("setblock " + x + " " + (Y + y) + " 14 malady:chimney[top=" + (y == 5) + "]{material:{Name:\"minecraft:" + (x < 234 ? "stone_bricks" : x < 237 ? "deepslate_bricks" : x < 243 ? "white_concrete" : "sandstone") + "\"}}");
			}
		}
		for (int y = 0; y < 5; y++) { // this one has its chimney behind it
			server.runCommand("setblock 247 " + (Y + y) + " 15 malady:chimney[top=" + (y == 4) + "]{material:{Name:\"minecraft:bricks\"}}");
		}
		server.runCommand("setblock 247 " + (Y + 1) + " 14 minecraft:potted_poppy");
		// How wood burns down
		for (int i = 0; i < 8; i++) {
			String piece = "{wood:\"minecraft:" + (i % 2 == 0 ? "oak" : "birch") + "_log\",burnt:" + i * 140 + "}";
			server.runCommand("setblock " + (231 + 2 * i) + " " + Y + " 9 malady:campfire[lit=" + (i == 3 || i == 5) + "]{wood:[" + (i == 7 ? "" : piece + "," + piece + "," + piece + "," + piece) + "],ash:" + (i > 0) + ",charcoal:" + (i == 7 ? 2 : 0) + "}");
		}
		context.waitTicks(80);
		// Burning down: fresh, half, nearly gone, out; and ash under a whole fireplace
		int[] burnt = {0, 350, 700, 960};
		for (int i = 0; i < 4; i++) {
			String each = "{wood:\"minecraft:oak_log\",burnt:" + burnt[i] + "}";
			server.runCommand("setblock " + (222 + 2 * i) + " " + Y + " 0 malady:campfire[lit=true]{ash:1b,wood:[" + String.join(",", java.util.Collections.nCopies(4, each)) + "]}");
			server.runCommand("setblock " + (222 + 2 * i) + " " + Y + " -4 malady:fireplace[facing=north,lit=true]{material:{Name:\"minecraft:bricks\"},ash:1b,wood:[" + String.join(",", java.util.Collections.nCopies(4, each)) + "]}");
		}
		look(context, 225.5, Y + 2.2, -3 + 0.2, 0, 38);
		context.takeScreenshot("malady-burning-campfires");
		look(context, 225.5, Y + 1.0, -7, 0, 10);
		context.takeScreenshot("malady-burning-fireplaces");
		// Chimneys side by side, also around a corner and at a wall
		for (int[] at : new int[][] {{229, 5}, {230, 5}, {230, 6}, {227, 5}}) {
			server.runCommand("setblock " + at[0] + " " + Y + " " + at[1] + " malady:chimney{material:{Name:\"minecraft:bricks\"}}");
		}
		server.runCommand("setblock 226 " + Y + " 5 minecraft:stone_bricks");
		look(context, 229.2, Y + 2.6, 2.8, 0, 38);
		context.takeScreenshot("malady-chimneys-beside");
		// The doors swing
		server.runCommand("clear @p");
		look(context, 245.0, Y + 1.3, 11.9, 0, 18);
		server.runCommand("tp @p 245.3 " + Y + " 11.8 0 25");
		context.runOnClient(client -> client.player.setInvisible(true));
		for (String way : new String[] {"left", "left-shut", "right", "right-shut"}) {
			server.runCommand("tp @p " + (way.startsWith("left") ? 245.5 : 244.5) + " " + Y + " 11.8 0 25");
			context.waitTicks(15);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(3);
			for (int i = 0; i < 4; i++) {
				context.takeScreenshot("malady-doors-" + way + "-" + i);
				context.waitTicks(3);
			}
		}
		context.runOnClient(client -> client.player.setInvisible(false));
		look(context, 233.5, Y + 1.7, 12.4, 0, 28);
		context.takeScreenshot("malady-mantel-near");
		context.runOnClient(client -> {
			camera = null;
			client.options.hideGui = false;
		});
		// The rest of what hands do: glass, charcoal, flint and steel
		server.runCommand("clear @p");
		server.runCommand("setblock 238 " + Y + " 4 malady:campfire{wood:[],ash:1b,charcoal:2}");
		server.runCommand("tp @p 238.5 " + Y + " 2.7 0 45");
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(0));
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		moments(context, "take", dev.malady.hearth.Work.Kind.TAKE, false, 3, 7, 12);
		context.waitTicks(15);
		server.runCommand("setblock 238 " + Y + " 4 malady:campfire{" + wood + "}");
		server.runCommand("item replace entity @p hotbar.0 with minecraft:flint_and_steel");
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		moments(context, "strike", dev.malady.hearth.Work.Kind.STRIKE, false, 3, 5, 9, 11);
		moments(context, "strike", dev.malady.hearth.Work.Kind.STRIKE, true, 16);
		context.waitTicks(15);
		server.runCommand("item replace entity @p hotbar.0 with minecraft:red_stained_glass_pane");
		server.runCommand("tp @p 231.5 " + Y + " 12.3 0 35");
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		moments(context, "fit", dev.malady.hearth.Work.Kind.FIT, false, 4, 7, 10, 14);
		context.waitTicks(15);
		server.runCommand("tp @p 240.5 " + Y + " -6 0 0");
		context.waitTicks(5);
		look(context, 233.6, Y + 1.3, 11.3, 0, 6);
		context.takeScreenshot("malady-fireplaces-left");
		look(context, 240.5, Y + 1.2, 11.7, 0, 6);
		context.takeScreenshot("malady-fireplaces-wide");
		look(context, 247, Y + 1.3, 11.3, 0, 6);
		context.takeScreenshot("malady-fireplaces-right");
		look(context, 233, Y + 1.6, 6.8, 0, 30);
		context.takeScreenshot("malady-burning-1");
		look(context, 235.5, Y + 1.6, 6.8, 0, 30);
		context.takeScreenshot("malady-burning-2");
		look(context, 243, Y + 1.6, 6.8, 0, 30);
		context.takeScreenshot("malady-burning-3");
		look(context, 240, Y + 8, 0, 0, 15);
		context.takeScreenshot("malady-chimneys");
		server.runCommand("time set 14500");
		look(context, 240.5, Y + 1.4, 9.8, 0, 4);
		context.waitTicks(25);
		context.takeScreenshot("malady-fireplace-night");
		server.runCommand("time set 6000");
		context.runOnClient(client -> {
			camera = null;
			client.options.hideGui = false;
		});
		server.runCommand("clear @p");
		context.waitTicks(3);
	}

	private static void overAt(ClientGameTestContext context, String name, int... ticks) {
		context.waitFor(client -> dev.malady.client.agility.AgilityClient.over(client.player, 1) != null, 60);
		for (int tick : ticks) {
			context.waitFor(client -> {
				var over = dev.malady.client.agility.AgilityClient.over(client.player, 1);
				return over == null || over.ticks() >= tick; // over: a picture takes some time as well
			}, 100);
			context.takeScreenshot("malady-" + name + "-" + (tick < 10 ? "0" : "") + tick);
		}
	}

	private static void isAt(ClientGameTestContext context, String what, java.util.function.Predicate<net.minecraft.world.phys.Vec3> where) {
		String at = context.computeOnClient(client -> where.test(client.player.position()) ? null : client.player.position().toString());
		if (at != null) {
			throw new AssertionError(what + ": " + at);
		}
	}

	private static boolean slides(net.minecraft.client.Minecraft client) {
		return dev.malady.agility.Agility.sliding(client.player) != null;
	}

	private static void doorAt(ClientGameTestContext context, String name, int... ticks) {
		for (int tick : ticks) {
			context.waitFor(client -> {
				var touch = dev.malady.agility.Doors.of(client.player);
				return touch != null && client.level.getGameTime() - touch.since() >= tick;
			}, 60);
			context.takeScreenshot("malady-door-" + name + "-" + (tick < 10 ? "0" : "") + tick);
		}
	}

	static void door(TestServerContext server, int x, String facing, String hinge) {
		for (String half : new String[] {"lower", "upper"}) { // both at once would be better, but nobody looks yet
			server.runCommand("setblock " + x + " " + (half.equals("lower") ? Y : Y + 1) + " 8 minecraft:oak_door[facing=" + facing + ",hinge=" + hinge + ",half=" + half + "] strict");
		}
	}

	/** By hand from both sides, and through closed ones at a run with the real keys. Then jumping and vaulting out of a sprint. */
	/** Organs have to lie where the models are, in every stance. */
	private static void anatomy(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("clear @p");
		server.runCommand("malady body reset @p");
		server.runCommand("time set midnight"); // the undead do not burn
		server.runCommand("effect give @p minecraft:night_vision infinite 0 true");
		server.runOnServer(running -> { // the view is for operators, whom a world of one's own does not have
			running.getPlayerList().setAllowCommandsForAllPlayers(true);
			running.getPlayerList().sendPlayerPermissionLevel(running.getPlayerList().getPlayers().getFirst());
		});
		server.runCommand("tp @p 420.5 " + Y + " 0.5 0 0");
		context.waitTicks(30);
		String[] mobs = {"cow", "pig", "sheep", "wolf", "horse", "chicken", "fox", "rabbit", "donkey", "zombie", "villager", "skeleton"};
		for (int i = 0; i < mobs.length; i++) {
			server.runCommand("summon " + mobs[i] + " " + (411.5 + i % 6 * 3) + " " + Y + " " + (8.5 + i / 6 * 4) + " {NoAI:1b,Silent:1b,Rotation:[90f,0f],PersistenceRequired:1b,Tame:1b}");
		}
		server.runCommand("execute as @e[type=!player,distance=..40] at @s run rotate @s 65 0");
		context.waitTicks(20);
		for (boolean inside : new boolean[] {false, true}) {
			context.runOnClient(client -> dev.malady.client.anatomy.AnatomyView.show(inside));
			String name = inside ? "-inside" : "";
			look(context, 415.5, Y + 1.7, 3.3, 0, 12);
			context.waitTicks(3);
			context.takeScreenshot("malady-anatomy-left" + name);
			look(context, 423.5, Y + 1.7, 3.3, 0, 12);
			context.waitTicks(3);
			context.takeScreenshot("malady-anatomy-right" + name);
			look(context, 419.5, Y + 4.5, 6.5, 0, 35);
			context.waitTicks(3);
			context.takeScreenshot("malady-anatomy-back" + name);
			for (int i = 0; i < mobs.length; i++) { // each from its left side
				look(context, 411.5 + i % 6 * 3 + 0.9, Y + 1.5, 8.5 + i / 6 * 4 - 2.1, 25, 22);
				context.takeScreenshot("malady-organs-" + mobs[i] + name);
			}
		}
		server.runCommand("kill @e[type=!player]");
		String[] more = {"goat", "polar_bear", "llama", "camel", "cat", "ocelot", "panda", "hoglin", "ravager", "turtle", "creeper", "enderman", "spider", "armadillo"};
		for (int i = 0; i < more.length; i++) {
			server.runCommand("summon " + more[i] + " " + (403.5 + i % 7 * 5) + " " + Y + " " + (12.5 + i / 7 * 9) + " {NoAI:1b,Silent:1b,Rotation:[65f,0f],PersistenceRequired:1b,IsImmuneToZombification:1b}");
		}
		context.waitTicks(20);
		for (int i = 0; i < more.length; i++) {
			look(context, 403.5 + i % 7 * 5 + 1.8, Y + 2.6, 12.5 + i / 7 * 9 - 3.8, 25, 20);
			context.takeScreenshot("malady-more-" + more[i]);
		}
		server.runCommand("kill @e[type=!player]");
		var input = context.getInput();
		look(context, 418.3, Y + 1.2, 1.3, -110, 18);
		context.waitTicks(25);
		context.takeScreenshot("malady-anatomy-player");
		input.holdKey(options -> options.keyShift);
		context.waitTicks(10);
		context.takeScreenshot("malady-anatomy-crouching");
		input.releaseKey(options -> options.keyShift);
		context.waitTicks(5);
		input.pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_Z);
		context.waitTicks(15);
		context.takeScreenshot("malady-anatomy-crawling");
		input.pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_Z);
		context.waitTicks(10);
		server.runCommand("damage @p 24");
		context.waitTicks(40);
		context.takeScreenshot("malady-anatomy-collapsed");
		look(context, 420.5, Y + 3.2, 0.5, 0, 90);
		context.takeScreenshot("malady-anatomy-collapsed-above");
		server.runCommand("malady body reset @p");
		context.runOnClient(client -> {
			dev.malady.client.anatomy.AnatomyView.show(false);
			camera = null;
		});
	}

	/** The player shoots the nearest animal of this kind through a point of its body, in blocks up from the ground and to the front. */
	private static void shoot(TestServerContext server, String type, double y, double front, float damage) {
		server.runOnServer(running -> {
			var player = running.getPlayerList().getPlayers().getFirst();
			var body = player.level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class, player.getBoundingBox().inflate(30), mob -> net.minecraft.world.entity.EntityType.getKey(mob.getType()).getPath().equals(type)).getFirst();
			var forward = net.minecraft.world.phys.Vec3.directionFromRotation(0, body.yBodyRot);
			var way = new net.minecraft.world.phys.Vec3(0.1, -0.04, 1).normalize();
			var from = body.position().add(forward.scale(front)).add(0, y, 0).subtract(way.scale(4));
			var passage = dev.malady.anatomy.Anatomy.passage(body, from, way);
			body.invulnerableTime = 0;
			body.hurtServer(player.level(), body.damageSources().generic(), dev.malady.api.Health.struck(body, player, passage, from, way, damage));
		});
	}

	/** One's own pulse: by hand, in a hurry, and what the body screen tells of it. */
	private static void pulse(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("clear @p");
		server.runCommand("malady body reset @p");
		server.runCommand("time set noon");
		server.runCommand("tp @p 40.5 " + Y + " 0.5 0 20");
		context.waitTicks(20);
		for (boolean quick : new boolean[] {false, true}) {
			if (quick) {
				server.runCommand("malady injure @p hurt_liver torso 60");
				server.runCommand("malady body set @p pain_relief 100");
				server.runCommand("malady body set @p blood 72");
				context.waitTicks(10);
			}
			context.setScreen(() -> null);
			context.getInput().pressKey(InputConstants.KEY_H);
			context.waitTicks(3);
			double[] at = context.computeOnClient(client -> {
				int[] button = ((BodyScreen) client.screen).findPulse();
				double scale = client.getWindow().getGuiScale();
				return new double[] {button[0] * scale, button[1] * scale};
			});
			context.getInput().setCursorPos(at[0], at[1]);
			context.waitTicks(3);
			context.takeScreenshot("malady-pulse-button-" + quick);
			if (quick) {
				context.getInput().holdShift();
			}
			context.getInput().pressMouse(0);
			if (quick) {
				context.getInput().releaseShift();
				context.waitTicks(22);
				context.takeScreenshot("malady-pulse-hands");
				side(context, true);
				context.waitTicks(6);
				context.takeScreenshot("malady-pulse-side");
				side(context, false);
			} else {
				play(context, "pulse");
			}
			context.waitFor(client -> Treating.active(client.player) == null && client.screen instanceof BodyScreen);
			context.waitTicks(3);
			context.takeScreenshot("malady-pulse-told-" + quick);
		}
		context.setScreen(() -> null);
		server.runCommand("malady body reset @p");
	}

	/** First aid for a wolf and a horse, by hand and in a hurry. */
	private static void pets(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("clear @p");
		server.runCommand("malady body reset @p");
		server.runCommand("time set noon");
		server.runCommand("tp @p 540.5 " + Y + " 0.5 0 40");
		context.waitTicks(30);
		server.runCommand("summon wolf 540.5 " + Y + " 2.1 {Silent:1b,Rotation:[90f,0f]}");
		server.runCommand("summon horse 546.5 " + Y + " 2.6 {NoAI:1b,Silent:1b,Tame:1b,Rotation:[90f,0f]}");
		context.waitTicks(5);
		server.runOnServer(running -> {
			var player = running.getPlayerList().getPlayers().getFirst();
			var wolf = player.level().getEntitiesOfClass(net.minecraft.world.entity.animal.wolf.Wolf.class, player.getBoundingBox().inflate(6)).getFirst();
			wolf.tame(player);
			wolf.setOrderedToSit(true);
		});
		context.waitTicks(5);
		server.runOnServer(running -> { // through a lung, the liver and a bone
			var player = running.getPlayerList().getPlayers().getFirst();
			var wolf = player.level().getEntitiesOfClass(net.minecraft.world.entity.animal.wolf.Wolf.class, player.getBoundingBox().inflate(6)).getFirst();
			var part = BodyPart.TORSO;
			var passage = new dev.malady.anatomy.Passage(java.util.stream.Stream.of(dev.malady.anatomy.Organ.LEFT_LUNG, dev.malady.anatomy.Organ.LIVER, dev.malady.anatomy.Organ.BONE)
					.map(organ -> new dev.malady.anatomy.Passage.Stretch(part, organ, 3.9, 4.1)).toList());
			dev.malady.api.Health.struck(wolf, player, passage, wolf.position().add(0, 0.5, -4), new net.minecraft.world.phys.Vec3(0, 0, 1), 0.1f);
		});
		shoot(server, "horse", 1.0, -0.2, 1);
		context.runOnClient(client -> client.options.hideGui = false);
		for (Treatment treatment : new Treatment[] {Treatment.SEAL, Treatment.PACK, Treatment.BANDAGE, Treatment.SPLINT}) {
			server.runOnServer(running -> {
				var player = running.getPlayerList().getPlayers().getFirst();
				var wolf = player.level().getEntitiesOfClass(net.minecraft.world.entity.animal.wolf.Wolf.class, player.getBoundingBox().inflate(6)).getFirst();
				System.out.println("pet before " + treatment + ": " + dev.malady.hunting.Pets.hurt(wolf));
				player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(treatment.item(), 4));
			});
			context.waitTicks(10);
			boolean needed = context.computeOnClient(client -> client.hitResult instanceof net.minecraft.world.phys.EntityHitResult hit && dev.malady.hunting.Pets.fits(hit.getEntity(), client.player.getMainHandItem()) != null);
			context.takeScreenshot("malady-pet-" + treatment.id());
			if (!needed) {
				continue;
			}
			context.getInput().pressMouse(1);
			play(context, "pet-" + treatment.id(), picture -> { });
			context.waitFor(client -> client.screen == null);
			context.waitTicks(12);
		}
		context.takeScreenshot("malady-pet-after");
		server.runCommand("tp @p 546.5 " + Y + " 0.7 0 25");
		context.waitTicks(15);
		context.takeScreenshot("malady-pet-horse");
		server.runOnServer(running -> {
			var player = running.getPlayerList().getPlayers().getFirst();
			var horse = player.level().getEntitiesOfClass(net.minecraft.world.entity.animal.horse.Horse.class, player.getBoundingBox().inflate(6)).getFirst();
			System.out.println("horse: " + dev.malady.hunting.Pets.hurt(horse));
			player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(dev.malady.hunting.Pets.hurt(horse).needs().getFirst().item(), 4));
		});
		context.waitTicks(10);
		context.getInput().holdKey(options -> options.keyShift);
		context.waitTicks(3);
		context.getInput().pressMouse(1);
		context.waitTicks(3);
		context.getInput().releaseKey(options -> options.keyShift);
		context.waitTicks(22);
		context.takeScreenshot("malady-pet-hands");
		side(context, true);
		context.waitTicks(6);
		context.takeScreenshot("malady-pet-tend");
		side(context, false);
		context.waitTicks(60);
		context.takeScreenshot("malady-pet-horse-after");
		server.runCommand("kill @e[type=!player]");
		server.runCommand("clear @p");
	}

	/** A blood trail, animals that lie, a carcass that tells how it died, and dressing it. */
	private static void hunting(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("clear @p");
		server.runCommand("malady body reset @p");
		server.runCommand("time set noon");
		server.runCommand("tp @p 500.5 " + Y + " 0.5 0 15");
		context.waitTicks(30);
		String still = " {NoAI:1b,Silent:1b,Rotation:[90f,0f],PersistenceRequired:1b}";
		server.runCommand("summon cow 500.5 " + Y + " 3.5" + still.replace("NoAI:1b,", ""));
		context.waitTicks(5);
		shoot(server, "cow", 1.1, 0.3, 4);
		context.waitTicks(70);
		look(context, 500.5, Y + 6, -1, 0, 35);
		context.takeScreenshot("malady-hunt-trail-far");
		look(context, 500.5, Y + 1.8, 2, 0, 50);
		context.takeScreenshot("malady-hunt-trail-near");
		server.runCommand("kill @e[type=!player]");
		String[] mobs = {"cow", "pig", "sheep", "horse", "wolf", "fox", "chicken", "rabbit"};
		for (int i = 0; i < mobs.length; i++) {
			server.runCommand("summon " + mobs[i] + " " + (506.5 + i % 4 * 3) + " " + Y + " " + (8.5 + i / 4 * 4) + still);
			server.runCommand("summon " + mobs[i] + " " + (524.5 + i % 4 * 3) + " " + Y + " " + (8.5 + i / 4 * 4) + still);
		}
		server.runCommand("tp @p 518.5 " + Y + " 3.5 0 15");
		context.waitTicks(20);
		server.runOnServer(running -> {
			var player = running.getPlayerList().getPlayers().getFirst();
			var way = new net.minecraft.world.phys.Vec3(0, 0, 1);
			for (var body : player.level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class, player.getBoundingBox().inflate(30))) {
				boolean kills = body.getX() < 519;
				var spine = dev.malady.anatomy.Anatomy.of(body).parts().stream().filter(part -> part.part() == BodyPart.TORSO).findFirst().orElseThrow().box();
				double high = kills ? 0.55 : 0.91; // the spine, for those on the right
				var from = body.position().add(0, (spine.from().y + (spine.to().y - spine.from().y) * high) / 16 * dev.malady.anatomy.Anatomy.of(body).scale(), -4);
				var passage = dev.malady.anatomy.Anatomy.passage(body, from, way);
				float left = dev.malady.api.Health.struck(body, player, passage, from, way, 0.1f);
				body.hurtServer(player.level(), body.damageSources().generic(), kills ? 1000 : left);
			}
		});
		context.waitTicks(40);
		look(context, 511, Y + 4, 3, 0, 32);
		context.takeScreenshot("malady-hunt-dead");
		look(context, 529, Y + 4, 3, 0, 32);
		context.takeScreenshot("malady-hunt-down");
		context.runOnClient(client -> dev.malady.client.anatomy.AnatomyView.show(false));
		context.runOnClient(client -> camera = null);
		server.runCommand("tp @p 506.5 " + Y + " 6.4 0 38");
		context.runOnClient(client -> client.options.hideGui = false);
		context.waitTicks(20);
		context.takeScreenshot("malady-hunt-told");
		server.runCommand("tp @p 515.5 " + Y + " 6.4 0 38");
		context.waitTicks(20);
		context.takeScreenshot("malady-hunt-told-horse");
		String[] near = {"cow 506.5 8.5", "pig 509.5 8.5", "sheep 512.5 8.5", "horse 515.5 8.5", "wolf 506.5 12.5", "chicken 512.5 12.5"};
		for (String each : near) { // from its back and above, where the organs are seen best
			String[] it = each.split(" ");
			double x = Double.parseDouble(it[1]);
			double z = Double.parseDouble(it[2]);
			boolean small = z > 10;
			server.runCommand("tp @p " + (x + 0.2) + " " + Y + " " + (z - (small ? 1.2 : 1.9)) + " 0 " + (small ? 48 : 32));
			context.waitTicks(16);
			context.takeScreenshot("malady-organs-near-" + it[0]);
			context.runOnClient(client -> {
				client.options.hideGui = true;
				client.options.fov().set(small || it[0].equals("pig") ? 30 : 38);
			});
			context.waitTicks(3);
			context.takeScreenshot("malady-organs-close-" + it[0]);
			if (it[0].equals("cow")) {
				look(context, 506.7, Y + 1.7, 7.3, 0, 48);
				context.takeScreenshot("malady-organs-wound");
				context.runOnClient(client -> camera = null);
			}
			context.runOnClient(client -> {
				client.options.hideGui = false;
				client.options.fov().set(70);
			});
		}
		server.runCommand("tp @p 506.5 " + Y + " 6.4 0 38");
		server.runCommand("give @p malady:hunting_knife");
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(0));
		context.waitTicks(20);
		context.getInput().pressKey(options -> options.keyUse);
		moments(context, "dress", dev.malady.hearth.Work.Kind.DRESS, false, 6, 9, 12, 14);
		moments(context, "dress", dev.malady.hearth.Work.Kind.DRESS, true, 22, 28);
		context.waitTicks(50);
		context.takeScreenshot("malady-hunt-done");
		server.runCommand("kill @e[type=!player]");
	}

	private static void doors(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		server.runCommand("clear @p");
		server.runCommand("malady body reset @p");
		server.runCommand("time set noon");
		server.runCommand("tp @p 360.5 " + Y + " 6.6 0 10");
		context.waitTicks(30);
		server.runCommand("fill 356 " + Y + " 8 365 " + (Y + 2) + " 8 minecraft:stone_bricks");
		server.runCommand("fill 360 " + Y + " 8 360 " + (Y + 1) + " 8 minecraft:air");
		door(server, 360, "south", "left");
		server.runCommand("tp @p 360.5 " + Y + " 5.5 0 15");
		context.waitTicks(15);
		input.pressKey(options -> options.keyUse);
		context.waitTicks(6);
		context.takeScreenshot("malady-door-far");
		expect(!context.computeOnClient(client -> client.level.getBlockState(new net.minecraft.core.BlockPos(360, Y, 8)).getValue(net.minecraft.world.level.block.DoorBlock.OPEN)), "a door out of reach stays closed");
		for (boolean own : new boolean[] {true, false}) {
			for (String how : new String[] {"open", "close"}) {
				server.runCommand("tp @p 360.5 " + Y + " 6.9 " + (how.equals("open") ? "0 15" : "-17 15"));
				context.waitTicks(15);
				if (!own) {
					look(context, 358.3, Y + 1.7, 5.4, -48, 10);
				}
				input.pressKey(options -> options.keyUse);
				doorAt(context, how + (own ? "-own" : ""), 2, 4, 6, 8);
				context.waitTicks(12);
				boolean open = context.computeOnClient(client -> client.level.getBlockState(new net.minecraft.core.BlockPos(360, Y, 8)).getValue(net.minecraft.world.level.block.DoorBlock.OPEN));
				expect(open == how.equals("open"), "the door: " + how);
				context.takeScreenshot("malady-door-" + how + (own ? "-own" : "") + "-end");
				context.runOnClient(client -> {
					camera = null;
					client.options.hideGui = false;
				});
			}
		}
		String[][] runs = { // name, facing, hinge, x of the player, camera
				{"barge", "south", "left", "360.5", "side"}, {"barge-own", "south", "left", "360.5", ""}, {"barge-front", "south", "right", "360.7", "front"}, {"barge-edge", "south", "right", "360.72", ""},
				{"barge-edge2", "south", "left", "360.28", ""}, {"barge-pull", "north", "left", "360.4", "side"}};
		for (String[] run : runs) {
			server.runCommand("malady body reset @p");
			server.runCommand("fill 360 " + Y + " 8 360 " + (Y + 1) + " 8 minecraft:air strict");
			door(server, 360, run[1], run[2]);
			server.runCommand("tp @p " + run[3] + " " + Y + " 1.5 0 5");
			if (run[4].equals("side")) {
				look(context, 358.6, Y + 1.5, 10.3, -139, 6);
			} else if (run[4].equals("front")) {
				look(context, 361.0, Y + 1.4, 11.0, 168, 4);
			}
			context.waitTicks(12);
			input.holdKey(options -> options.keyUp);
			input.holdKey(options -> options.keySprint);
			doorAt(context, run[0], 1, 3, 5, 7, 10);
			context.waitFor(client -> client.player.getZ() > 10.5, 30);
			expect(context.computeOnClient(client -> client.player.isSprinting()), "runs on after " + run[0]);
			input.releaseKey(options -> options.keySprint);
			input.releaseKey(options -> options.keyUp);
			context.runOnClient(client -> {
				camera = null;
				client.options.hideGui = false;
			});
			context.waitTicks(5);
		}
		// Two leaves, seen by one who walks: they stay closed
		server.runCommand("fill 361 " + Y + " 8 361 " + (Y + 1) + " 8 minecraft:air strict");
		server.runCommand("fill 360 " + Y + " 8 360 " + (Y + 1) + " 8 minecraft:air strict");
		door(server, 360, "south", "right");
		door(server, 361, "south", "left");
		server.runCommand("tp @p 361.0 " + Y + " 5.5 0 5");
		context.waitTicks(12);
		input.holdKey(options -> options.keyUp);
		context.waitTicks(25);
		isAt(context, "walks against it", at -> at.z < 7.8);
		input.releaseKey(options -> options.keyUp);
		server.runCommand("tp @p 361.0 " + Y + " 1.5 0 5");
		context.waitTicks(12);
		input.holdKey(options -> options.keyUp);
		input.holdKey(options -> options.keySprint);
		doorAt(context, "double", 2, 5, 9);
		context.waitFor(client -> client.player.getZ() > 10.5, 30);
		input.releaseKey(options -> options.keySprint);
		input.releaseKey(options -> options.keyUp);
		// A jump out of a sprint
		server.runCommand("malady body reset @p");
		server.runCommand("tp @p 360.5 " + Y + " 12.5 0 5");
		context.waitTicks(12);
		input.holdKey(options -> options.keyUp);
		input.holdKey(options -> options.keySprint);
		context.waitTicks(10);
		float before = context.computeOnClient(client -> Bodies.get(client.player).get(BodyStat.STAMINA));
		input.holdKeyFor(options -> options.keyJump, 2);
		context.waitTicks(8);
		float after = context.computeOnClient(client -> Bodies.get(client.player).get(BodyStat.STAMINA));
		input.releaseKey(options -> options.keySprint);
		input.releaseKey(options -> options.keyUp);
		expect(before - after > 34 && before - after < 45, "a jump takes " + before + " to " + after);
		// And over a fence, which is no jump
		server.runCommand("fill 356 " + Y + " 8 365 " + (Y + 2) + " 8 minecraft:air");
		server.runCommand("fill 359 " + Y + " 8 362 " + Y + " 8 minecraft:oak_fence");
		server.runCommand("malady body reset @p");
		server.runCommand("tp @p 360.5 " + Y + " 1.5 0 5");
		look(context, 357.6, Y + 1.6, 6.6, -70, 10);
		context.waitTicks(12);
		input.holdKey(options -> options.keyUp);
		input.holdKey(options -> options.keySprint);
		context.waitFor(client -> client.player.getZ() > 5.9, 100);
		before = context.computeOnClient(client -> Bodies.get(client.player).get(BodyStat.STAMINA));
		input.holdKey(options -> options.keyJump);
		overAt(context, "vault-sprint", 1, 3, 5, 7, 9, 11);
		input.releaseKey(options -> options.keyJump);
		context.waitTicks(8);
		after = context.computeOnClient(client -> Bodies.get(client.player).get(BodyStat.STAMINA));
		expect(before - after < 20, "vaulting takes " + before + " to " + after);
		isAt(context, "over the fence", at -> at.z > 9.2 && at.y < Y + 0.1);
		input.releaseKey(options -> options.keySprint);
		input.releaseKey(options -> options.keyUp);
		context.runOnClient(client -> {
			camera = null;
			client.options.hideGui = false;
		});
		server.runCommand("fill 359 " + Y + " 8 362 " + Y + " 8 minecraft:air");
		server.runCommand("malady body reset @p");
	}

	/** Plants, the mortar at work, and the remedies. */
	private static void herbs(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		server.runCommand("clear @p");
		server.runCommand("malady body reset @p");
		server.runCommand("time set noon");
		server.runCommand("tp @p 340.5 " + Y + " 0.6 0 52");
		context.waitTicks(30);
		String[] plants = {"feverfew", "yarrow", "calendula", "thyme"};
		for (int i = 0; i < 4; i++) {
			server.runCommand("setblock " + (337 + 2 * i) + " " + Y + " 8 malady:" + plants[i]);
			server.runCommand("setblock " + (337 + 2 * i) + " " + Y + " 6 malady:potted_" + plants[i]);
			server.runCommand("setblock " + (338 + 2 * i) + " " + Y + " 8 minecraft:" + new String[] {"poppy", "oxeye_daisy", "cornflower", "allium"}[i]);
		}
		look(context, 340.5, Y + 1.2, 3.8, 0, 12);
		context.takeScreenshot("malady-herbs-plants");
		context.runOnClient(client -> {
			camera = null;
			client.options.hideGui = false;
		});
		for (int i = 0; i < 4; i++) {
			server.runCommand("place feature malady:" + plants[i] + " " + (330 + 7 * i) + " " + Y + " 22");
		}
		look(context, 340.5, Y + 5, 10, 0, 22);
		context.takeScreenshot("malady-herbs-wild");
		context.runOnClient(client -> {
			camera = null;
			client.options.hideGui = false;
		});
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(0));
		server.runCommand("item replace entity @p hotbar.0 with malady:mortar");
		context.waitTicks(10);
		context.takeScreenshot("malady-mortar-held");
		server.runCommand("setblock 340 " + Y + " 1 minecraft:air");
		server.runCommand("setblock 340 " + Y + " 1 malady:mortar");
		server.runCommand("tp @p 340.5 " + Y + " 0.3 0 45");
		server.runCommand("item replace entity @p hotbar.0 with malady:feverfew 3");
		context.waitTicks(15);
		input.holdKey(options -> options.keyUse);
		moments(context, "put", dev.malady.hearth.Work.Kind.PUT, false, 4, 7, 10);
		moments(context, "put", dev.malady.hearth.Work.Kind.PUT, true, 4, 8);
		input.releaseKey(options -> options.keyUse);
		context.waitTicks(20);
		if (!context.computeOnClient(client -> client.player.getMainHandItem().isEmpty())) {
			input.holdKeyFor(options -> options.keyUse, 2);
			context.waitTicks(20);
		}
		context.takeScreenshot("malady-mortar-full");
		input.holdKeyFor(options -> options.keyUse, 2);
		moments(context, "grind", dev.malady.hearth.Work.Kind.GRIND, false, 6, 14, 18, 40, 46, 52, 58);
		context.waitTicks(40);
		context.takeScreenshot("malady-mortar-ground");
		input.holdKeyFor(options -> options.keyUse, 2);
		moments(context, "scoop", dev.malady.hearth.Work.Kind.SCOOP, false, 8, 13);
		context.waitTicks(15);
		expect(context.computeOnClient(client -> client.player.getMainHandItem().is(dev.malady.herbs.Herbs.FEVERFEW_PASTE)), "holds the paste");
		// Once more from the side, and then from a table
		for (String where : new String[] {"", "-table"}) {
			int y = Y;
			if (!where.isEmpty()) {
				server.runCommand("setblock 340 " + Y + " 1 minecraft:oak_planks");
				server.runCommand("setblock 340 " + (y = Y + 1) + " 1 malady:mortar");
			}
			server.runCommand("item replace entity @p hotbar.0 with minecraft:air");
			server.runCommand("data merge block 340 " + y + " 1 {herb:\"calendula\",count:3,ground:0}");
			server.runCommand("tp @p 340.5 " + Y + " -0.4 0 " + (where.isEmpty() ? 40 : 12));
			context.waitTicks(15);
			input.holdKeyFor(options -> options.keyUse, 2);
			moments(context, "grind" + where, dev.malady.hearth.Work.Kind.GRIND, true, 5, 14, 18, 42, 48, 53);
			moments(context, "grind" + where, dev.malady.hearth.Work.Kind.GRIND, false, 64);
			context.waitTicks(30);
		}
		server.runCommand("fill 340 " + Y + " 1 340 " + (Y + 1) + " 1 minecraft:air");
		server.runCommand("tp @p 340.5 " + Y + " 0.5 0 5");
		for (String item : new String[] {"feverfew_paste", "thyme_paste", "yarrow_poultice", "calendula_salve"}) {
			server.runCommand("item replace entity @p hotbar.0 with malady:" + item);
			context.waitTicks(12);
			hold(context, item);
		}
		server.runCommand("item replace entity @p hotbar.0 with malady:feverfew_paste 2");
		context.waitTicks(15);
		input.holdKey(options -> options.keyUse);
		for (int i = 0; i < 8; i++) {
			side(context, i % 2 == 1);
			context.waitTicks(3);
			context.takeScreenshot("malady-eat-" + i);
		}
		input.releaseKey(options -> options.keyUse);
		side(context, false);
		context.runOnClient(client -> client.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player)));
		for (int i = 0; i < 9; i++) {
			server.runCommand("item replace entity @p inventory." + i + " with malady:" + new String[] {"mortar", "feverfew", "thyme", "yarrow", "calendula", "feverfew_paste", "thyme_paste", "yarrow_poultice", "calendula_salve"}[i]);
		}
		context.waitTicks(8);
		context.takeScreenshot("malady-herbs-inventory");
		context.runOnClient(client -> client.setScreen(null));
		server.runCommand("malady body reset @p");
		server.runCommand("malady injure @p laceration left_arm 60");
		server.runCommand("malady injure @p burn torso 50");
		server.runCommand("malady body set @p pain_relief 100"); // no shaking hands
		context.waitTicks(10);
		treat(context, BodyPart.LEFT_ARM, Treatment.POULTICE, "poultice", false);
		treat(context, BodyPart.TORSO, Treatment.HERB_SALVE, "herb-salve", false);
		context.runOnClient(client -> client.setScreen(null));
		server.runCommand("malady body reset @p");
		server.runCommand("clear @p");
	}

	/** The steps of every pace, from the side and from ahead. */
	private static void gaits(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		server.runCommand("clear @p");
		server.runCommand("tp @p 300.5 " + Y + " 0.5 0 12"); // loads the place
		context.waitTicks(30);
		server.runCommand("fill 296 " + Y + " 0 305 " + (Y + 4) + " 16 minecraft:air");
		server.runCommand("time set noon");
		float before = 0;
		for (String how : new String[] {"back", "walk", "jog", "sprint"}) {
			boolean back = how.equals("back");
			server.runCommand("malady body reset @p");
			server.runCommand("tp @p 300.5 " + Y + (back ? " 14.5 0 12" : " 0.5 0 12"));
			context.waitTicks(15);
			input.holdKey(options -> back ? options.keyDown : options.keyUp);
			if (how.equals("sprint")) {
				input.holdKey(options -> options.keySprint);
			} else if (how.equals("jog")) {
				input.holdKey(options -> dev.malady.client.agility.Keys.JOG);
			}
			context.waitTicks(16);
			int began = context.computeOnClient(client -> client.player.tickCount);
			float from = context.computeOnClient(client -> dev.malady.client.agility.Running.of(client.player, 1).phase());
			for (int i = 0; i < 8; i++) {
				double z = context.computeOnClient(client -> client.player.getZ());
				look(context, 298.3, Y + 1.0, z + 0.4, -90, 0);
				context.takeScreenshot("malady-run-" + how + "-" + i);
			}
			float steps = context.computeOnClient(client -> dev.malady.client.agility.Running.of(client.player, 1).phase()) - from;
			steps /= context.computeOnClient(client -> client.player.tickCount) - began;
			System.out.println("STEPS " + how + ": " + steps * 20 / net.minecraft.util.Mth.TWO_PI + " a second");
			expect(back ? steps < 0 : steps > before, how + " has quicker steps than the pace before, not " + steps);
			before = Math.max(0, steps);
			double z = context.computeOnClient(client -> client.player.getZ());
			look(context, 300.5, Y + 1.2, z + 2.9, 180, 4);
			context.takeScreenshot("malady-run-" + how + "-front");
			input.releaseKey(options -> options.keyDown);
			input.releaseKey(options -> options.keyUp);
			input.releaseKey(options -> options.keySprint);
			input.releaseKey(options -> dev.malady.client.agility.Keys.JOG);
			context.runOnClient(client -> {
				camera = null;
				client.options.hideGui = false;
			});
			context.waitTicks(10);
		}
	}

	/** Jogging, sprinting, and sliding out of both; through a gap, and to an edge. */
	private static void running(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		server.runCommand("clear @p");
		server.runCommand("fill 296 " + Y + " 0 305 " + (Y + 4) + " 16 minecraft:air"); // what the scene before has left
		server.runCommand("time set noon");
		paces(context, server);
		for (String how : new String[] {"jog", "sprint", "sprint-own"}) {
			boolean fast = !how.equals("jog");
			boolean own = how.endsWith("own");
			server.runCommand("malady body reset @p");
			server.runCommand("tp @p 300.5 " + Y + " 0.5 0 12");
			context.waitTicks(15);
			input.holdKey(options -> options.keyUp);
			input.holdKey(options -> fast ? options.keySprint : dev.malady.client.agility.Keys.JOG);
			context.waitTicks(24);
			double from = context.computeOnClient(client -> client.player.getZ());
			if (!own) {
				look(context, 297.5, Y + 1.3, from + (fast ? 2.6 : 1.4), -90, 12);
			}
			input.holdKey(options -> options.keyShift);
			context.waitFor(MaladyPictures::slides, 10);
			for (int i = 0; i < 6; i++) {
				context.takeScreenshot("malady-slide-" + how + "-" + i);
				context.waitTicks(fast ? 3 : 2);
			}
			context.waitFor(client -> !slides(client), 40);
			input.releaseKey(options -> options.keyUp);
			input.releaseKey(options -> options.keyShift);
			input.releaseKey(options -> options.keySprint);
			input.releaseKey(options -> dev.malady.client.agility.Keys.JOG);
			context.takeScreenshot("malady-slide-" + how + "-end");
			isAt(context, "slid from " + from, at -> at.z - from > (fast ? 3.8 : 1.8) && at.z - from < (fast ? 7 : 4));
			context.runOnClient(client -> {
				camera = null;
				client.options.hideGui = false;
			});
			context.waitTicks(10);
		}
		for (String how : new String[] {"stand", "walk", "jog", "sprint", "own-jog", "own-sprint"}) {
			boolean own = how.startsWith("own");
			server.runCommand("malady body reset @p");
			server.runCommand("tp @p 300.5 " + Y + " 0.5 0 8");
			context.waitTicks(15);
			if (!how.equals("stand")) {
				input.holdKey(options -> options.keyUp);
			}
			if (how.endsWith("sprint")) {
				input.holdKey(options -> options.keySprint);
			} else if (how.endsWith("jog")) {
				input.holdKey(options -> dev.malady.client.agility.Keys.JOG);
			}
			context.waitTicks(20);
			input.holdKeyFor(options -> options.keyJump, 2);
			for (int i = 0; i < 7; i++) {
				if (!own) {
					double z = context.computeOnClient(client -> client.player.getZ());
					look(context, 297.6, Y + 1.5, z + 0.3, -90, 4);
				}
				context.takeScreenshot("malady-jump-" + how + "-" + i);
				context.waitTicks(2);
			}
			input.releaseKey(options -> options.keySprint);
			input.releaseKey(options -> dev.malady.client.agility.Keys.JOG);
			input.releaseKey(options -> options.keyUp);
			context.runOnClient(client -> {
				camera = null;
				client.options.hideGui = false;
			});
		}
		// One's own hands, empty and with a tool; the hotbar goes away and comes back
		for (String how : new String[] {"walk", "jog", "sprint", "tool-jog", "tool-sprint"}) {
			server.runCommand("malady body reset @p");
			server.runCommand("item replace entity @p hotbar.0 with minecraft:" + (how.startsWith("tool") ? "iron_pickaxe" : "air"));
			server.runCommand("tp @p 300.5 " + Y + " 0.5 0 5");
			context.waitTicks(20);
			context.takeScreenshot("malady-hands-" + how + "-still");
			input.holdKey(options -> options.keyUp);
			if (how.endsWith("sprint")) {
				input.holdKey(options -> options.keySprint);
			} else if (how.endsWith("jog")) {
				input.holdKey(options -> dev.malady.client.agility.Keys.JOG);
			}
			context.waitTicks(20);
			for (int i = 0; i < 6; i++) {
				context.waitTicks(1);
				context.takeScreenshot("malady-hands-" + how + "-" + i);
			}
			input.releaseKey(options -> options.keySprint);
			input.releaseKey(options -> dev.malady.client.agility.Keys.JOG);
			input.releaseKey(options -> options.keyUp);
		}
		context.waitFor(client -> dev.malady.client.hud.QuietHotbar.hidden(), 120);
		context.takeScreenshot("malady-hotbar-hidden");
		input.pressKey(options -> options.keyHotbarSlots[3]);
		context.waitTicks(6);
		if (context.computeOnClient(client -> dev.malady.client.hud.QuietHotbar.hidden())) {
			throw new AssertionError("the hotbar comes back");
		}
		context.takeScreenshot("malady-hotbar-back");
		context.waitTicks(20);
		input.pressKey(options -> options.keyAttack);
		for (int i = 0; i < 10; i++) {
			context.waitTicks(1);
			context.takeScreenshot("malady-hands-blow-" + i);
		}
		input.pressKey(options -> options.keyHotbarSlots[0]);
		server.runCommand("clear @p");
		// Under a block, and not over an edge
		server.runCommand("malady body reset @p");
		server.runCommand("fill 299 " + (Y + 1) + " 9 301 " + (Y + 2) + " 9 minecraft:stone_bricks");
		server.runCommand("tp @p 300.5 " + Y + " 0.5 0 5");
		context.waitTicks(15);
		input.holdKey(options -> options.keyUp);
		input.holdKey(options -> options.keySprint);
		context.waitFor(client -> client.player.getZ() > 6.4, 100);
		input.holdKeyFor(options -> options.keyShift, 2); // only for a moment
		context.waitFor(client -> client.player.getZ() > 8.6, 30);
		context.takeScreenshot("malady-slide-under");
		context.waitFor(client -> client.player.getZ() > 10.4 && client.player.getPose() == net.minecraft.world.entity.Pose.STANDING, 40);
		input.releaseKey(options -> options.keyUp);
		input.releaseKey(options -> options.keySprint);
		server.runCommand("fill 299 " + (Y + 1) + " 9 301 " + (Y + 2) + " 9 minecraft:air");
		server.runCommand("fill 299 " + Y + " 0 301 " + (Y + 3) + " 8 minecraft:stone_bricks");
		server.runCommand("tp @p 300.5 " + (Y + 4) + " 0.5 0 5");
		context.waitTicks(15);
		input.holdKey(options -> options.keyUp);
		input.holdKey(options -> options.keySprint);
		context.waitFor(client -> client.player.getZ() > 6.4, 100);
		input.holdKeyFor(options -> options.keyShift, 2);
		context.waitFor(MaladyPictures::slides, 10);
		input.releaseKey(options -> options.keyUp);
		input.releaseKey(options -> options.keySprint);
		context.waitTicks(40);
		isAt(context, "stops at the edge", at -> at.y > Y + 3.9);
		server.runCommand("tp @p 300.5 " + Y + " -3.5 0 5");
		server.runCommand("fill 299 " + Y + " 0 301 " + (Y + 3) + " 8 minecraft:air");
	}

	/** Ahead alone is a walk, with Shift a jog, with Ctrl a sprint, and letting go is a walk again; sneaking is on another key. */
	private static void paces(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		var jog = dev.malady.client.agility.Keys.JOG;
		context.runOnClient(client -> {
			var options = client.options;
			expect(options.keyShift.getDefaultKey().getValue() == com.mojang.blaze3d.platform.InputConstants.KEY_C, "sneaking is on C");
			var own = options.keyShift.getDefaultKey();
			options.keyShift.setKey(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT)); // as saved by who played before
			options.keySaveHotbarActivator.setKey(own);
			dev.malady.client.agility.Keys.makeRoom(options);
			expect(options.keyShift.isDefault() && options.keySaveHotbarActivator.isDefault() && !options.keySaveHotbarActivator.same(options.keyShift), "old keys make room");
			var mouse = com.mojang.blaze3d.platform.InputConstants.Type.MOUSE.getOrCreate(4);
			options.keyShift.setKey(mouse);
			dev.malady.client.agility.Keys.makeRoom(options);
			expect(options.keyShift.same(options.keyShift) && !options.keyShift.isDefault(), "chosen keys stay");
			options.keyShift.setKey(own);
			net.minecraft.client.KeyMapping.resetMapping();
		});
		server.runCommand("malady body reset @p");
		server.runCommand("tp @p 300.5 " + Y + " 0.5 0 12");
		context.waitTicks(15);
		input.holdKey(options -> options.keyUp);
		pace(context, "walk", 4.317);
		context.takeScreenshot("malady-pace-walk");
		input.holdKey(options -> jog);
		pace(context, "jog", 5.612);
		input.holdKey(options -> options.keySprint);
		pace(context, "sprint", 7.015);
		input.releaseKey(options -> options.keySprint);
		pace(context, "jog again", 5.612);
		input.releaseKey(options -> jog);
		pace(context, "walk again", 4.317);
		input.holdKey(options -> options.keyShift);
		context.waitTicks(4);
		expect(context.computeOnClient(client -> client.player.isCrouching() && !slides(client)), "sneaks out of a walk");
		input.releaseKey(options -> options.keyShift);
		input.releaseKey(options -> options.keyUp);
		context.waitTicks(5);
	}

	private static void pace(ClientGameTestContext context, String how, double wanted) {
		context.waitTicks(14);
		double from = context.computeOnClient(client -> client.player.getZ());
		context.waitTicks(10);
		double speed = (context.computeOnClient(client -> client.player.getZ()) - from) * 2;
		System.out.println("PACE " + how + ": " + speed);
		expect(Math.abs(speed - wanted) < 0.15, how + " at " + speed + " blocks a second");
	}

	private static void expect(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError(what);
		}
	}

	private static dev.malady.client.agility.Hanging.Pose hangs(net.minecraft.client.Minecraft client) {
		return dev.malady.client.agility.Hanging.of(client.player, 1);
	}

	/** Jumps at a wall of three blocks, holds on, goes to both sides, and up, down or off. */
	private static void hanging(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		server.runCommand("fill 296 " + Y + " 6 305 " + (Y + 1) + " 9 minecraft:air");
		server.runCommand("fill 299 " + Y + " 6 302 " + (Y + 2) + " 9 minecraft:stone_bricks");
		for (String how : new String[] {"up", "off", "drop", "own-up", "own-off"}) {
			boolean own = how.startsWith("own");
			server.runCommand("malady body reset @p");
			server.runCommand("tp @p 300.5 " + Y + " 5.0 0 " + (own ? -20 : 0));
			if (!own) {
				look(context, 296.6, Y + 2.4, 3.6, -62, 8);
			}
			context.waitTicks(10);
			input.holdKey(options -> options.keyUp);
			input.holdKey(options -> options.keyJump);
			context.waitTicks(3);
			input.pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_RETURN);
			context.waitFor(client -> hangs(client) != null, 40);
			for (int i = 0; i < 4; i++) {
				context.waitTicks(2);
				context.takeScreenshot("malady-hang-" + how + "-catch-" + i);
			}
			context.waitTicks(15); // both keys are still down, and nothing happens
			isAt(context, "hangs", at -> Math.abs(at.y - Y - 3 + dev.malady.agility.Hang.LENGTH) < 0.05);
			input.releaseKey(options -> options.keyUp);
			input.releaseKey(options -> options.keyJump);
			context.takeScreenshot("malady-hang-" + how + "-still");
			boolean left = how.endsWith("up");
			if (left) {
				input.holdKey(options -> options.keyLeft);
			} else {
				input.holdKey(options -> options.keyRight);
			}
			for (int i = 0; i < 4; i++) {
				context.waitTicks(3);
				context.takeScreenshot("malady-hang-" + how + "-along-" + i);
			}
			context.waitTicks(40);
			input.releaseKey(options -> options.keyLeft);
			input.releaseKey(options -> options.keyRight);
			isAt(context, "at the end of the edge", at -> left ? at.x > 302.4 && at.x < 303 : at.x < 299.6 && at.x > 299); // left of who looks south is east
			context.waitTicks(3);
			if (left) {
				input.holdKey(options -> options.keyUp);
				overAt(context, "hang-" + how, 1, 4, 8, 12, 16, 19);
				context.waitTicks(8);
				input.releaseKey(options -> options.keyUp);
				isAt(context, "up", at -> at.y > Y + 2.95 && at.z > 6);
			} else if (how.equals("drop")) {
				input.holdKey(options -> options.keyDown);
				context.waitTicks(20);
				input.releaseKey(options -> options.keyDown);
				isAt(context, "down", at -> at.y < Y + 0.05);
			} else {
				input.holdKey(options -> options.keyJump);
				for (int i = 0; i < 6; i++) {
					context.waitTicks(2);
					context.takeScreenshot("malady-hang-" + how + "-leap-" + i);
				}
				input.releaseKey(options -> options.keyJump);
				context.waitTicks(20);
				isAt(context, "away from the wall", at -> at.y < Y + 0.05 && at.z < 4.6);
				float yaw = context.computeOnClient(client -> Math.abs(net.minecraft.util.Mth.wrapDegrees(client.player.getYRot())));
				if (yaw < 175) {
					throw new AssertionError("turned around: " + yaw);
				}
			}
			context.runOnClient(client -> {
				camera = null;
				client.options.hideGui = false;
			});
		}
		server.runCommand("fill 299 " + Y + " 6 302 " + (Y + 2) + " 9 minecraft:air");
	}

	/** With the real keys: over a fence and a block, up a wall, and on the floor through a hole. */
	private static void agility(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		server.runCommand("clear @p");
		server.runCommand("malady body reset @p");
		server.runCommand("time set noon");
		server.runCommand("tp @p 300.5 " + Y + " 0.5 0 15");
		context.waitTicks(30);
		for (String row : new String[] {"oak_fence", "stone_bricks"}) {
			server.runCommand("fill 296 " + Y + " 6 305 " + Y + " 6 minecraft:air");
			server.runCommand("fill 299 " + Y + " 6 302 " + Y + " 6 minecraft:" + row);
			for (boolean own : new boolean[] {false, true}) {
				server.runCommand("malady body reset @p");
				server.runCommand("tp @p 300.5 " + Y + " 0.5 0 " + (own ? 25 : 10));
				if (!own) {
					look(context, 298.0, Y + 1.5, 5.9, -82, 8);
				}
				context.waitTicks(10);
				input.holdKey(options -> options.keyUp);
				input.holdKey(options -> options.keySprint);
				context.waitFor(client -> client.player.getZ() > 4.5, 100);
				input.holdKey(options -> options.keyJump);
				overAt(context, "vault-" + row + (own ? "-own" : ""), 2, 4, 6, 8, 10, 11, 12, 13, 14, 15, 16);
				input.releaseKey(options -> options.keyJump);
				context.waitTicks(8);
				input.releaseKey(options -> options.keySprint);
				input.releaseKey(options -> options.keyUp);
				context.waitTicks(6);
				isAt(context, "over the " + row, at -> at.z > 7.2 && at.y < Y + 0.1);
				context.runOnClient(client -> {
					camera = null;
					client.options.hideGui = false;
				});
			}
		}
		server.runCommand("fill 296 " + Y + " 6 305 " + (Y + 1) + " 9 minecraft:stone_bricks");
		for (boolean own : new boolean[] {false, true}) {
			server.runCommand("malady body reset @p");
			server.runCommand("tp @p 300.5 " + Y + " 5.3 0 " + (own ? -10 : 0));
			if (!own) {
				server.runCommand("fill 296 " + Y + " 6 299 " + (Y + 1) + " 9 minecraft:air");
				look(context, 297.2, Y + 1.7, 5.0, -78, 0);
			}
			context.waitTicks(10);
			input.holdKey(options -> options.keyUp);
			input.holdKey(options -> options.keyJump);
			overAt(context, "climb" + (own ? "-own" : ""), 2, 4, 7, 10, 13, 16, 18, 20);
			context.waitTicks(6);
			input.releaseKey(options -> options.keyUp);
			context.waitTicks(4);
			isAt(context, "on the wall", at -> at.z > 5.9 && Math.abs(at.y - Y - 2) < 0.05); // and no jump, though the key is still down
			input.releaseKey(options -> options.keyJump);
			context.runOnClient(client -> {
				camera = null;
				client.options.hideGui = false;
			});
		}
		hanging(context, server);
		// On the floor, first beside a wall with a hole, then through it
		server.runCommand("fill 296 " + Y + " 6 305 " + (Y + 1) + " 9 minecraft:air");
		server.runCommand("fill 299 " + (Y + 1) + " 8 301 " + (Y + 1) + " 9 minecraft:stone_bricks");
		server.runCommand("item replace entity @p hotbar.0 with minecraft:torch");
		for (boolean own : new boolean[] {false, true}) {
			server.runCommand("tp @p 300.5 " + Y + " 3.5 0 " + (own ? 12 : 0));
			context.waitTicks(10);
			if (!own) {
				look(context, 298.2, Y + 1.1, 4.0, -90, 22);
			}
			input.pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_Z);
			for (int i = 0; i < 3; i++) {
				context.waitTicks(3);
				context.takeScreenshot("malady-crawl-down" + (own ? "-own-" : "-") + i);
			}
			context.waitTicks(15);
			context.takeScreenshot("malady-crawl-still" + (own ? "-own" : ""));
			input.holdKey(options -> options.keyUp);
			context.waitTicks(4);
			for (int i = 0; i < 6; i++) {
				context.waitTicks(2);
				context.takeScreenshot("malady-crawl-go" + (own ? "-own-" : "-") + i);
			}
			if (!own) {
				look(context, 300.5, Y + 0.7, 8.6, 180, 8);
				context.takeScreenshot("malady-crawl-front");
				look(context, 299.0, Y + 2.2, 3.4, -50, 48);
				context.takeScreenshot("malady-crawl-above");
			}
			context.waitTicks(60);
			context.waitFor(client -> client.player.getZ() > 8.9, 200);
			context.takeScreenshot("malady-crawl-hole" + (own ? "-own" : ""));
			input.pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_Z); // there is no room yet
			context.waitTicks(3);
			isAt(context, "still low", at -> true);
			context.waitFor(client -> client.player.getZ() > 10.6, 200);
			input.releaseKey(options -> options.keyUp);
			context.waitTicks(15);
			if (context.computeOnClient(client -> client.player.getPose() != net.minecraft.world.entity.Pose.STANDING)) {
				throw new AssertionError("gets up behind it");
			}
			context.runOnClient(client -> {
				camera = null;
				client.options.hideGui = false;
			});
		}
		server.runCommand("clear @p");
	}

	/** Buckets over campfires, vessels in the hand and at the mouth, and lying on the fire. */
	private static void water(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("malady body reset @p");
		server.runCommand("clear @p");
		server.runCommand("time set 6000");
		server.runCommand("tp @p 200.5 " + Y + " 0.5 0 25");
		context.waitTicks(20);
		String[] states = {"water=3,heat=0", "water=2,heat=3", "water=3,heat=4"};
		for (int i = 0; i < states.length; i++) {
			server.runCommand("setblock " + (197 + 3 * i) + " " + Y + " 4 minecraft:campfire");
			server.runCommand("setblock " + (197 + 3 * i) + " " + (Y + 1) + " 4 malady:hanging_bucket[axis=x," + states[i] + "]");
		}
		server.runCommand("setblock 200 " + Y + " 2 minecraft:campfire[facing=south]");
		String[] things = {"canteen[malady:water={drinks:6,clean:false}]", "waterskin[malady:water={drinks:3,clean:false}]", "clean_water_bucket", "water_filter", "canteen[malady:water={drinks:4,clean:true}]", "waterskin"};
		for (int i = 0; i < things.length; i++) {
			server.runCommand("item replace entity @p hotbar." + i + " with malady:" + things[i]);
		}
		context.waitTicks(60);
		context.takeScreenshot("malady-water-fires");
		look(context, 200.5, Y + 2.6, 1.6, 0, 30);
		context.takeScreenshot("malady-water-bucket");
		look(context, 201.9, Y + 1.9, 2.4, 40, 10);
		context.takeScreenshot("malady-water-bucket-side");
		context.runOnClient(client -> {
			camera = null;
			client.options.hideGui = false;
		});
		server.runCommand("tp @p 200.5 " + Y + " 0.5 0 40"); // the canteen on the fire before it
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(10);
		context.takeScreenshot("malady-water-canteen-fire");
		server.runCommand("item replace entity @p hotbar.0 with malady:canteen[malady:water={drinks:6,clean:true}]");
		server.runCommand("tp @p 200.5 " + Y + " 12.5 0 0");
		context.waitTicks(10);
		for (int i = 0; i < 4; i++) {
			int now = i;
			context.runOnClient(client -> client.player.getInventory().setSelectedSlot(now));
			context.waitTicks(12);
			hold(context, "water-" + now);
			context.runOnClient(client -> client.options.hideGui = false);
		}
		for (int i = 0; i < 3; i++) {
			int now = i;
			context.runOnClient(client -> client.player.getInventory().setSelectedSlot(now));
			server.runCommand("damage @p 0");
			server.runCommand("malady body set @p hydration 30");
			context.waitTicks(12);
			context.getInput().holdKey(options -> options.keyUse);
			context.waitTicks(16);
			hold(context, "water-drink-" + now);
			context.getInput().releaseKey(options -> options.keyUse);
			context.waitTicks(4);
		}
		context.runOnClient(client -> {
			camera = null;
			client.options.hideGui = false;
		});
		context.setScreen(() -> new net.minecraft.client.gui.screens.inventory.InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
		context.waitTicks(5);
		double[] at = context.computeOnClient(client -> new double[] {((client.screen.width - 176) / 2 + 16) * (double) client.getWindow().getGuiScale(), ((client.screen.height - 166) / 2 + 150) * (double) client.getWindow().getGuiScale()});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(3);
		context.takeScreenshot("malady-water-inventory");
		context.setScreen(() -> null);
		server.runCommand("clear @p");
		context.waitTicks(3);
	}

	/** Malady's game rules where a world is made, and the illness of another mod: its icon on the screen and on the body screen. */
	private static void rules(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("malady body reset @p");
		context.setScreen(() -> new net.minecraft.client.gui.screens.worldselection.EditGameRulesScreen(
				new net.minecraft.world.level.GameRules(net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS), rules -> { }));
		context.waitTicks(3);
		context.runOnClient(client -> {
			var list = (net.minecraft.client.gui.components.AbstractSelectionList<?>) client.screen.children().stream()
					.filter(child -> child instanceof net.minecraft.client.gui.components.AbstractSelectionList<?>).findFirst().orElseThrow();
			list.setScrollAmount(list.maxScrollAmount());
		});
		context.waitTicks(3);
		context.takeScreenshot("malady-rules");
		context.setScreen(() -> null);
		server.runOnServer(s -> s.getPlayerList().getPlayers().getFirst().setAttached(TestIllness.FLU, 2.4f));
		context.waitTicks(30);
		context.takeScreenshot("malady-rules-flu");
		context.setScreen(() -> new dev.malady.client.screen.BodyScreen(net.minecraft.client.Minecraft.getInstance().player));
		context.waitTicks(5);
		context.takeScreenshot("malady-rules-flu-body");
		context.setScreen(() -> null);
		server.runOnServer(s -> s.getPlayerList().getPlayers().getFirst().removeAttached(TestIllness.FLU));
		server.runCommand("malady body reset @p");
		context.waitTicks(5);
	}

	/** The watch close up: opened with its key, its pages turned with keys, wheel and clicks; then without energy. */
	private static void watch(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("malady body reset @p");
		server.runCommand("clear @p");
		server.runCommand("time set 2400");
		server.runCommand("tp @p 170.5 " + Y + " 0.5 0 0");
		String[] stats = {"hydration 42", "nutrition 71", "fatigue 35", "stamina 88", "protein 64", "vitamins 8", "carbohydrates 22"};
		for (String stat : stats) {
			server.runCommand("malady body set @p " + stat);
		}
		context.waitTicks(20);
		context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_J);
		context.waitTicks(3);
		context.runOnClient(client -> {
			if (client.screen != null) {
				throw new AssertionError("a screen without a watch: " + client.screen);
			}
		});
		ItemStack used = new ItemStack(MaladyItems.SMART_WATCH);
		used.set(SmartWatch.CHARGE, 60_000L);
		wear(server, WearSlots.LEFT_WRIST, used);
		context.waitTicks(5);
		context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_J);
		context.waitTicks(8);
		context.takeScreenshot("malady-watch-home");
		for (WatchScreen.Page page : WatchScreen.Page.values()) {
			if (page == WatchScreen.Page.HOME) {
				continue;
			}
			if (page == WatchScreen.Page.INJURIES) {
				context.takeScreenshot("malady-watch-no-injuries");
				server.runCommand("malady injure @p laceration left_arm 45");
				server.runCommand("malady injure @p broken_bone right_leg 60");
				server.runCommand("malady injure @p scratch head 20");
				context.waitTicks(5);
			}
			if (page.ordinal() % 2 == 0) {
				context.getInput().scroll(-1);
			} else {
				context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT);
			}
			context.waitTicks(10);
			page(context, page);
			context.takeScreenshot("malady-watch-" + page.name().toLowerCase(java.util.Locale.ROOT));
		}
		context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		context.waitTicks(8);
		page(context, WatchScreen.Page.HOME);
		double[] tile = context.computeOnClient(client -> new double[] {(client.screen.width / 2 - 64 + 6 + 24 + 10) * (double) client.getWindow().getGuiScale(), (client.screen.height / 2 - 78 + 118) * (double) client.getWindow().getGuiScale()});
		context.getInput().setCursorPos(tile[0], tile[1]);
		context.getInput().pressMouse(0);
		context.waitTicks(8);
		page(context, WatchScreen.Page.FOOD);
		ItemStack empty = used.copy();
		empty.set(SmartWatch.CHARGE, 0L);
		wear(server, WearSlots.LEFT_WRIST, empty);
		context.waitTicks(5);
		context.takeScreenshot("malady-watch-empty");
		context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_J);
		context.waitTicks(3);
		context.runOnClient(client -> {
			if (client.screen != null) {
				throw new AssertionError("the key does not close it");
			}
		});
		look(context, 171.75, Y + 1, 0.9, 110, 12);
		context.takeScreenshot("malady-watch-arm-empty");
		wear(server, WearSlots.LEFT_WRIST, used);
		context.waitTicks(5);
		context.takeScreenshot("malady-watch-arm");
		wear(server, WearSlots.LEFT_WRIST, ItemStack.EMPTY);
		server.runCommand("malady body reset @p");
		context.runOnClient(client -> {
			camera = null;
			client.options.hideGui = false;
		});
	}

	private static void page(ClientGameTestContext context, WatchScreen.Page page) {
		context.runOnClient(client -> {
			if (!(client.screen instanceof WatchScreen screen) || screen.page() != page) {
				throw new AssertionError("not " + page + " but " + (client.screen instanceof WatchScreen screen ? screen.page() : client.screen));
			}
		});
	}

	/** Two rooms behind glass, kept by one unit: its duct goes up, along the ceiling and through the wall. */
	private static void ducts(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("clear @p");
		server.runCommand("time set 6000");
		server.runCommand("tp @p 156.5 " + Y + " 2.5 0 0");
		context.waitTicks(30);
		server.runCommand("fill 150 " + (Y - 1) + " 0 162 " + (Y + 4) + " 6 minecraft:smooth_quartz hollow");
		server.runCommand("fill 156 " + Y + " 1 156 " + (Y + 3) + " 5 minecraft:smooth_quartz");
		server.runCommand("fill 151 " + Y + " 0 161 " + (Y + 3) + " 0 minecraft:glass");
		server.runCommand("fill 151 " + (Y + 4) + " 2 161 " + (Y + 4) + " 2 minecraft:sea_lantern");
		server.runCommand("fill 152 " + (Y + 1) + " 4 152 " + (Y + 3) + " 4 malady:air_duct");
		server.runCommand("fill 153 " + (Y + 3) + " 4 160 " + (Y + 3) + " 4 malady:air_duct");
		server.runCommand("setblock 154 " + (Y + 2) + " 4 malady:air_vent[facing=down]");
		server.runCommand("setblock 160 " + (Y + 2) + " 4 malady:air_vent[facing=down]");
		server.runCommand("setblock 158 " + (Y + 3) + " 3 malady:air_vent[facing=north]");
		server.runCommand("setblock 153 " + Y + " 4 nextech:generator");
		place(server, "malady:central_air", 152, Y, 4, Direction.UP);
		// Behind it into the wall, and inside of the wall to an air conditioner in the other room
		server.runCommand("setblock 152 " + Y + " 5 malady:air_duct");
		server.runCommand("setblock 160 " + (Y + 1) + " 5 nextech:generator");
		place(server, "malady:air_conditioner", 159, Y + 1, 5, Direction.NORTH);
		server.runOnServer(s -> {
			for (int x = 152; x <= 159; x++) {
				HiddenDucts.put(s.overworld(), new BlockPos(x, Y, 6));
			}
			HiddenDucts.put(s.overworld(), new BlockPos(159, Y + 1, 6));
		});
		server.runCommand("clear @p");
		server.runCommand("tp @p 156.5 " + Y + " -9 0 0");
		context.waitTicks(20);
		context.waitTicks(30);
		look(context, 159, Y + 1.7, 2.6, 0, 5);
		context.takeScreenshot("malady-ducts-conditioner-without");
		server.runCommand("nextech energy fuel 153 " + Y + " 4 2000000");
		server.runCommand("nextech energy fuel 160 " + (Y + 1) + " 5 2000000");
		server.runOnServer(s -> ((ClimateDevice) s.overworld().getBlockEntity(new BlockPos(159, Y + 1, 5))).set("target", "low"));
		server.runOnServer(s -> ((CentralAir) s.overworld().getBlockEntity(new BlockPos(152, Y, 4))).set("target", "low"));
		context.waitTicks(80);
		look(context, 156.5, Y + 2.2, -4.6, 0, 6);
		context.takeScreenshot("malady-ducts");
		look(context, 153, Y + 1.4, 1.6, 20, 12);
		context.takeScreenshot("malady-ducts-unit");
		look(context, 154.4, Y + 2.2, 1.7, -30, -15);
		context.takeScreenshot("malady-ducts-wall");
		look(context, 159, Y + 2, 1.4, 5, -20);
		context.takeScreenshot("malady-ducts-vents");
		look(context, 159, Y + 1.7, 2.6, 0, 5);
		context.takeScreenshot("malady-ducts-conditioner");
		// Silence as soon as the unit is switched off, everywhere
		server.runCommand("tp @p 156.5 " + Y + " -4 0 0");
		context.waitTicks(30);
		BlockPos[] heard = {new BlockPos(152, Y, 4), new BlockPos(159, Y + 1, 5), new BlockPos(160, Y + 2, 4), new BlockPos(154, Y + 2, 4)};
		for (boolean on : new boolean[] {true, false, true}) {
			server.runOnServer(s -> ((CentralAir) s.overworld().getBlockEntity(heard[0])).setEnabled(on));
			context.waitTicks(on ? 60 : 8);
			context.runOnClient(client -> {
				for (BlockPos pos : heard) {
					var state = client.level.getBlockState(pos);
					boolean runs = state.is(Devices.AIR_VENT) ? state.getValue(AirVent.FLOW) != AirVent.Flow.NONE : state.getValue(DeviceBlock.LIT);
					if (dev.malady.client.device.DeviceLoops.plays(pos) != runs || !on && runs || on && !runs && pos == heard[0]) {
						throw new AssertionError("the unit is " + (on ? "on" : "off") + ", wrong at " + pos + " " + state);
					}
				}
			});
		}
		server.runCommand("setblock 155 " + Y + " 6 minecraft:air");
		server.runCommand("item replace entity @p hotbar.0 with malady:air_duct");
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(0));
		server.runCommand("tp @p 156.5 " + Y + " -6 0 0");
		context.waitTicks(15);
		look(context, 156, Y + 2.2, -3.6, 0, 8);
		context.takeScreenshot("malady-ducts-hidden");
		context.runOnClient(client -> {
			if (dev.malady.client.device.HiddenDuctRenderer.count() < 16) {
				throw new AssertionError("hidden ducts shown: " + dev.malady.client.device.HiddenDuctRenderer.count());
			}
		});
		server.runCommand("clear @p");
		server.runOnServer(s -> {
			var unit = (CentralAir) s.overworld().getBlockEntity(new BlockPos(152, Y, 4));
			if (unit.vents() != 4 || unit.working() == 0) {
				throw new AssertionError("the unit has " + unit.vents() + " vents and works " + unit.working());
			}
		});
		context.runOnClient(client -> {
			camera = null;
			client.options.hideGui = false;
		});
		for (String item : new String[] {"central_air", "air_duct", "air_vent", "smart_watch", "surgical_mask", "scarf", "sunglasses"}) {
			server.runCommand("give @p malady:" + item);
		}
		context.waitTicks(5);
		context.takeScreenshot("malady-ducts-items");
		context.setScreen(() -> new net.minecraft.client.gui.screens.inventory.InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
		context.waitTicks(5);
		context.takeScreenshot("malady-ducts-slots");
		context.setScreen(() -> null);
		for (int slot = 3; slot < 5; slot++) {
			int now = slot;
			context.runOnClient(client -> client.player.getInventory().setSelectedSlot(now));
			context.waitTicks(12);
			context.takeScreenshot("malady-ducts-hand-" + slot);
		}
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(0));
		server.runCommand("clear @p");
	}

	/** A small clinic with every device, first without energy and then with it. */
	private static void devices(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("malady body reset @p");
		server.runCommand("clear @p");
		server.runCommand("time set 6000");
		server.runCommand("tp @p 126.5 " + Y + " 1.5 0 5");
		context.waitTicks(20);
		server.runCommand("fill 119 " + (Y - 1) + " -1 133 " + (Y + 4) + " 8 minecraft:smooth_quartz hollow");
		server.runCommand("fill 120 " + (Y + 4) + " 1 132 " + (Y + 4) + " 6 minecraft:sea_lantern");
		server.runCommand("fill 120 " + (Y - 1) + " 0 132 " + (Y - 1) + " 7 minecraft:polished_andesite");
		for (int x : new int[] {121, 123, 125, 129}) {
			server.runCommand("setblock " + x + " " + (Y - 1) + " 7 nextech:generator");
		}
		server.runCommand("setblock 127 " + Y + " 7 nextech:generator");
		server.runCommand("setblock 131 " + Y + " 7 nextech:generator");
		place(server, "malady:water_purifier", 121, Y, 7, Direction.UP);
		place(server, "malady:sterilizer", 123, Y, 7, Direction.UP);
		place(server, "malady:medical_fridge", 125, Y, 7, Direction.UP);
		place(server, "malady:patient_monitor", 127, Y + 1, 7, Direction.UP);
		place(server, "malady:room_heater", 129, Y, 7, Direction.UP);
		place(server, "nextech:laptop", 131, Y + 1, 7, Direction.UP);
		place(server, "malady:air_conditioner", 125, Y + 2, 7, Direction.NORTH);
		server.runCommand("setblock 124 " + (Y + 2) + " 7 nextech:generator"); // the duct is behind it
		server.runCommand("setblock 125 " + (Y + 2) + " 8 minecraft:smooth_quartz");
		server.runCommand("setblock 125 " + (Y + 3) + " 9 malady:air_duct");
		server.runCommand("setblock 125 " + (Y + 1) + " 9 minecraft:smooth_quartz"); // to stand on
		place(server, "malady:central_air", 125, Y + 2, 9, Direction.UP);
		server.runCommand("setblock 126 " + (Y + 2) + " 9 nextech:generator");
		server.runOnServer(s -> {
			HiddenDucts.put(s.overworld(), new BlockPos(125, Y + 2, 8));
			HiddenDucts.put(s.overworld(), new BlockPos(125, Y + 3, 8));
		});
		server.runCommand("clear @p");
		server.runCommand("tp @p 125.5 " + Y + " 2.8 0 5");
		context.waitTicks(45);
		look(context, 125.5, Y + 2.2, 1.4, 0, 12);
		context.takeScreenshot("malady-devices-off");
		for (String at : new String[] {"121 " + (Y - 1) + " 7", "123 " + (Y - 1) + " 7", "125 " + (Y - 1) + " 7", "129 " + (Y - 1) + " 7", "127 " + Y + " 7", "131 " + Y + " 7", "124 " + (Y + 2) + " 7", "126 " + (Y + 2) + " 9"}) {
			server.runCommand("nextech energy fuel " + at + " 2000000");
		}
		server.runOnServer(s -> {
			var level = s.overworld();
			var player = s.getPlayerList().getPlayers().getFirst();
			var purifier = level.getBlockEntity(new BlockPos(121, Y, 7));
			level.setBlockAndUpdate(purifier.getBlockPos(), purifier.getBlockState().setValue(WaterPurifierBlock.RAW, 3).setValue(WaterPurifierBlock.CLEAN, 2));
			var sterilizer = (Sterilizer) level.getBlockEntity(new BlockPos(123, Y, 7));
			sterilizer.setItem(0, new ItemStack(MaladyItems.DIRTY_RAG, 4));
			sterilizer.setItem(1, new ItemStack(MaladyItems.TWEEZERS));
			sterilizer.setItem(2, new ItemStack(MaladyItems.BANDAGE, 2));
			var fridge = (MedicalFridge) level.getBlockEntity(new BlockPos(125, Y, 7));
			ItemStack blood = new ItemStack(MaladyItems.BLOOD_BAG);
			blood.set(Kept.UNTIL, level.getGameTime() + 9000);
			fridge.setItem(0, blood);
			fridge.setItem(1, blood.copy());
			fridge.setItem(2, new ItemStack(MaladyItems.COLD_PACK));
			fridge.setItem(3, new ItemStack(MaladyItems.ANTIBIOTICS));
			fridge.setItem(4, new ItemStack(MaladyItems.CLEAN_WATER_BOTTLE, 6));
			fridge.setItem(5, new ItemStack(MaladyItems.PAINKILLERS));
			var heater = (ClimateDevice) level.getBlockEntity(new BlockPos(129, Y, 7));
			heater.set("target", "high");
			((ClimateDevice) level.getBlockEntity(new BlockPos(125, Y + 2, 7))).set("target", "low"); // against each other, to see both at work
			player.getInventory().setChanged();
		});
		context.waitTicks(30);
		look(context, 123.6, Y + 1.5, 4.9, 0, 32);
		context.takeScreenshot("malady-devices-sterilizer-filled");
		context.waitTicks(70);
		look(context, 125.5, Y + 2.2, 1.4, 0, 12);
		context.takeScreenshot("malady-devices-on");
		String[] names = {"purifier", "sterilizer", "fridge", "monitor", "heater", "conditioner"};
		double[][] spots = {{122, Y + 1, 5.9, 25, 24}, {124, Y + 0.95, 5.9, 22, 22}, {126.1, Y + 1.1, 5.8, 25, 24}, {127.9, Y + 1.8, 6, 18, 10}, {130, Y + 0.95, 6, 25, 20}, {126, Y + 2.6, 6.3, 20, -5}};
		for (int i = 0; i < names.length; i++) {
			look(context, spots[i]);
			context.takeScreenshot("malady-device-" + names[i]);
		}
		// Its door swings while someone looks into it
		look(context, 126.3, Y + 1.7, 5, 28, 25);
		server.runOnServer(s -> ((MedicalFridge) s.overworld().getBlockEntity(new BlockPos(125, Y, 7))).startOpen(s.getPlayerList().getPlayers().getFirst()));
		context.waitTicks(4);
		context.takeScreenshot("malady-device-fridge-opening");
		context.waitTicks(12);
		context.takeScreenshot("malady-device-fridge-open");
		server.runOnServer(s -> ((MedicalFridge) s.overworld().getBlockEntity(new BlockPos(125, Y, 7))).stopOpen(s.getPlayerList().getPlayers().getFirst()));
		// Someone who is dying, with a watch that tells it
		wear(server, WearSlots.LEFT_WRIST, new ItemStack(MaladyItems.SMART_WATCH));
		server.runCommand("malady body set @p blood 50");
		server.runCommand("malady body set @p temperature 34.6");
		server.runCommand("tp @p 127.5 " + Y + " 4.5 0 5");
		context.waitTicks(40);
		look(context, 127.5, Y + 1.6, 6.05, 0, 3);
		context.takeScreenshot("malady-device-monitor-critical");
		context.waitTicks(200);
		look(context, 123.6, Y + 1.5, 4.9, 0, 32);
		context.takeScreenshot("malady-devices-sterilizer-done");
		var temperatures = context.computeOnClient(client -> {
			ClimateDevice heater = (ClimateDevice) client.level.getBlockEntity(new BlockPos(129, Y, 7));
			return new float[] {heater.air(), dev.malady.climate.Climate.around(client.player).air()};
		});
		if (Math.abs(temperatures[0] - temperatures[1]) > 1.5f) {
			throw new AssertionError("the heater shows " + temperatures[0] + ", the player feels " + temperatures[1]);
		}

		// The laptop
		context.runOnClient(client -> {
			camera = null;
			client.options.hideGui = false;
		});
		server.runCommand("malady injure @p laceration left_arm 45");
		server.runCommand("malady injure @p broken_bone right_leg 60");
		server.runCommand("tp @p 131.5 " + Y + " 5.4 0 15");
		context.waitTicks(20);
		for (int i = 0; i < 3 && context.computeOnClient(client -> client.screen == null); i++) { // the first use may only switch it on
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(40);
		}
		click(context, "Apps");
		context.takeScreenshot("malady-laptop-apps");
		click(context, "Health");
		context.waitTicks(25);
		context.takeScreenshot("malady-health-me");
		for (String tab : new String[] {"Patients", "Rooms", "Supplies"}) {
			click(context, tab);
			context.waitTicks(25);
			context.takeScreenshot("malady-health-" + tab.toLowerCase(java.util.Locale.ROOT));
		}
		click(context, "Apps");
		click(context, "Devices");
		context.waitTicks(25);
		context.takeScreenshot("malady-laptop-devices");
		context.setScreen(() -> null);
		server.runCommand("malady body reset @p");

		// Blood bags and cold packs
		server.runCommand("tp @p 128.5 " + Y + " 2.5 0 -5");
		server.runCommand("give @p malady:empty_blood_bag 2");
		server.runCommand("give @p malady:blood_bag[malady:keeps_until=1000000L]");
		server.runCommand("give @p malady:cold_pack[malady:keeps_until=1000000L]");
		server.runCommand("give @p malady:cold_pack");
		server.runCommand("give @p malady:rag[malady:sterile={}]");
		for (var item : Devices.items()) {
			server.runCommand("give @p " + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item));
		}
		server.runCommand("malady body set @p blood 70");
		context.waitTicks(10);
		for (int slot = 0; slot < 3; slot++) {
			int now = slot + (slot > 0 ? 0 : 1);
			boolean pack = slot == 2;
			context.runOnClient(client -> client.player.getInventory().setSelectedSlot(pack ? 2 : now));
			context.waitTicks(12);
			String name = pack ? "pack" : slot == 0 ? "blood" : null;
			if (name == null) {
				continue;
			}
			context.getInput().holdKey(options -> options.keyUse);
			context.waitTicks(20);
			context.takeScreenshot("malady-hold-" + name);
			side(context, true);
			context.waitTicks(2);
			context.takeScreenshot("malady-hold-" + name + "-side");
			side(context, false);
			context.waitTicks(pack ? 0 : 70);
			context.getInput().releaseKey(options -> options.keyUse);
			context.waitTicks(5);
		}
		context.setScreen(() -> new net.minecraft.client.gui.screens.inventory.InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
		context.waitTicks(5);
		context.takeScreenshot("malady-device-slots");
		context.setScreen(() -> null);
		server.runCommand("clear @p");
		server.runCommand("malady body reset @p");
		context.waitTicks(5);
	}

	private static void look(ClientGameTestContext context, double... spot) {
		context.runOnClient(client -> {
			client.options.hideGui = true;
			camera = spot;
		});
		context.waitTicks(3);
	}

	/** Places a block from an item, as the player does, so that it is theirs; onto the side of the block behind or under it. */
	private static void place(TestServerContext server, String item, int x, int y, int z, Direction side) {
		server.runOnServer(s -> {
			var player = s.getPlayerList().getPlayers().getFirst();
			player.snapTo(x + 0.5, Y, z - 2.5, 0, 20);
			player.setShiftKeyDown(true);
			ItemStack stack = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.ResourceLocation.parse(item)));
			player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
			BlockPos on = new BlockPos(x, y, z).relative(side.getOpposite());
			player.gameMode.useItemOn(player, player.level(), stack, net.minecraft.world.InteractionHand.MAIN_HAND,
					new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(on).relative(side, 0.5), side, on, false));
			player.setShiftKeyDown(false);
			if (s.overworld().getBlockState(new BlockPos(x, y, z)).isAir()) {
				throw new AssertionError("not placed: " + item);
			}
		});
	}

	/** Clicks the last button with a text on it. */
	private static void click(ClientGameTestContext context, String text) {
		double[] at = context.computeOnClient(client -> {
			var button = client.screen.children().stream().filter(w -> w instanceof net.minecraft.client.gui.components.AbstractWidget b && b.visible && b.getMessage().getString().equals(text))
					.map(w -> (net.minecraft.client.gui.components.AbstractWidget) w).reduce((a, b) -> b).orElseThrow(() -> new AssertionError("no button " + text));
			double scale = client.getWindow().getGuiScale();
			return new double[] {(button.getX() + button.getWidth() / 2.0) * scale, (button.getY() + button.getHeight() / 2.0) * scale};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTick();
		context.getInput().pressMouse(0);
		context.waitTicks(5);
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

	/** Wounds of another mod with a bullet and splinters in them, taken out one by one. */
	private static void shards(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("malady body reset @p");
		server.runCommand("clear @p");
		server.runCommand("tp @p 40.5 " + Y + " 0.5 0 20");
		for (String item : new String[] {"tweezers", "suture_kit", "bandage"}) {
			server.runCommand("give @p malady:" + item + " 3");
		}
		server.runCommand("malady injure @p malady-test:gunshot torso 60 malady-test:bullet 1");
		server.runCommand("malady injure @p malady-test:shrapnel_wound left_arm 60 malady-test:shrapnel 3");
		server.runCommand("malady injure @p malady-test:shrapnel_wound right_leg 70 malady-test:shrapnel 5");
		server.runCommand("malady injure @p deep_wound right_arm 50 malady:arrow 1");
		server.runCommand("malady body set @p pain_relief 100");
		context.waitTicks(15);
		side(context, true);
		context.waitTicks(10);
		context.takeScreenshot("malady-shards-body");
		side(context, false);
		for (int i = 3; i > 0; i--) {
			treat(context, BodyPart.LEFT_ARM, Treatment.EXTRACT, "shard-" + i, false);
			int left = i - 1;
			context.waitFor(client -> Trauma.injuries(client.player).list().stream().anyMatch(each -> each.part() == BodyPart.LEFT_ARM && each.care().stuck().count() == left && each.care().stuck().missed() == 0));
		}
		treat(context, BodyPart.TORSO, Treatment.PULL_OUT, "bullet", false);
		treat(context, BodyPart.TORSO, Treatment.STITCH, "hole", false);
		treat(context, BodyPart.RIGHT_ARM, Treatment.EXTRACT, "arrow", false);
		server.runOnServer(s -> Trauma.change(s.getPlayerList().getPlayers().getFirst(), injuries -> new Injuries(injuries.list().stream()
				.map(each -> each.part() == BodyPart.RIGHT_LEG ? each.withCare(each.care().withStuck(new dev.malady.injury.Lodged(TestFirearms.SHRAPNEL, 0, 1)).withInfection(40)) : each).toList())));
		context.waitTicks(10);
		treat(context, BodyPart.RIGHT_LEG, Treatment.EXTRACT, "found", false);
		context.takeScreenshot("malady-shards-after");
		context.setScreen(() -> null);
		server.runCommand("clear @p");
		server.runCommand("malady body reset @p");
		context.waitTicks(10);
	}

	/** Organs: examined, and all first aid by hand. */
	private static void inside(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("malady body reset @p");
		server.runCommand("clear @p");
		server.runCommand("tp @p 40.5 " + Y + " 0.5 0 20");
		for (String item : new String[] {"stethoscope", "tourniquet", "gauze", "chest_seal", "chest_needle", "splint"}) {
			server.runCommand("give @p malady:" + item);
		}
		context.waitTicks(10);
		context.takeScreenshot("malady-inside-items");
		server.runCommand("give @p malady:gauze 3");
		server.runCommand("malady body set @p pain_relief 100");
		server.runCommand("malady injure @p hurt_lung torso 60");
		server.runCommand("malady injure @p hurt_liver torso 60");
		server.runCommand("malady body set @p blood 88");
		context.waitTicks(20);
		context.takeScreenshot("malady-inside-hud");
		treat(context, BodyPart.TORSO, Treatment.LISTEN, "listen", false);
		treat(context, BodyPart.TORSO, Treatment.PRESS, "press", false);
		treat(context, BodyPart.TORSO, Treatment.SEAL, "seal", false);
		server.runOnServer(s -> Trauma.change(s.getPlayerList().getPlayers().getFirst(), injuries -> new Injuries(injuries.list().stream()
				.map(each -> each.type() == InjuryType.HURT_LUNG ? each.withCare(each.care().withStrain(70)) : each).toList())));
		context.waitTicks(5);
		treat(context, BodyPart.TORSO, Treatment.RELIEVE, "relieve", false);
		treat(context, BodyPart.TORSO, Treatment.PACK, "pack", false);
		context.takeScreenshot("malady-inside-after");
		context.setScreen(() -> null);
		server.runCommand("malady injure @p torn_artery left_arm 60");
		context.waitTicks(5);
		treat(context, BodyPart.LEFT_ARM, Treatment.TOURNIQUET, "tourniquet", false);
		context.setScreen(() -> null);
		side(context, true);
		context.waitTicks(10);
		context.takeScreenshot("malady-inside-dressed");
		side(context, false);
		treat(context, BodyPart.LEFT_ARM, Treatment.LOOSEN, "loosen", false);
		context.setScreen(() -> null);
		server.runCommand("malady body reset @p");
		server.runCommand("malady injure @p hurt_spine torso 60");
		context.waitTicks(20);
		side(context, true);
		context.waitTicks(10);
		context.takeScreenshot("malady-inside-legless");
		side(context, false);
		context.takeScreenshot("malady-inside-legless-own");
		server.runCommand("malady body set @p pain_relief 100");
		treat(context, BodyPart.TORSO, Treatment.SPLINT, "brace", false);
		context.setScreen(() -> null);
		server.runCommand("clear @p");
		server.runCommand("malady body reset @p");
		context.waitTicks(10);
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
