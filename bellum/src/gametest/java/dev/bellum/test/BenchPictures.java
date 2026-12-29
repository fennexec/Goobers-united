package dev.bellum.test;

import dev.bellum.bench.Act;
import dev.bellum.bench.BenchEntity;
import dev.bellum.client.bench.BenchScreen;
import dev.bellum.gun.BellumItems;
import dev.bellum.gun.Cartridge;
import dev.bellum.gun.GunItem;
import dev.bellum.gun.Made;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Makes a whole gun with the mouse, as a player does, and takes pictures of every step. */
final class BenchPictures {
	private static final int Y = -60;
	private static final BlockPos BENCH = new BlockPos(20, Y, 20);

	private BenchPictures() {
	}

	private static void workshop(TestServerContext server) {
		server.runCommand("fill 16 " + (Y - 1) + " 17 26 " + (Y - 1) + " 26 minecraft:spruce_planks");
		server.runCommand("fill 16 " + Y + " 19 26 " + (Y + 3) + " 19 minecraft:bricks");
		server.runCommand("setblock 19 " + (Y + 2) + " 20 minecraft:lantern");
		server.runCommand("clear @p");
		server.runCommand("tp @p 21 " + Y + " 22.2 180 30");
	}

	private static void bench(TestServerContext server) {
		server.runCommand("setblock 20 " + Y + " 20 bellum:gunsmith_bench[facing=south,half=left] strict");
		server.runCommand("setblock 21 " + Y + " 20 bellum:gunsmith_bench[facing=south,half=right] strict");
	}

	/** Takes a filthy gun apart, brushes and oils it and puts it together. */
	static void clean(ClientGameTestContext context, TestServerContext server) {
		workshop(server);
		bench(server);
		server.runOnServer(running -> {
			ItemStack gun = BellumItems.loaded(Cartridge.FMJ_9MM);
			GunItem.state(gun, GunItem.state(gun).withDirt(950));
			running.getPlayerList().getPlayers().getFirst().setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, gun);
		});
		context.waitTicks(20);
		context.getInput().pressMouse(1);
		context.waitForScreen(BenchScreen.class);
		context.waitTicks(12);
		context.takeScreenshot("clean-ready");
		context.clickScreenButton("bellum.bench.clean");
		for (Act act = Act.MAGAZINE_OUT; act != null; act = act.next()) {
			wait(context, act);
			context.waitTicks(16);
			context.takeScreenshot(name(act) + "-0");
			work(context, act);
		}
		context.waitFor(client -> client.screen == null, 60);
		context.waitTicks(12);
		context.takeScreenshot("clean-done");
		String after = server.computeOnServer(running -> {
			var player = running.getPlayerList().getPlayers().getFirst();
			var state = GunItem.state(player.getMainHandItem());
			return "dirt " + state.dirt() + ", rounds " + state.magazine().map(magazine -> magazine.rounds().size()).orElse(-1) + ", chamber " + state.chamber().isPresent() + ", loose " + player.getInventory().countItem(BellumItems.cartridge(Cartridge.FMJ_9MM));
		});
		System.out.println("BENCH cleaned " + after);
		if (!after.endsWith("rounds 12, chamber false, loose 1") || Integer.parseInt(after.substring(5, after.indexOf(','))) > 100) {
			throw new AssertionError("clean, with all its rounds: " + after);
		}
	}

	static void run(ClientGameTestContext context, TestServerContext server) {
		var input = context.getInput();
		workshop(server);
		server.runOnServer(running -> {
			var player = running.getPlayerList().getPlayers().getFirst();
			player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(dev.bellum.bench.Benches.ITEM));
		});
		context.waitTicks(20);
		context.takeScreenshot("bench-item");
		bench(server);
		server.runCommand("clear @p");
		context.waitTicks(10);
		context.takeScreenshot("bench-stands");
		input.pressMouse(1);
		context.waitForScreen(BenchScreen.class);
		context.waitTicks(20);
		context.takeScreenshot("bench-nothing");
		server.runOnServer(running -> {
			var inventory = running.getPlayerList().getPlayers().getFirst().getInventory();
			inventory.setItem(9, new ItemStack(Items.IRON_INGOT, 8));
			inventory.setItem(10, new ItemStack(Items.IRON_NUGGET, 6));
			inventory.setItem(11, new ItemStack(Items.SPRUCE_PLANKS, 2));
		});
		context.waitTicks(10);
		context.takeScreenshot("bench-ready");
		context.clickScreenButton("bellum.bench.begin");
		for (Act act = Act.DRILL; act != null; act = act.next()) {
			wait(context, act);
			context.waitTicks(4);
			context.takeScreenshot(name(act) + "-0");
			context.waitTicks(16);
			work(context, act);
		}
		context.waitFor(client -> client.screen == null, 60);
		context.waitTicks(15);
		context.takeScreenshot("bench-made");
		Made made = server.computeOnServer(running -> {
			ItemStack held = running.getPlayerList().getPlayers().getFirst().getMainHandItem();
			return held.is(BellumItems.CORVUS) ? GunItem.state(held).made() : null;
		});
		System.out.println("BENCH made " + made);
		if (made == null || made.barrel() < 80 || made.fit() < 80) {
			throw new AssertionError("steady hands make a good gun, not " + made);
		}
	}

	private static String name(Act act) {
		return "bench-" + (act.ordinal() < 10 ? "0" : "") + act.ordinal() + act.name().toLowerCase(java.util.Locale.ROOT);
	}

	private static Act now(ClientGameTestContext context) {
		return context.computeOnClient(client -> client.screen instanceof BenchScreen && client.level.getBlockEntity(BENCH) instanceof BenchEntity bench ? bench.act() : null);
	}

	private static void wait(ClientGameTestContext context, Act act) {
		for (int i = 0; i < 60 && now(context) != act; i++) {
			context.waitTick();
		}
		if (now(context) != act) {
			throw new AssertionError("still at " + now(context) + " and not at " + act);
		}
	}

	/** Moves the mouse to a place on the bench. */
	private static void point(ClientGameTestContext context, double x, double y, double z) {
		double[] at = context.computeOnClient(client -> client.screen instanceof BenchScreen screen ? screen.onWindow((float) x, (float) y, (float) z) : null);
		if (at != null) {
			context.getInput().setCursorPos(at[0], at[1]);
		}
	}

	private static void pictures(ClientGameTestContext context, Act act) {
		context.takeScreenshot(name(act) + "-1");
		if (act.gesture() != Act.Gesture.PLACE || act == Act.SLIDE_ON) { // and as others see it
			BellumPictures.camera = new double[] {23.7, Y + 2.1, 22.2, 112, 24};
			context.takeScreenshot(name(act) + "-2");
			BellumPictures.camera = null;
		}
	}

	private static void work(ClientGameTestContext context, Act act) {
		var input = context.getInput();
		switch (act.gesture()) {
			case CRANK -> {
				double angle = 0;
				turn(context, act, 0);
				input.holdMouse(0);
				for (int i = 1; now(context) == act && i < 400; i++) {
					angle += 0.09;
					turn(context, act, angle);
					context.waitTick();
					if (i == (int) (act.times() / 0.09 * 0.6)) {
						pictures(context, act);
					}
				}
				input.releaseMouse(0);
			}
			case STROKE -> {
				double phase = 0;
				boolean held = false;
				for (int i = 1; now(context) == act && i < 500; i++) {
					double s = 0.5 - 0.5 * Math.cos(phase);
					phase += 0.35;
					double done = Math.min(1, phase / (2 * Math.PI) / act.times());
					switch (act) {
						case BRUSH_BARREL -> point(context, 558 - 102 * s, 77, 191.6);
						case BRUSH_SLIDE -> point(context, 662 - 120 * s, 41, 108);
						case BRUSH_FRAME -> point(context, 652 - 120 * s, 39, 184);
						case RIFLE -> point(context, 408 + 112 * s, 77, 194);
						case SAW -> point(context, 395, 120 - 36 * done, 338 - 98 * s);
						case FILE_SLIDE -> point(context, 395 - 180 * done, 101, 338 - 98 * s);
						case FILE_FRAME -> point(context, 427 - 193 * done, done < 0.35 ? 90 : done < 0.62 ? 108 : 178, 338 - 98 * s);
						default -> point(context, 363 - 68 * done, 162, 338 - 98 * s);
					}
					if (!held) {
						input.holdMouse(0);
						held = true;
					}
					context.waitTick();
					if (i == (int) (act.times() * 2 * Math.PI / 0.35 * 0.55)) {
						pictures(context, act);
					}
				}
				input.releaseMouse(0);
			}
			case TAP -> {
				for (int i = 0; now(context) == act && i < 12; i++) {
					if (act == Act.OIL) {
						double[][] spots = {{440, 34, 183}, {545, 34, 183}, {450, 35, 117}, {545, 35, 117}};
						double[] spot = spots[Math.min(i, 3)];
						point(context, spot[0], spot[1], spot[2]);
					} else point(context, 552 + (act == Act.TRIGGER_PIN ? -3 : 14), 33 + 16 * (1 - Math.min(1, i / 3.0)), 187);
					context.waitTicks(3);
					input.pressMouse(0);
					context.waitTicks(6);
					if (i == 0) {
						pictures(context, act);
					}
				}
			}
			case PLACE -> {
				double[][] way = switch (act) { // hand, target and what comes before it
					case TRIGGER -> new double[][] {{480, 19, 66}, {515, 19, 198}};
					case HAMMER -> new double[][] {{520, 19, 66}, {583, 19, 167}};
					case MAGAZINE_OUT -> new double[][] {{574, 42, 289}, {594, 42, 362}, {638, 42, 293}};
					case SLIDE_OFF -> new double[][] {{545, 46, 164}, {508, 46, 164}, {545, 46, 112}};
					case SPRING_OUT -> new double[][] {{498, 38, 122}, {484, 38, 270}};
					case BARREL_OUT -> new double[][] {{529, 38, 112}, {515, 38, 242}};
					case FIT_BARREL, BARREL_IN -> new double[][] {{515, 38, 242}, {529, 38, 112}};
					case FIT_SPRING, SPRING_IN -> new double[][] {{484, 38, 270}, {498, 38, 122}};
					case SLIDE_ON, SLIDE_BACK -> new double[][] {{545, 46, 112}, {511, 46, 164}, {552, 46, 164}};
					case GRIPS -> new double[][] {{646, 48, 172}, {580, 48, 269}};
					default -> new double[][] {{638, 42, 285}, {593, 42, 352}, {572, 42, 275}};
				};
				double[] from = way[0];
				point(context, from[0], from[1], from[2]);
				context.waitTick();
				input.holdMouse(0);
				for (int leg = 1; leg < way.length; leg++) {
					for (int i = 1; i <= 12; i++) {
						double by = i / 12.0;
						point(context, from[0] + (way[leg][0] - from[0]) * by, from[1], from[2] + (way[leg][2] - from[2]) * by);
						context.waitTick();
						if (i == 7 && leg == way.length - 1) {
							pictures(context, act);
						}
					}
					context.waitTicks(3);
					from = way[leg];
				}
				context.waitTicks(8);
				input.releaseMouse(0);
			}
		}
	}

	private static void turn(ClientGameTestContext context, Act act, double turns) {
		double angle = turns * 2 * Math.PI;
		double sin = Math.sin(angle);
		double cos = Math.cos(angle);
		switch (act) {
			case DRILL -> point(context, 95 + 50 * sin, 262 + 50 * cos, 238);
			case SPRING -> point(context, 418, 105 + 36 * cos, 190 - 36 * sin);
			default -> {
				boolean second = turns >= act.times() / 2.0;
				point(context, (second ? 574.7 : 556) + 30 * sin, 130, (second ? 268.8 : 199.3) - 30 * cos);
			}
		}
	}
}
