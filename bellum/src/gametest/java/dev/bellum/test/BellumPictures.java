package dev.bellum.test;

import dev.bellum.client.gun.HandlingClient;
import dev.bellum.gun.BellumItems;
import dev.bellum.gun.Cartridge;
import dev.bellum.gun.GunItem;
import dev.bellum.gun.GunState;
import dev.bellum.gun.Jam;
import dev.bellum.gun.Magazine;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Starts the real game: {@code ./gradlew runClientGameTest}, pictures in build/run/clientGameTest/screenshots. BELLUM_SCENE=hip,reload takes only these. */
public final class BellumPictures implements FabricClientGameTest {
	private static final int Y = -60;
	/** For CameraTestMixin: x, y, z, yaw, pitch. */
	public static volatile double[] camera;

	@Override
	public void runTest(ClientGameTestContext context) {
		String only = System.getenv("BELLUM_SCENE");
		if ("together".equals(only)) {
			TwoShooters.run(context);
			return;
		}
		context.runOnClient(client -> { // or it stands still while its window is hidden
			client.options.enableVsync().set(false);
			client.options.framerateLimit().set(60);
		});
		List<String> scenes = only == null ? List.of("hip", "reload", "check", "others", "walls", "prone", "walk", "hurt", "jams", "bench", "clean", "impacts", "fresh", "icons", "items") : List.of(only.split(","));
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamemode survival @p");
			server.runCommand("malady body reset @p");
			server.runCommand("time set 4000");
			server.runCommand("tp @p 0.5 " + Y + " 0.5 0 0");
			server.runCommand("fill -4 " + Y + " 12 -2 " + (Y + 3) + " 12 minecraft:stone_bricks");
			server.runCommand("fill -1 " + Y + " 12 1 " + (Y + 3) + " 12 minecraft:oak_planks");
			server.runCommand("fill 2 " + Y + " 12 4 " + (Y + 3) + " 12 minecraft:iron_block");
			world.getClientWorld().waitForChunksRender();
			give(server, true);
			context.waitTicks(25);
			for (String scene : scenes) {
				switch (scene) {
					case "hip" -> hip(context, server);
					case "reload" -> reload(context, server);
					case "rack" -> rack(context);
					case "check" -> check(context, server);
					case "others" -> others(context, server);
					case "walls" -> walls(context, server);
					case "prone" -> prone(context, server);
					case "walk" -> walk(context, server);
					case "hurt" -> hurt(context, server);
					case "jams" -> jams(context, server);
					case "clean" -> BenchPictures.clean(context, server);
					case "bench" -> BenchPictures.run(context, server);
					case "icons" -> icons(context, server);
					case "fresh" -> fresh(context, server);
					case "water" -> water(context, server);
					case "impacts" -> impacts(context, server);
					case "items" -> items(context, server);
					default -> throw new IllegalArgumentException(scene);
				}
				camera = null;
			}
		}
	}

	private static void give(TestServerContext server, boolean spare) {
		server.runOnServer(running -> {
			ServerPlayer player = running.getPlayerList().getPlayers().getFirst();
			player.getInventory().clearContent();
			player.setItemInHand(InteractionHand.MAIN_HAND, BellumItems.loaded(Cartridge.FMJ_9MM));
			if (spare) {
				player.getInventory().setItem(20, BellumItems.magazine(Magazine.full(12, Cartridge.FMJ_9MM)));
			}
		});
	}

	private static int rounds(ClientGameTestContext context) {
		return context.computeOnClient(client -> {
			GunState state = GunItem.state(client.player.getMainHandItem());
			return state.magazine().map(magazine -> magazine.rounds().size()).orElse(-1) + (state.chamber().isPresent() ? 100 : 0);
		});
	}

	private static void expect(int is, int should, String what) {
		if (is != should) {
			throw new AssertionError(what + ": " + is + " instead of " + should);
		}
	}

	/** The flame lasts three frames: this holds the moment. */
	private static void flame(ClientGameTestContext context, String name) {
		context.runOnClient(client -> HandlingClient.shot(client.player));
		context.takeScreenshot(name);
	}

	private static void hip(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		give(server, true);
		context.waitTicks(15);
		context.takeScreenshot("hip");
		expect(rounds(context), 112, "loaded");
		input.pressMouse(0);
		flame(context, "hip-flame");
		context.takeScreenshot("hip-shot-0");
		context.waitTicks(1);
		context.takeScreenshot("hip-shot-1");
		context.waitTicks(1);
		context.takeScreenshot("hip-shot-2");
		context.waitTicks(2);
		context.takeScreenshot("hip-shot-4");
		context.waitTicks(3);
		context.takeScreenshot("hip-shot-7");
		context.waitTicks(7);
		expect(rounds(context), 111, "after a shot");
		input.holdKey(options -> options.keyUse);
		context.waitTicks(12);
		context.takeScreenshot("aim");
		input.pressMouse(0);
		context.waitTicks(1);
		context.takeScreenshot("aim-shot-1");
		context.waitTicks(12);
		input.releaseKey(options -> options.keyUse);
		context.waitTicks(8);
		input.holdKey(options -> options.keyUp);
		input.holdKey(options -> options.keySprint);
		context.waitTicks(14);
		context.takeScreenshot("sprint");
		input.releaseKey(options -> options.keyUp);
		input.releaseKey(options -> options.keySprint);
		context.waitTicks(15);
	}

	private static void moments(ClientGameTestContext context, String name, int... ticks) {
		int now = 0;
		for (int tick : ticks) {
			context.waitTicks(tick - now);
			now = tick;
			context.takeScreenshot(name + "-" + (tick < 10 ? "0" : "") + tick);
		}
	}

	private static void reload(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		server.runCommand("tp @p 0.5 " + Y + " 0.5 0 0");
		give(server, true);
		context.waitTicks(25);
		for (int i = 0; i < 13; i++) {
			input.pressMouse(0);
			context.waitTicks(3);
		}
		context.waitTicks(8);
		context.takeScreenshot("empty");
		expect(rounds(context), 0, "shot empty");
		input.pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_R);
		moments(context, "reload", 5, 9, 14, 19, 23, 27, 31, 34);
		context.waitTicks(12);
		expect(rounds(context), 111, "reloaded");
		rack(context);
	}

	private static void rack(ClientGameTestContext context) {
		int before = rounds(context);
		context.getInput().holdKeyFor(com.mojang.blaze3d.platform.InputConstants.KEY_R, 9);
		moments(context, "rack", 2, 5, 8, 12);
		context.waitTicks(15);
		expect(rounds(context), before - 1, "racked");
	}

	private static void check(ClientGameTestContext context, TestServerContext server) {
		context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_N);
		moments(context, "check", 8, 16, 38, 42);
		context.waitTicks(20);
	}

	private static void others(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		server.runCommand("tp @p 0.5 " + Y + " 0.5 0 0");
		give(server, true);
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		camera = new double[] {-1.9, Y + 1.7, 2.6, -140, 8};
		context.waitTicks(30);
		context.takeScreenshot("others-low");
		input.holdKey(options -> options.keyUse);
		context.waitTicks(15);
		context.takeScreenshot("others-aim");
		input.pressMouse(0);
		flame(context, "others-shot");
		context.waitTicks(5);
		input.releaseKey(options -> options.keyUse);
		context.waitTicks(36);
		input.pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_R);
		moments(context, "others-reload", 9, 16, 24);
		context.waitTicks(20);
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
	}

	/** A gun whose next shot goes wrong in this way. */
	private static void jamsNext(TestServerContext server, Jam jam) {
		server.runOnServer(running -> {
			GunState state = GunItem.state(BellumItems.loaded(Cartridge.FMJ_9MM)).withDirt(jam == Jam.FEED ? 600 : 900);
			while (jam == Jam.DUD ? !state.clicks() : state.clicks() || state.fired().jam() != jam) {
				state = state.withLuck(state.luck() + 1);
			}
			GunItem.state(running.getPlayerList().getPlayers().getFirst().getMainHandItem(), state);
		});
	}

	private static GunState own(ClientGameTestContext context) {
		return context.computeOnClient(client -> GunItem.state(client.player.getMainHandItem()));
	}

	private static void jams(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		server.runCommand("tp @p 0.5 " + Y + " 0.5 0 0");
		for (int dirt = 0; dirt < 4; dirt++) { // what each stage looks like
			int now = new int[] {0, 300, 600, 950}[dirt];
			give(server, true);
			server.runOnServer(running -> {
				ItemStack gun = running.getPlayerList().getPlayers().getFirst().getMainHandItem();
				GunItem.state(gun, GunItem.state(gun).withDirt(now));
			});
			context.waitTicks(20);
			context.takeScreenshot("dirt-" + dirt);
		}
		for (Jam jam : List.of(Jam.STUCK, Jam.FEED, Jam.DUD)) {
			String name = "jam-" + jam.getSerializedName();
			give(server, true);
			jamsNext(server, jam);
			context.waitTicks(25);
			input.pressMouse(0);
			context.waitTicks(1);
			GunState soon = own(context);
			if (soon.jam() != jam) {
				throw new AssertionError("this game has to know at once: " + soon);
			}
			context.waitTicks(12);
			context.takeScreenshot(name);
			GunState real = server.computeOnServer(running -> GunItem.state(running.getPlayerList().getPlayers().getFirst().getMainHandItem()));
			if (!real.equals(soon)) {
				throw new AssertionError("the server says " + real + ", this game said " + soon);
			}
			input.pressMouse(0); // in vain
			context.waitTicks(2);
			context.takeScreenshot(name + "-why");
			if (!own(context).equals(soon)) {
				throw new AssertionError("a jammed gun did something: " + own(context));
			}
			context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
			camera = new double[] {-0.55, Y + 1.75, 1.5, -130, 22};
			context.waitTicks(3);
			context.takeScreenshot(name + "-others");
			camera = null;
			context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
			context.waitTicks(40);
			input.pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_R);
			switch (jam) {
				case STUCK -> moments(context, name + "-clear", 3, 6, 9, 11, 13, 15, 17, 19, 21, 24);
				case FEED -> moments(context, name + "-clear", 4, 7, 12, 17, 23, 25, 27, 35, 43, 47, 52, 55);
				default -> moments(context, name + "-clear", 5, 8, 12);
			}
			context.waitTicks(16);
			if (!own(context).canFire()) {
				throw new AssertionError("still jammed: " + own(context));
			}
		}
	}

	private static void walls(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		give(server, true);
		for (int i = 0; i < 3; i++) {
			server.runCommand("tp @p " + (new double[] {-2.5, 0.5, 3.5})[i] + " " + Y + " 8.5 0 0");
			context.waitTicks(12);
			for (int k = 0; k < 4; k++) {
				input.pressMouse(0);
				context.waitTicks(4);
			}
			context.waitTicks(8);
			context.takeScreenshot("wall-" + i);
		}
	}

	/** Lies down with Malady's key, shoots, and crawls on with the gun in one hand. */
	private static void prone(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		server.runCommand("tp @p 0.5 " + Y + " 0.5 0 0");
		give(server, true);
		context.waitTicks(16);
		input.pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_Z);
		context.waitTicks(20);
		if (!context.computeOnClient(client -> client.player.isVisuallyCrawling())) {
			throw new AssertionError("does not lie down");
		}
		context.takeScreenshot("prone");
		int before = rounds(context);
		input.pressMouse(0);
		context.waitTicks(1);
		context.takeScreenshot("prone-shot");
		context.waitTicks(12);
		expect(rounds(context), before - 1, "shot lying down");
		input.holdKey(options -> options.keyUse);
		context.waitTicks(12);
		context.takeScreenshot("prone-aim");
		input.releaseKey(options -> options.keyUse);
		context.waitTicks(12);
		input.holdKey(options -> options.keyUp);
		context.waitTicks(14);
		context.takeScreenshot("prone-crawl");
		input.pressMouse(0);
		context.waitTicks(6);
		expect(rounds(context), before - 2, "shot while crawling");
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		double z = context.computeOnClient(client -> client.player.getZ());
		camera = new double[] {-2.2, Y + 1.0, z + 2.6, -130, 14};
		context.waitTicks(4);
		context.takeScreenshot("prone-crawl-others");
		input.releaseKey(options -> options.keyUp);
		context.waitTicks(20);
		context.takeScreenshot("prone-others");
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		camera = null;
		input.pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_Z);
		context.waitTicks(20);
	}

	private static void walk(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		server.runCommand("tp @p 0.5 " + Y + " -30.5 0 0");
		give(server, true);
		context.waitTicks(20);
		input.holdKey(options -> options.keyUp);
		context.waitTicks(10);
		moments(context, "walk", 2, 4, 6);
		input.holdKey(options -> options.keyUse);
		context.waitTicks(3);
		context.takeScreenshot("walk-raises");
		context.waitTicks(12);
		moments(context, "walk-aim", 2, 4, 6);
		input.releaseKey(options -> options.keyUse);
		input.releaseKey(options -> options.keyUp);
		context.waitTicks(10);
	}

	/** The furthest the barrel strays within six seconds, in degrees. */
	private static float strays(ClientGameTestContext context) {
		float most = 0;
		for (int i = 0; i < 120; i++) {
			context.waitTick();
			float[] now = context.computeOnClient(client -> dev.bellum.client.gun.GunClient.drift(client.player, 1));
			most = Math.max(most, (float) Math.hypot(now[0], now[1]));
		}
		return most;
	}

	/** A broken left arm hangs down, helps slowly with the magazine, and hangs down again. */
	private static void hurt(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		server.runCommand("tp @p 0.5 " + Y + " 0.5 0 0");
		give(server, true);
		context.waitTicks(20);
		input.holdKey(options -> options.keyUse);
		context.waitTicks(15);
		float sound = strays(context);
		input.releaseKey(options -> options.keyUse);
		server.runOnServer(running -> dev.malady.api.Health.injure(running.getPlayerList().getPlayers().getFirst(),
				dev.malady.injury.Injury.fresh(dev.malady.injury.InjuryType.BROKEN_BONE, dev.malady.injury.BodyPart.LEFT_ARM, 70)));
		moments(context, "hurt-drops", 3, 6, 25);
		input.holdKey(options -> options.keyUse);
		context.waitTicks(15);
		context.takeScreenshot("hurt-aim");
		float arm = strays(context);
		input.pressMouse(0);
		context.waitTicks(1);
		context.takeScreenshot("hurt-aim-shot");
		context.waitTicks(12);
		server.runCommand("malady body set @p blood 58");
		context.waitTicks(25);
		float pale = strays(context);
		System.out.println("STRAYS sound " + sound + ", with one arm " + arm + ", and pale " + pale);
		if (!(arm > 2.5f * sound && pale > 1.1f * arm && pale < 5)) {
			throw new AssertionError("sound " + sound + ", with one arm " + arm + ", and pale " + pale);
		}
		input.releaseKey(options -> options.keyUse);
		server.runCommand("malady body set @p blood 100");
		context.waitTicks(30);
		input.pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_R);
		moments(context, "hurt-reload", 10, 18, 36, 40, 44, 52);
		context.waitTicks(40);
		expect(rounds(context), 112, "reloaded in the end");
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		camera = new double[] {-1.9, Y + 1.7, 2.6, -140, 8};
		context.waitTicks(30);
		context.takeScreenshot("hurt-others");
		input.holdKey(options -> options.keyUse);
		context.waitTicks(15);
		context.takeScreenshot("hurt-others-aim");
		input.releaseKey(options -> options.keyUse);
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		camera = null;
		server.runCommand("malady body reset @p");
		context.waitTicks(25);
		context.takeScreenshot("hurt-healed");
	}

	/** One shot at each material from near, and what flies about just after. */
	private static void impacts(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		String[] blocks = {"oak_planks", "stone", "iron_block", "dirt", "glass", "oak_leaves[persistent=true]", "white_wool"};
		for (int i = 0; i < blocks.length; i++) {
			server.runCommand("fill " + (20 + i * 4) + " " + Y + " 4 " + (22 + i * 4) + " " + (Y + 2) + " 4 minecraft:" + blocks[i]);
		}
		for (int i = 0; i < blocks.length; i++) {
			server.runCommand("tp @p " + (21.5 + i * 4) + " " + Y + " 1.5 0 0");
			give(server, true);
			context.waitTicks(18);
			input.pressMouse(0);
			moments(context, "impact-" + blocks[i].replaceAll("\\[.*", ""), 2, 5);
		}
		water(context, server);
	}

	/** All pictures in the inventory, as large as players set it. */
	private static void icons(ClientGameTestContext context, TestServerContext server) {
		server.runOnServer(running -> {
			ServerPlayer player = running.getPlayerList().getPlayers().getFirst();
			player.getInventory().clearContent();
			GunState open = GunState.EMPTY.withMagazine(java.util.Optional.of(Magazine.empty(12)));
			ItemStack emptied = new ItemStack(BellumItems.CORVUS);
			GunItem.state(emptied, open);
			ItemStack closed = new ItemStack(BellumItems.CORVUS);
			GunItem.state(closed, GunState.EMPTY.slideForward());
			ItemStack[] all = {BellumItems.loaded(Cartridge.FMJ_9MM), closed, emptied, new ItemStack(BellumItems.CORVUS), BellumItems.magazine(Magazine.full(12, Cartridge.FMJ_9MM)), new ItemStack(BellumItems.CORVUS_MAGAZINE),
					new ItemStack(BellumItems.CARTRIDGE_9MM, 20), new ItemStack(BellumItems.CARTRIDGE_9MM_HOLLOW, 20), new ItemStack(BellumItems.CASE_9MM, 5)};
			ItemStack[] minecraft = {new ItemStack(net.minecraft.world.item.Items.IRON_SWORD), new ItemStack(net.minecraft.world.item.Items.CROSSBOW), new ItemStack(net.minecraft.world.item.Items.SPYGLASS)};
			for (int i = 0; i < all.length; i++) {
				player.getInventory().setItem(i, all[i]);
			}
			for (int i = 0; i < minecraft.length; i++) {
				player.getInventory().setItem(27 + i, minecraft[i]);
			}
		});
		context.waitTicks(10);
		int before = context.computeOnClient(client -> client.options.guiScale().get());
		for (int scale = 1; scale <= 2; scale++) {
			int now = scale;
			context.runOnClient(client -> {
				client.options.guiScale().set(now);
				client.resizeDisplay();
				client.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player));
			});
			context.waitTicks(5);
			context.takeScreenshot("icons-" + scale);
			context.runOnClient(client -> client.setScreen(null));
		}
		context.runOnClient(client -> client.getWindow().setWindowed(1708, 960));
		for (int scale = 3; scale <= 4; scale++) {
			int now = scale;
			context.runOnClient(client -> {
				client.options.guiScale().set(now);
				client.resizeDisplay();
				client.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player));
			});
			context.waitTicks(5);
			context.takeScreenshot("icons-" + scale);
			context.runOnClient(client -> client.setScreen(null));
		}
		context.runOnClient(client -> {
			client.options.guiScale().set(before);
			client.getWindow().setWindowed(854, 480);
			client.resizeDisplay();
		});
	}

	/** A new gun, then its first magazine; and the pictures in the inventory. */
	private static void fresh(ClientGameTestContext context, TestServerContext server) {
		server.runOnServer(running -> {
			ServerPlayer player = running.getPlayerList().getPlayers().getFirst();
			player.getInventory().clearContent();
			player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(BellumItems.CORVUS));
			player.getInventory().setItem(1, BellumItems.loaded(Cartridge.FMJ_9MM));
			player.getInventory().setItem(20, BellumItems.magazine(Magazine.full(12, Cartridge.FMJ_9MM)));
		});
		context.waitTicks(20);
		context.takeScreenshot("fresh");
		expect(rounds(context), -1, "new");
		context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_R);
		context.waitTicks(27);
		context.takeScreenshot("fresh-magazine");
		context.waitTicks(20);
		expect(rounds(context), 111, "loaded for the first time");
		context.takeScreenshot("fresh-loaded");
	}

	private static void water(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		give(server, true);
		server.runCommand("fill 60 " + (Y - 1) + " 0 66 " + (Y - 1) + " 6 minecraft:water");
		server.runCommand("tp @p 63.5 " + Y + " -1.5 0 30");
		context.waitTicks(20);
		input.pressMouse(0);
		moments(context, "impact-water", 2, 6);
		server.runCommand("summon minecraft:pig 63.5 " + Y + " -4.5 {NoAI:1b}");
		server.runCommand("tp @p 63.5 " + Y + " -7.5 0 18");
		context.waitTicks(20);
		input.pressMouse(0);
		moments(context, "impact-pig", 2, 12);
	}

	private static void items(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("tp @p 0.5 " + Y + " 0.5 0 20");
		server.runOnServer(running -> {
			ServerPlayer player = running.getPlayerList().getPlayers().getFirst();
			ItemStack[] all = {BellumItems.loaded(Cartridge.FMJ_9MM), new ItemStack(BellumItems.CORVUS_MAGAZINE), BellumItems.magazine(Magazine.full(12, Cartridge.FMJ_9MM)), new ItemStack(BellumItems.CARTRIDGE_9MM, 20),
					new ItemStack(BellumItems.CARTRIDGE_9MM_HOLLOW, 20), new ItemStack(BellumItems.CASE_9MM, 5)};
			for (int i = 0; i < all.length; i++) {
				player.getInventory().setItem(i, all[i]);
				var item = new net.minecraft.world.entity.item.ItemEntity(player.level(), -1 + i * 0.6, Y + 0.1, 2.6, all[i].copy(), 0, 0, 0);
				item.setNeverPickUp();
				player.level().addFreshEntity(item);
			}
		});
		context.waitTicks(20);
		context.takeScreenshot("items-ground");
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(2));
		context.waitTicks(12);
		context.takeScreenshot("items-magazine");
		context.runOnClient(client -> client.player.getInventory().setSelectedSlot(0));
	}
}
