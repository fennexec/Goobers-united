package dev.nextech.gametest;

import dev.nextech.client.BuildMenuScreen;
import dev.nextech.client.FastenScreen;
import dev.nextech.client.GuideScreen;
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
import org.joml.Vector2d;
import org.lwjgl.glfw.GLFW;

import java.util.Arrays;
import java.util.List;

/**
 * A player builds the diesel generator, starts it, and looks at a hundred of them. {@code NEXTECH_CLIENT_ONLY=machinekit}; one part of it with
 * {@code NEXTECH_KIT_PART}: {@code guide}, {@code build}, {@code looks} or {@code crowd}.
 */
public final class MachineKitClientTest implements FabricClientGameTest {
	private static final int Y = -60;
	private static final String[] PARTS = {"diesel_engine", "electrical_generator", "drive_shaft", "fuel_line", "exhaust_pipe", "control_panel"};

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
					"item replace entity @p hotbar.7 with nextech:turbo_diesel_engine", "item replace entity @p hotbar.8 with air"}) {
				server.runCommand(c);
			}
			for (int i = 0; i < PARTS.length; i++) {
				server.runCommand("item replace entity @p hotbar." + (i + 1) + " with nextech:" + PARTS[i] + " 2");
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
				build(context, server, at);
			}
			if (part("looks")) {
				looks(context, server, at);
			}
			if (part("crowd")) {
				crowd(context, server);
			}
		}
	}

	private static void frames(ClientGameTestContext context, TestServerContext server, BlockPos at) {
		look(context, server, (at.getX() + 1.5) + " " + Y + " " + (at.getZ() - 2.2) + " 0 18");
		slot(context, 1);
		context.takeScreenshot("nextech-kit-1-a-frame-is-missing");
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(5);
		context.takeScreenshot("nextech-kit-1-what-it-says");
		check(server.computeOnServer(s -> s.overworld().getBlockState(at).is(dev.nextech.mod.content.kit.KitContent.FRAME)), "not without all frames");
		server.runCommand("setblock 1 " + (Y + 1) + " 3 nextech:machine_frame");
		slot(context, 8);
		context.waitTicks(50);
		context.takeScreenshot("nextech-kit-1-frames");
		guide(context);
		menu(context, server);
	}

	private static void build(ClientGameTestContext context, TestServerContext server, BlockPos at) {
		look(context, server, (at.getX() + 1.5) + " " + Y + " " + (at.getZ() - 2.2) + " 0 18");
		slot(context, 1);
		context.takeScreenshot("nextech-kit-2-where-the-engine-goes");
		for (int i = 0; i < PARTS.length; i++) {
			slot(context, i + 1);
			context.waitTicks(4);
			if (i == 4) {
				context.takeScreenshot("nextech-kit-3-next-part-" + PARTS[i]);
			}
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(6);
			if (i < 2) {
				context.takeScreenshot("nextech-kit-3-sliding-" + PARTS[i]);
			}
			context.waitTicks(14);
			fasten(context, PARTS[i]);
			context.waitTicks(10);
			check(server.computeOnServer(s -> machine(s.overworld()).loose().isEmpty()), PARTS[i] + " holds");
			context.takeScreenshot("nextech-kit-4-with-" + PARTS[i]);
		}
		check(server.computeOnServer(s -> machine(s.overworld()).finished()), "a player finished it by hand");
		check(server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getInventory().countItem(item(PARTS[0]).getItem())) == 1, "one of each is used up");
		slot(context, 8);
		context.takeScreenshot("nextech-kit-5-finished");

		server.runCommand("setblock " + (at.getX() - 1) + " " + Y + " " + at.getZ() + " nextech:battery");
		server.runOnServer(s -> fuel(s.overworld(), at, 8000));
		context.waitTicks(60);
		check(context.computeOnClient(c -> c.level.getBlockEntity(at) instanceof MachineKitBlockEntity m && m.running() && m.finished()), "the player sees it run");
		context.takeScreenshot("nextech-kit-6-running");
		context.waitTicks(3);
		context.takeScreenshot("nextech-kit-6-running-b");
		look(context, server, (at.getX() + 5) + " " + (Y + 1) + " " + (at.getZ() - 1.6) + " 52 28");
		context.takeScreenshot("nextech-kit-7-engine-side");
		look(context, server, (at.getX() + 1.5) + " " + (Y + 1) + " " + (at.getZ() + 4.6) + " 180 28");
		context.takeScreenshot("nextech-kit-7-back");
		look(context, server, (at.getX() + 1.5) + " " + Y + " " + (at.getZ() - 2.2) + " 0 18");
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(10);
		check(context.computeOnClient(c -> c.screen instanceof AbstractContainerScreen<?> s && s.getMenu() instanceof MachineKitMenu m && m.view().parts().size() == 6 && m.view().running()), "its screen shows its parts and that it runs");
		context.takeScreenshot("nextech-kit-8-screen");
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitTicks(5);
		slot(context, 7);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(24);
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen == null) && server.computeOnServer(s -> machine(s.overworld()).loose().isPresent()), "left loose, and the game stays closed");
		slot(context, 8);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		context.clickScreenButton("Do it for me");
		context.waitTicks(40);
		context.takeScreenshot("nextech-kit-20-by-itself");
		context.waitTicks(60);
		check(context.computeOnClient(c -> c.screen == null) && server.computeOnServer(s -> machine(s.overworld()).finished()), "done by itself");
		context.takeScreenshot("nextech-kit-9-turbo");
		check(context.computeOnClient(c -> ((MachineKitBlockEntity) c.level.getBlockEntity(at)).part("engine").orElseThrow().stats().get("output")) == 2048, "the player sees the better engine");
		context.getInput().pressKey(options -> options.keyInventory);
		context.waitTicks(5);
		context.takeScreenshot("nextech-kit-9-items");
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitTicks(5);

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

	/** Plays the game with the mouse. */
	private static void fasten(ClientGameTestContext context, String part) {
		check(context.computeOnClient(c -> c.screen instanceof FastenScreen), "the game opens for " + part);
		context.takeScreenshot("nextech-kit-17-" + part + "-begins");
		for (int round = 0; round < 12; round++) {
			List<Vector2d> way = context.computeOnClient(c -> c.screen instanceof FastenScreen f ? f.next() : List.of());
			if (way.isEmpty()) {
				break;
			}
			double scale = context.computeOnClient(c -> (double) c.getWindow().getGuiScale());
			context.getInput().setCursorPos(way.getFirst().x * scale, way.getFirst().y * scale);
			context.waitTick();
			context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
			context.waitTick();
			for (Vector2d at : way) {
				context.getInput().setCursorPos(at.x * scale, at.y * scale);
				context.waitTick();
			}
			if (round == 1) {
				context.takeScreenshot("nextech-kit-17-" + part + "-played");
			}
			context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
			context.waitTicks(2);
		}
		context.waitTicks(4);
		check(context.computeOnClient(c -> c.screen == null), "won, and the screen closes: " + part);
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
			Fastening[] kinds = {Fastening.BOLTS, Fastening.WIRES, Fastening.PIPES, Fastening.NONE};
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
		String[] kinds = {"bolts", "wires", "pipes"};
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
		check(context.computeOnClient(c -> c.screen instanceof GuideScreen g && g.playing() && g.chapters() == 11), "the guide opens and plays");
		context.waitTicks(35);
		context.takeScreenshot("nextech-kit-13-guide-frames");
		context.getInput().pressKey(GLFW.GLFW_KEY_SPACE);
		for (int i = 1; i < 11; i++) {
			context.getInput().pressKey(GLFW.GLFW_KEY_RIGHT);
			context.waitTicks(1);
			int now = i;
			check(context.computeOnClient(c -> c.screen instanceof GuideScreen g && !g.playing() && g.chapter() == now), "chapter " + i);
			context.getInput().pressKey(GLFW.GLFW_KEY_SPACE);
			context.waitTicks(i == 1 ? 12 : i < 7 ? 30 : i < 10 ? 45 : 110);
			context.takeScreenshot("nextech-kit-13-guide-" + i);
			context.getInput().pressKey(GLFW.GLFW_KEY_SPACE);
			context.waitTicks(1);
		}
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
		check(context.computeOnClient(c -> c.screen instanceof BuildMenuScreen m && m.count() == 4), "the menu shows the generator and three ideas");
		context.getInput().setCursorPos(1, 1);
		context.waitTicks(3);
		context.takeScreenshot("nextech-kit-14-menu");
		String[] names = {"Diesel Generator", "Magma Cream Tower", "Quad Generator", "Solar Roof"};
		for (int i = 0; i < names.length; i++) {
			String name = names[i];
			double[] card = context.computeOnClient(c -> c.screen.children().stream().filter(w -> w instanceof AbstractWidget b && b.getMessage().getString().equals(name)).map(w -> (AbstractWidget) w)
					.findFirst().map(b -> new double[] {(b.getX() + 40) * c.getWindow().getGuiScale(), (b.getY() + 30) * c.getWindow().getGuiScale()}).orElseThrow());
			context.getInput().setCursorPos(card[0], card[1]);
			context.waitTicks(3);
			if (i == 1) {
				context.takeScreenshot("nextech-kit-14-menu-aimed");
			}
			context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
			context.waitTicks(3);
			check(context.computeOnClient(c -> c.screen instanceof GuideScreen g && g.subject().equals(name)), "a click opens the guide to " + name);
			if (i > 0) {
				// the bar, near its end: finished
				double[] bar = context.computeOnClient(c -> new double[] {(c.getWindow().getGuiScaledWidth() / 2.0 + 60) * c.getWindow().getGuiScale(), (c.getWindow().getGuiScaledHeight() - 30) * c.getWindow().getGuiScale()});
				context.waitTicks(40);
				context.takeScreenshot("nextech-kit-15-" + name.toLowerCase(java.util.Locale.ROOT).replace(' ', '-') + "-begins");
				context.getInput().setCursorPos(bar[0], bar[1]);
				context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
				context.waitTicks(2);
				check(context.computeOnClient(c -> c.screen instanceof GuideScreen g && g.chapter() > 0), "a click on the bar winds the film");
				context.waitTicks(25);
			}
			if (i == 2) { // turned and made larger by hand
				context.getInput().setCursorPos(300, 200);
				context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
				context.waitTick();
				context.getInput().moveCursor(-90, 30);
				context.waitTick();
				context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
				context.getInput().scroll(2);
				context.waitTicks(3);
			}
			if (i > 0) {
				context.takeScreenshot("nextech-kit-15-" + name.toLowerCase(java.util.Locale.ROOT).replace(' ', '-'));
			}
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(2);
			check(context.computeOnClient(c -> c.screen instanceof BuildMenuScreen), "Escape leads back to the menu");
		}
		// where the frames go
		double[] first = context.computeOnClient(c -> c.screen.children().stream().filter(AbstractWidget.class::isInstance).map(w -> (AbstractWidget) w).findFirst()
				.map(b -> new double[] {(b.getX() + 40) * c.getWindow().getGuiScale(), (b.getY() + 30) * c.getWindow().getGuiScale()}).orElseThrow());
		context.getInput().setCursorPos(first[0], first[1]);
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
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
			for (String part : PARTS) {
				machine.fit(item(part));
			}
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
