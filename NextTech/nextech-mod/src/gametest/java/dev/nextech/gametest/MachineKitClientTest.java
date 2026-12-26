package dev.nextech.gametest;

import dev.nextech.client.BuildMenuScreen;
import dev.nextech.client.GuideScreen;
import dev.nextech.client.HandWork;
import dev.nextech.mod.api.machine.Fastening;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachineSize;
import dev.nextech.mod.api.machine.MachineTank;
import dev.nextech.mod.content.diesel.DieselContent;
import dev.nextech.mod.content.diesel.DieselGeneratorBlockEntity;
import dev.nextech.mod.content.kit.Assembly;
import dev.nextech.mod.content.kit.KitContent;
import dev.nextech.mod.content.kit.MachineKitMenu;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * A player builds the diesel generator, starts it, and looks at a hundred of them. {@code NEXTECH_CLIENT_ONLY=machinekit}; one part of it with
 * {@code NEXTECH_KIT_PART}: {@code guide}, {@code build}, {@code finish} (its second half), {@code sites}, {@code looks}, {@code bench} or {@code crowd}.
 */
public final class MachineKitClientTest implements FabricClientGameTest {
	private static final int Y = -60;

	private static boolean part(String name) {
		return System.getenv("NEXTECH_KIT_PART") == null || name.equals(System.getenv("NEXTECH_KIT_PART"));
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null
				|| System.getenv("NEXTECH_CLIENT_ONLY") != null && !"machinekit".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			for (String c : new String[] {"gamerule doDaylightCycle false", "gamerule sendCommandFeedback false", "time set noon", "gamemode survival @a", "fill -40 " + (Y - 1) + " -40 40 " + (Y - 1) + " 40 smooth_stone",
					"fill -12 " + Y + " -12 12 " + (Y + 6) + " 12 air", "tp @p 0.5 " + Y + " 0.5", "item replace entity @p hotbar.0 with nextech:machine_frame 12",
					"item replace entity @p hotbar.1 with nextech:iron_plate 6"}) {
				server.runCommand(c);
			}
			world.getClientWorld().waitForChunksRender();
			BlockPos at = new BlockPos(0, Y, 3);
			server.runCommand("fill 0 " + Y + " 3 2 " + (Y + 1) + " 4 nextech:machine_frame");
			server.runCommand("setblock 1 " + (Y + 1) + " 3 air");
			if (part("guide")) {
				frames(context, server, at);
			}
			server.runCommand("fill 0 " + Y + " 3 2 " + (Y + 1) + " 4 nextech:machine_frame");
			if (part("build")) {
				build(context, server, at, System.getenv("NEXTECH_KIT_PART") != null, false);
			}
			if ("finish".equals(System.getenv("NEXTECH_KIT_PART"))) {
				build(context, server, at, false, true);
			}
			if (part("sites")) {
				sites(context, server);
			}
			if (part("looks")) {
				looks(context, server, at);
			}
			if (part("bench")) {
				bench(context, server);
			}
			if (part("crowd")) {
				crowd(context, server);
			}
		}
	}

	private static void frames(ClientGameTestContext context, TestServerContext server, BlockPos at) {
		look(context, server, (at.getX() + 1.5) + " " + Y + " " + (at.getZ() - 2.2) + " 0 18");
		slot(context, 1);
		choose(context, "Diesel Generator");
		context.takeScreenshot("nextech-kit-1-what-it-says");
		check(server.computeOnServer(s -> s.overworld().getBlockState(at).is(KitContent.FRAME)), "not without all frames");
		server.runCommand("setblock 1 " + (Y + 1) + " 3 nextech:machine_frame");
		slot(context, 8);
		context.waitTicks(50);
		context.takeScreenshot("nextech-kit-1-frames");
		guide(context);
		menu(context, server);
	}

	/** On the frames that are aimed at: the menu, the card, and the button that begins it there. */
	private static void choose(ClientGameTestContext context, String name) {
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(10);
		check(context.computeOnClient(c -> c.screen instanceof BuildMenuScreen), "a frame opens the menu");
		card(context, name);
		context.clickScreenButton("Build it here");
		context.waitTicks(6);
		check(context.computeOnClient(c -> c.screen == null), "and back in the world");
	}

	/** Clicks a card of the build menu with the mouse. */
	static void card(ClientGameTestContext context, String name) {
		context.runOnClient(c -> { // brings it into view
			for (int i = 0; i < 40; i++) {
				var card = widget(c, name);
				if (card.getY() >= 24 && card.getY() + 40 < c.getWindow().getGuiScaledHeight()) {
					return;
				}
				c.screen.mouseScrolled(0, 0, 0, card.getY() < 24 ? 1 : -1);
			}
		});
		double[] at = context.computeOnClient(c -> {
			var b = widget(c, name);
			return new double[] {(b.getX() + 40) * c.getWindow().getGuiScale(), (b.getY() + 30) * c.getWindow().getGuiScale()};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(3);
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
		check(context.computeOnClient(c -> c.screen instanceof GuideScreen g && g.subject().equals(name)), "a click opens the guide to " + name);
	}

	private static AbstractWidget widget(net.minecraft.client.Minecraft c, String name) {
		return c.screen.children().stream().filter(w -> w instanceof AbstractWidget b && b.getMessage().getString().equals(name)).map(w -> (AbstractWidget) w).findFirst().orElseThrow();
	}

	/** Everything the first versions of a plan's pieces take goes into the player's inventory. */
	private static void materials(TestServerContext server, String kit) {
		server.runOnServer(s -> {
			var plan = s.registryAccess().lookupOrThrow(dev.nextech.mod.api.machine.BuildPlan.KEY).getValue(ResourceLocation.fromNamespaceAndPath("nextech", kit));
			var inventory = s.getPlayerList().getPlayers().getFirst().getInventory();
			plan.steps().stream().filter(step -> !step.optional()).forEach(step -> step.parts().getFirst().needs().forEach(n -> inventory.add(n.shown().copyWithCount(n.count()))));
		});
	}

	private static final int HALF = 10;

	/** The generator by hand; {@code first} and {@code second}: only that half of its pieces, so that both can run side by side. */
	private static void build(ClientGameTestContext context, TestServerContext server, BlockPos at, boolean first, boolean second) {
		server.runCommand("setblock 1 " + (Y + 1) + " 3 nextech:machine_frame");
		server.runCommand("clear @p");
		look(context, server, (at.getX() + 1.5) + " " + Y + " " + (at.getZ() - 2.2) + " 0 18");
		slot(context, 8);
		choose(context, "Diesel Generator");
		check(server.computeOnServer(s -> !machine(s.overworld()).finished()), "the frames are a machine to be built");
		context.takeScreenshot("nextech-kit-2-no-materials");
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(4);
		check(server.computeOnServer(s -> machine(s.overworld()).nextStep().orElseThrow().id().equals("block")), "nothing goes in without materials");
		materials(server, "diesel_generator");
		context.waitTicks(4);
		context.takeScreenshot("nextech-kit-2-where-the-block-goes");
		Set<Fastening> played = new TreeSet<>();
		List<String> steps = server.computeOnServer(s -> machine(s.overworld()).plan().steps().stream().map(dev.nextech.mod.api.machine.BuildPlan.Step::id).toList());
		if (second) {
			server.runOnServer(s -> {
				var inventory = s.getPlayerList().getPlayers().getFirst().getInventory();
				for (int i = 0; i < HALF; i++) {
					dev.nextech.mod.content.kit.Materials.take(inventory, machine(s.overworld()).nextStep().orElseThrow().parts().getFirst().needs());
					machine(s.overworld()).addNext();
				}
			});
			context.waitTicks(30);
		}
		for (int i = second ? HALF : 0; i < (first ? HALF : steps.size()); i++) {
			String step = steps.get(i);
			piece(context, server, step, played, i == 4);
			if (i % 3 == 0) {
				context.takeScreenshot(String.format("nextech-kit-4-with-%02d-%s", i, step));
			}
		}
		if (first) {
			check(played.size() >= 4, "many kinds of work were done by hand: " + played);
			return;
		}
		check(server.computeOnServer(s -> machine(s.overworld()).finished()), "a player finished it by hand");
		check(server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getInventory().isEmpty()), "all materials are used up, none too many");
		context.takeScreenshot("nextech-kit-5-finished");

		server.runCommand("setblock " + (at.getX() - 1) + " " + Y + " " + at.getZ() + " nextech:battery");
		server.runOnServer(s -> fuel(s.overworld(), at, 8000));
		context.waitTicks(60);
		check(context.computeOnClient(c -> c.level.getBlockEntity(at) instanceof MachineKitBlockEntity m && m.running() && m.finished()), "the player sees it run");
		context.takeScreenshot("nextech-kit-6-running");
		look(context, server, (at.getX() + 5) + " " + (Y + 1) + " " + (at.getZ() - 1.6) + " 52 28");
		context.takeScreenshot("nextech-kit-7-engine-side");
		look(context, server, (at.getX() + 1.5) + " " + (Y + 1) + " " + (at.getZ() + 4.6) + " 180 28");
		context.takeScreenshot("nextech-kit-7-back");
		look(context, server, (at.getX() + 1.5) + " " + Y + " " + (at.getZ() - 2.2) + " 0 18");
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(10);
		check(context.computeOnClient(c -> c.screen instanceof AbstractContainerScreen<?> s && s.getMenu() instanceof MachineKitMenu m && m.view().parts().size() == 2 && m.view().running()), "its screen shows the pieces that can be better, and that it runs");
		context.takeScreenshot("nextech-kit-8-screen");
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitTicks(5);
		server.runCommand("item replace entity @p hotbar.7 with nextech:turbocharger");
		server.runCommand("item replace entity @p hotbar.6 with nextech:bolts 8");
		slot(context, 7);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(server.computeOnServer(s -> machine(s.overworld()).loose().isPresent()), "the turbocharger is in, but loose");
		fasten(context, server, "turbo", played, false);
		check(server.computeOnServer(s -> machine(s.overworld()).finished()), "and holds");
		context.takeScreenshot("nextech-kit-9-turbo");
		check(context.computeOnClient(c -> ((MachineKitBlockEntity) c.level.getBlockEntity(at)).part("cover").orElseThrow().stats().get("output")) == 2048, "the player sees the better piece");
	}

	/** Puts the next piece in and fastens it. */
	private static void piece(ClientGameTestContext context, TestServerContext server, String step, Set<Fastening> played, boolean slowly) {
		context.runOnClient(c -> c.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, c.level.getBlockEntity(AIMED) instanceof MachineKitBlockEntity m ? m.middle() : Vec3.atCenterOf(AIMED)));
		context.waitTicks(2);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		long began = System.nanoTime();
		fasten(context, server, step, played, slowly);
		System.out.printf("MACHINEKIT %s fastened in %.1f s%n", step, (System.nanoTime() - began) / 1e9);
	}

	/** Works at every spot of the loose piece as a player does: looks at it and uses the use key; or only holds the key somewhere on the machine. */
	private static void fasten(ClientGameTestContext context, TestServerContext server, String step, Set<Fastening> played, boolean slowly) {
		Fastening kind = context.computeOnClient(c -> HandWork.machine() == null ? null : HandWork.machine().loose().orElseThrow().fasten());
		check(kind != null, "there is work to do at " + step);
		int spots = context.computeOnClient(c -> HandWork.machine().loose().orElseThrow().work());
		boolean first = played.add(kind);
		if (slowly) {
			context.runOnClient(c -> c.player.setXRot(35));
			context.waitTicks(2);
			context.getInput().holdKey(options -> options.keyUse);
			context.waitTicks(20);
			context.takeScreenshot("nextech-kit-17-slowly");
			context.waitTicks(40 * spots);
			context.getInput().releaseKey(options -> options.keyUse);
			context.runOnClient(c -> c.player.setXRot(18));
		}
		for (int i = 0; i < spots && !slowly; i++) {
			int spot = i;
			aim(context, spot, false);
			context.waitTicks(2);
			check(context.computeOnClient(c -> HandWork.aimed()) == spot, step + ": spot " + spot + " is aimed at, not " + context.computeOnClient(c -> HandWork.aimed()));
			if (first && i == 0) {
				context.takeScreenshot("nextech-kit-17-" + kind.name().toLowerCase(java.util.Locale.ROOT) + "-begins");
			}
			if (kind == Fastening.HAMMER) {
				for (int blow = 0; blow < 4 && context.computeOnClient(c -> HandWork.machine() != null && !HandWork.machine().worked(spot)); blow++) {
					context.waitFor(c -> HandWork.strong());
					context.getInput().pressKey(options -> options.keyUse);
					if (first && i == 0 && blow == 0) {
						context.takeScreenshot("nextech-kit-17-hammer");
					}
					context.waitTicks(6);
					if (first && i == 0 && blow == 0) {
						context.takeScreenshot("nextech-kit-17-hammer-lifted");
					}
				}
			} else {
				context.getInput().holdKey(options -> options.keyUse);
				for (int t = 0; t < 30 && context.computeOnClient(c -> HandWork.machine() != null && !HandWork.machine().worked(spot)); t++) {
					if (kind == Fastening.WELD || kind != Fastening.BOLTS && t >= 4) {
						aim(context, spot, true);
					}
					context.waitTick();
					if (first && i == 0 && t == 7) {
						context.takeScreenshot("nextech-kit-17-" + kind.name().toLowerCase(java.util.Locale.ROOT));
					}
					if (kind != Fastening.WELD && kind != Fastening.BOLTS && t == 12) {
						break;
					}
				}
				context.getInput().releaseKey(options -> options.keyUse);
			}
			context.waitTicks(4);
		}
		context.waitTicks(4);
		check(server.computeOnServer(s -> !(s.overworld().getBlockEntity(AIMED) instanceof MachineKitBlockEntity m) || m.loose().isEmpty()), step + " holds (" + kind + (slowly ? ", slowly)" : ")"));
	}

	/** The machine that is worked at in all scenes. */
	private static final BlockPos AIMED = new BlockPos(0, Y, 3);

	private static void aim(ClientGameTestContext context, int spot, boolean end) {
		context.runOnClient(c -> {
			Vec3 at = HandWork.target(spot, end);
			if (at != null) {
				c.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, at);
			}
		});
	}

	private static dev.nextech.mod.content.workbench.WorkbenchBlockEntity benchAt(net.minecraft.world.level.Level level) {
		return (dev.nextech.mod.content.workbench.WorkbenchBlockEntity) level.getBlockEntity(AIMED);
	}

	private static void click(ClientGameTestContext context, int x, int y) {
		double scale = context.computeOnClient(c -> (double) c.getWindow().getGuiScale());
		int left = context.computeOnClient(c -> (c.getWindow().getGuiScaledWidth() - 248) / 2);
		int top = context.computeOnClient(c -> (c.getWindow().getGuiScaledHeight() - 228) / 2);
		context.getInput().setCursorPos((left + x) * scale, (top + y) * scale);
		context.waitTicks(3);
		context.takeScreenshot("nextech-bench-tip-" + x + "-" + y);
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(6);
	}

	/** The workbench by hand: built, an upgrade mounted in its screen, something made by hand, and all its stations at work. */
	private static void bench(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("fill 0 " + Y + " 3 2 " + (Y + 1) + " 4 air");
		server.runCommand("clear @p");
		server.runCommand("fill 0 " + Y + " 3 1 " + (Y + 1) + " 3 nextech:machine_frame");
		String front = "1.0 " + Y + " 1.2 0 28";
		look(context, server, front);
		slot(context, 8);
		choose(context, "Workbench");
		materials(server, "workbench");
		context.waitTicks(4);
		for (String step : List.of("shelf", "top", "cabinet", "back", "lamp")) {
			piece(context, server, step, new TreeSet<>(Arrays.asList(Fastening.values())), false);
			context.takeScreenshot("nextech-bench-1-" + step);
		}
		check(server.computeOnServer(s -> benchAt(s.overworld()).finished()), "a player finished it by hand");
		server.runCommand("clear @p"); // the upgrades' materials
		for (String give : new String[] {"iron_ingot 64", "copper_ingot 32", "gold_nugget 16", "redstone 32"}) {
			server.runCommand("give @p minecraft:" + give);
		}
		for (String give : new String[] {"engine_piston 2", "iron_plate 3", "bolts 2"}) {
			server.runCommand("give @p nextech:" + give);
		}
		server.runCommand("give @p iron_block");
		look(context, server, front);
		slot(context, 8);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(12);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.WorkbenchScreen), "its screen opens");
		context.takeScreenshot("nextech-bench-2-screen");
		click(context, 17, 85); // the first upgrade: the press
		check(context.computeOnClient(c -> c.screen == null), "the press is to be fastened now");
		context.waitTicks(20);
		fasten(context, server, "press", new TreeSet<>(Arrays.asList(Fastening.values())), false);
		check(server.computeOnServer(s -> benchAt(s.overworld()).has("press")), "the press is mounted by hand");
		look(context, server, front);
		context.takeScreenshot("nextech-bench-3-press");
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(12);
		int piston = context.computeOnClient(c -> {
			var menu = (dev.nextech.mod.content.workbench.WorkbenchMenu) ((AbstractContainerScreen<?>) c.screen).getMenu();
			return menu.recipes().stream().map(e -> e.id().getPath()).toList().indexOf("workbench/engine_piston");
		});
		click(context, 9 + 18 * (piston % 5) + 8, 19 + 18 * (piston / 5) + 8);
		context.takeScreenshot("nextech-bench-4-chosen");
		click(context, 223, 65); // Make
		check(context.computeOnClient(c -> c.screen == null) && server.computeOnServer(s -> benchAt(s.overworld()).stages().size() >= 2), "what it needs is made first");
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(12);
		context.takeScreenshot("nextech-bench-5-by-hand");
		for (int i = 0; i < 40 && server.computeOnServer(s -> !benchAt(s.overworld()).stages().isEmpty()); i++) {
			context.waitTicks(5);
		}
		context.waitTicks(10);
		context.getInput().releaseKey(options -> options.keyUse);
		check(context.computeOnClient(c -> c.screen == null && c.player.getInventory().countItem(BuiltInRegistries.ITEM.getValue(ResourceLocation.parse("nextech:engine_piston"))) == 2), "two pistons are in the pocket, and no screen in the way");
		// every station at work: ordered on the server, worked at by hand
		server.runOnServer(s -> List.of("winder", "soldering", "motor", "drawers").forEach(u -> benchAt(s.overworld()).change(u, "basic")));
		context.waitTicks(25);
		context.takeScreenshot("nextech-bench-6-all");
		for (String make : new String[] {"iron_plate", "copper_wire", "circuit_board"}) {
			server.runOnServer(s -> benchAt(s.overworld()).order(s.getPlayerList().getPlayers().getFirst(), ResourceLocation.parse("nextech:workbench/" + make), 4));
			context.getInput().holdKey(options -> options.keyUse);
			String station = make.equals("iron_plate") ? "press" : make.equals("copper_wire") ? "winder" : "soldering";
			for (int i = 0; i < 100 && context.computeOnClient(c -> !benchAt(c.level).scene().station().equals(station)); i++) {
				context.waitTick();
			}
			for (int i = 0; i < 60 && context.computeOnClient(c -> benchAt(c.level).shown(0) < 0.3f); i++) {
				context.waitTick();
			}
			context.takeScreenshot("nextech-bench-7-" + station + "-begins");
			for (int i = 0; i < 60 && context.computeOnClient(c -> benchAt(c.level).scene().station().equals(station) && benchAt(c.level).shown(0) < 0.8f); i++) {
				context.waitTick();
			}
			context.takeScreenshot("nextech-bench-7-" + station + "-ends");
			context.waitTicks(80);
			context.getInput().releaseKey(options -> options.keyUse);
			check(server.computeOnServer(s -> benchAt(s.overworld()).stages().isEmpty()), make + " is made");
			context.waitTicks(20);
		}
		look(context, server, "3.6 " + (Y + 1) + " 1.6 40 35");
		context.takeScreenshot("nextech-bench-8-side");
		look(context, server, front);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(12);
		context.takeScreenshot("nextech-bench-9-screen");
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitTicks(5);
	}

	/** A solar panel by hand in one frame; every block's site half built; and what others see. */
	private static void sites(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("fill 0 " + Y + " 3 2 " + (Y + 1) + " 4 air");
		server.runCommand("clear @p");
		String[] names = {"solar_panel", "battery"};
		String[] shown = {"Solar Panel", "Battery"};
		for (int n = 0; n < 2; n++) {
			server.runCommand("setblock 0 " + Y + " 3 nextech:machine_frame");
			look(context, server, "0.5 " + Y + " 1.4 0 45");
			slot(context, 8);
			choose(context, shown[n]);
			materials(server, names[n] + "_site");
			context.waitTicks(4);
			String site = names[n] + "_site";
			List<String> steps = server.computeOnServer(s -> ((MachineKitBlockEntity) s.overworld().getBlockEntity(AIMED)).plan().steps().stream().map(dev.nextech.mod.api.machine.BuildPlan.Step::id).toList());
			check(!steps.isEmpty(), site + " has steps");
			for (String step : steps) {
				piece(context, server, step, new TreeSet<>(Arrays.asList(Fastening.values())), false);
				context.takeScreenshot("nextech-kit-21-" + names[n] + "-" + step);
			}
			String name = names[n];
			check(server.computeOnServer(s -> BuiltInRegistries.BLOCK.getKey(s.overworld().getBlockState(AIMED).getBlock()).getPath()).equals(name), "it is a " + name + " now");
			check(server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getInventory().isEmpty()), "and all materials are used up");
		}
		String[] all = {"melter", "mixer", "bottler", "crusher", "electric_furnace", "solar_panel", "battery", "generator"};
		server.runOnServer(s -> {
			for (int i = 0; i < all.length; i++) {
				BlockPos half = new BlockPos(20 + i % 4 * 2, Y, 6 + i / 4 * 3);
				s.overworld().setBlockAndUpdate(half, BuiltInRegistries.BLOCK.getValue(ResourceLocation.fromNamespaceAndPath("nextech", all[i] + "_site")).defaultBlockState());
				MachineKitBlockEntity site = (MachineKitBlockEntity) s.overworld().getBlockEntity(half);
				for (int k = 0; k < site.plan().steps().size() / 2 + 1; k++) {
					site.addNext();
				}
				s.overworld().setBlockAndUpdate(half.above(3), BuiltInRegistries.BLOCK.getValue(ResourceLocation.fromNamespaceAndPath("nextech", all[i])).defaultBlockState());
			}
		});
		look(context, server, "23.5 " + (Y + 3) + " 2 0 35");
		context.waitTicks(30);
		context.takeScreenshot("nextech-kit-21-all-half-built");
	}

	private static void looks(ClientGameTestContext context, TestServerContext server, BlockPos at) {
		server.runCommand("fill -1 " + Y + " 3 2 " + (Y + 1) + " 4 air");
		server.runCommand("setblock 0 " + Y + " 3 nextech:diesel_generator");
		server.runOnServer(s -> build(s.overworld(), at));
		look(context, server, (at.getX() + 1.5) + " " + Y + " " + (at.getZ() - 2.2) + " 0 18");
		panels(context, server, at);
		workers(context, server, at);

		// every direction
		slot(context, 8);
		String[] facings = {"north", "east", "south", "west"};
		for (int i = 0; i < 4; i++) {
			server.runCommand("setblock " + (-30 + i * 6) + " " + Y + " 12 nextech:diesel_generator[facing=" + facings[i] + "]");
		}
		server.runOnServer(s -> {
			for (int i = 0; i < 4; i++) {
				build(s.overworld(), new BlockPos(-30 + i * 6, Y, 12));
			}
		});
		server.runOnServer(s -> { // a panel on every place of the front, the left side and the top
			for (int i = 0; i < 4; i++) {
				MachineKitBlockEntity machine = (MachineKitBlockEntity) s.overworld().getBlockEntity(new BlockPos(-30 + i * 6, Y, 12));
				cover(machine, Direction.NORTH, "machine_panel");
				cover(machine, Direction.WEST, "vented_panel");
				cover(machine, Direction.UP, "machine_panel");
			}
		});
		look(context, server, "-20 " + (Y + 5) + " 3 0 35");
		context.waitTicks(40);
		context.takeScreenshot("nextech-kit-10-directions");
	}

	/** Panels in the hand, on the machine, and off again. */
	private static void panels(ClientGameTestContext context, TestServerContext server, BlockPos at) {
		server.runCommand("item replace entity @p hotbar.1 with nextech:machine_panel 32");
		server.runCommand("item replace entity @p hotbar.2 with nextech:vented_panel 32");
		slot(context, 1);
		context.waitTicks(6);
		context.takeScreenshot("nextech-kit-18-panel-in-hand");
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(4);
		context.takeScreenshot("nextech-kit-18-panel-goes-on");
		context.waitTicks(16);
		check(server.computeOnServer(s -> machine(s.overworld()).panels().size()) == 1 && context.computeOnClient(c -> ((MachineKitBlockEntity) c.level.getBlockEntity(at)).panels().size()) == 1, "one panel is on");
		slot(context, 8);
		context.takeScreenshot("nextech-kit-18-one-panel");
		context.getInput().holdKey(options -> options.keyShift);
		context.waitTicks(3);
		context.getInput().pressKey(options -> options.keyUse);
		context.getInput().releaseKey(options -> options.keyShift);
		context.waitTicks(4);
		check(context.computeOnClient(c -> ((MachineKitBlockEntity) c.level.getBlockEntity(at)).panels().isEmpty()), "and off again");
		server.runOnServer(s -> {
			cover(machine(s.overworld()), Direction.NORTH, "machine_panel");
			cover(machine(s.overworld()), Direction.WEST, "vented_panel");
			cover(machine(s.overworld()), Direction.EAST, "vented_panel");
			cover(machine(s.overworld()), Direction.UP, "machine_panel");
		});
		look(context, server, (at.getX() + 5.5) + " " + Y + " " + (at.getZ() - 2.6) + " 45 14");
		context.waitTicks(10);
		context.takeScreenshot("nextech-kit-18-covered");
		look(context, server, (at.getX() - 2.5) + " " + (Y + 1) + " " + (at.getZ() - 2.6) + " -45 25");
		context.takeScreenshot("nextech-kit-18-covered-other-side");
	}

	private static void cover(MachineKitBlockEntity machine, Direction side, String panel) {
		MachineSize size = machine.kit().size();
		for (BlockPos cell : BlockPos.betweenClosed(0, 0, 0, size.width() - 1, size.height() - 1, size.depth() - 1)) {
			if (!size.contains(cell.relative(side))) {
				machine.setPanel(cell.immutable(), side, item(panel));
			}
		}
	}

	/** How others see players at work: mannequins, which are drawn as players are. */
	private static void workers(ClientGameTestContext context, TestServerContext server, BlockPos at) {
		server.runOnServer(s -> {
			Fastening[] kinds = {Fastening.BOLTS, Fastening.HAMMER, Fastening.WELD, Fastening.PIPES};
			double[] heights = {1.4, 1.3, 0.5, 1.2};
			for (int i = 0; i < 4; i++) {
				var worker = EntityType.MANNEQUIN.create(s.overworld(), EntitySpawnReason.COMMAND);
				Vec3 stands = new Vec3(-8.5 + i * 2.2, Y, 9.2);
				worker.snapTo(stands.x, stands.y, stands.z, 90, 0);
				worker.setNoGravity(true);
				s.overworld().addFreshEntity(worker);
				worker.setAttached(Assembly.WORK, new Assembly.Work(at, stands.add(0.2, heights[i], 0.9), kinds[i], s.overworld().getGameTime(), 0));
			}
			for (int x = -9; x <= -2; x++) {
				s.overworld().setBlockAndUpdate(new BlockPos(x, Y, 10), KitContent.FRAME.defaultBlockState());
				s.overworld().setBlockAndUpdate(new BlockPos(x, Y + 1, 10), KitContent.FRAME.defaultBlockState());
			}
		});
		slot(context, 8);
		look(context, server, "-5.2 " + Y + " 5.6 0 8");
		context.takeScreenshot("nextech-kit-19-workers-push");
		context.waitTicks(16);
		for (int i = 0; i < 3; i++) {
			context.takeScreenshot("nextech-kit-19-workers-" + i);
			context.waitTicks(4);
		}
		look(context, server, "-10.4 " + Y + " 7.2 -58 12");
		context.takeScreenshot("nextech-kit-19-workers-side");
		String[] kinds = {"bolts", "hammer", "weld"};
		for (int i = 0; i < 3; i++) {
			look(context, server, (-8.5 + i * 2.2 - 1.5) + " " + Y + " " + (8.6) + " -65 15");
			context.takeScreenshot("nextech-kit-19-worker-" + kinds[i]);
			context.waitTicks(5);
			context.takeScreenshot("nextech-kit-19-worker-" + kinds[i] + "-later");
		}
		server.runCommand("kill @e[type=minecraft:mannequin]");
	}

	/** Holds the forward key on the engine in the inventory, and watches the film. */
	private static void guide(ClientGameTestContext context) {
		context.getInput().pressKey(options -> options.keyInventory);
		context.waitTicks(3);
		double[] slot = context.computeOnClient(c -> {
			double scale = c.getWindow().getGuiScale();
			return new double[] {((c.getWindow().getGuiScaledWidth() - 176) / 2 + 8 + 18 + 8) * scale, ((c.getWindow().getGuiScaledHeight() - 166) / 2 + 142 + 8) * scale};
		});
		context.getInput().setCursorPos(slot[0], slot[1]);
		context.waitTicks(3);
		context.takeScreenshot("nextech-kit-12-tooltip");
		context.getInput().holdKeyFor(options -> options.keyUp, 14);
		context.waitTicks(2);
		check(context.computeOnClient(c -> c.screen instanceof BuildMenuScreen), "plates are for many things: a menu");
		card(context, "Diesel Generator");
		check(context.computeOnClient(c -> c.screen instanceof GuideScreen g && g.playing() && g.chapters() > 20), "the guide opens and plays");
		context.waitTicks(35);
		context.takeScreenshot("nextech-kit-13-guide-frames");
		context.getInput().pressKey(GLFW.GLFW_KEY_SPACE);
		int chapters = context.computeOnClient(c -> ((GuideScreen) c.screen).chapters());
		for (int i = 1; i < chapters; i++) {
			context.getInput().pressKey(GLFW.GLFW_KEY_RIGHT);
			context.waitTicks(1);
			int now = i;
			check(context.computeOnClient(c -> c.screen instanceof GuideScreen g && !g.playing() && g.chapter() == now), "chapter " + i);
			if (i % 5 != 1 && i < chapters - 2) {
				continue;
			}
			context.getInput().pressKey(GLFW.GLFW_KEY_SPACE);
			context.waitTicks(30);
			context.takeScreenshot("nextech-kit-13-guide-" + i);
			context.getInput().pressKey(GLFW.GLFW_KEY_SPACE);
			context.waitTicks(1);
		}
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitTicks(3);
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitTicks(3);
		check(context.computeOnClient(c -> c.screen instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen), "Escape leads back to the inventory");
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitTicks(3);
	}

	/** Empty hands on a frame: the menu; its cards, the mouse in the guide, and where the frames go. */
	private static void menu(ClientGameTestContext context, TestServerContext server) {
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof BuildMenuScreen m && m.count() == 13), "the menu shows two machines, eight blocks and three ideas");
		context.getInput().setCursorPos(1, 1);
		context.waitTicks(3);
		context.takeScreenshot("nextech-kit-14-menu");
		String[] names = {"Diesel Generator", "Magma Cream Tower", "Quad Generator", "Solar Roof"};
		for (int i = 0; i < names.length; i++) {
			String name = names[i];
			card(context, name);
			if (i > 0) {
				// the bar, near its end: finished
				double[] bar = context.computeOnClient(c -> new double[] {(c.getWindow().getGuiScaledWidth() / 2.0 + 60) * c.getWindow().getGuiScale(), (c.getWindow().getGuiScaledHeight() - 30) * c.getWindow().getGuiScale()});
				context.waitTicks(20);
				context.getInput().setCursorPos(bar[0], bar[1]);
				context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
				context.waitTicks(2);
				check(context.computeOnClient(c -> c.screen instanceof GuideScreen g && g.chapter() > 0), "a click on the bar winds the film");
				context.waitTicks(25);
				context.takeScreenshot("nextech-kit-15-" + name.toLowerCase(java.util.Locale.ROOT).replace(' ', '-'));
			}
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(2);
			check(context.computeOnClient(c -> c.screen instanceof BuildMenuScreen), "Escape leads back to the menu");
		}
		// where the frames go
		card(context, "Diesel Generator");
		context.clickScreenButton("Show me where");
		context.waitTicks(3);
		check(context.computeOnClient(c -> c.screen == null && dev.nextech.client.KitSite.missing() == -1), "back in the world, nothing shown with empty hands");
		look(context, server, "-5.5 " + Y + " -3.5 90 30");
		slot(context, 0);
		context.waitTicks(3);
		check(context.computeOnClient(c -> dev.nextech.client.KitSite.missing()) == 12, "all twelve frames are shown");
		context.takeScreenshot("nextech-kit-16-where");
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(4);
		check(context.computeOnClient(c -> dev.nextech.client.KitSite.missing()) == 11, "one is placed, eleven are left");
		context.takeScreenshot("nextech-kit-16-where-next");
		server.runCommand("fill -12 " + Y + " -8 -1 " + (Y + 3) + " 1 air");
		server.runCommand("item replace entity @p hotbar.0 with nextech:machine_frame 12");
		look(context, server, "1.5 " + Y + " 0.8 0 18");
		context.waitTicks(3);
		check(context.computeOnClient(c -> dev.nextech.client.KitSite.missing()) == -1, "nothing more to show when all frames are there");
		slot(context, 8);
	}

	/** A hundred running generators in view: what a picture costs with and without them. */
	private static void crowd(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("fill -40 " + Y + " -40 40 " + (Y + 8) + " -8 air");
		look(context, server, "-0.5 " + (Y + 14) + " 0 180 35");
		context.waitTicks(40);
		double without = frame(context);
		double tickWithout = server.computeOnServer(s -> s.getAverageTickTimeNanos() / 1e6);
		server.runOnServer(s -> {
			for (int i = 0; i < 100; i++) {
				BlockPos at = new BlockPos(-20 + i % 10 * 4, Y, -10 - i / 10 * 3);
				s.overworld().setBlockAndUpdate(at, DieselContent.GENERATOR.block().defaultBlockState());
				build(s.overworld(), at);
				fuel(s.overworld(), at, 8000);
			}
		});
		context.waitTicks(160); // the average of the last 100 ticks without the building
		check(context.computeOnClient(c -> {
			int runs = 0;
			for (int i = 0; i < 100; i++) {
				runs += c.level.getBlockEntity(new BlockPos(-20 + i % 10 * 4, Y, -10 - i / 10 * 3)) instanceof MachineKitBlockEntity m && m.running() ? 1 : 0;
			}
			return runs;
		}) == 100, "a hundred run");
		double with = frame(context);
		context.takeScreenshot("nextech-kit-11-hundred");
		System.out.printf("MACHINEKIT a picture takes %.2f ms without and %.2f ms with 100 running generators; a server tick %.2f and %.2f ms%n", without, with, tickWithout,
				server.computeOnServer(s -> s.getAverageTickTimeNanos() / 1e6));
	}

	/** The middle one of many pictures, ms of the client's work. */
	private static double frame(ClientGameTestContext context) {
		long[] times = new long[80];
		for (int i = 0; i < times.length; i++) {
			context.waitTick();
			times[i] = context.computeOnClient(c -> c.getFrameTimeNs());
		}
		Arrays.sort(times);
		return times[times.length / 2] / 1e6;
	}

	private static void build(ServerLevel level, BlockPos at) {
		if (level.getBlockEntity(at) instanceof MachineKitBlockEntity machine) {
			machine.complete();
		}
	}

	private static ItemStack item(String name) {
		return new ItemStack(BuiltInRegistries.ITEM.getValue(ResourceLocation.fromNamespaceAndPath("nextech", name)));
	}

	private static void fuel(ServerLevel level, BlockPos at, long mb) {
		try (Transaction transaction = Transaction.openOuter()) {
			FluidStorage.SIDED.find(level, at, null).insert(FluidVariant.of(DieselContent.DIESEL), mb * MachineTank.MB, transaction);
			transaction.commit();
		}
	}

	private static DieselGeneratorBlockEntity machine(ServerLevel level) {
		for (BlockPos pos : BlockPos.betweenClosed(-4, Y, -4, 5, Y, 6)) {
			if (level.getBlockEntity(pos) instanceof DieselGeneratorBlockEntity machine) {
				return machine;
			}
		}
		throw new AssertionError("no frame was placed");
	}

	private static void slot(ClientGameTestContext context, int slot) {
		context.getInput().pressKey(options -> options.keyHotbarSlots[slot]);
		context.waitTicks(2);
	}

	private static void look(ClientGameTestContext context, TestServerContext server, String where) {
		server.runCommand("gamemode " + (where.contains(" " + Y + " ") ? "survival" : "spectator") + " @p"); // a spectator stays in the air
		server.runCommand("tp @p " + where);
		context.waitTicks(6);
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError(what);
		}
	}
}
