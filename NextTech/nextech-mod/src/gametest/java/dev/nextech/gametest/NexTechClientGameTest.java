package dev.nextech.gametest;

import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.network.NetworkBlock;
import dev.nextech.mod.content.network.NetworkBlockEntity;
import dev.nextech.mod.content.network.TerminalBlock;
import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/**
 * A real client in a real singleplayer world: builds a small network the way a player would see
 * it, lets it run, and saves screenshots (not compared; they are evidence for humans). Run with
 * {@code ./gradlew :nextech-mod:runClientGameTest}; it opens a game window for about a minute.
 */
public final class NexTechClientGameTest implements FabricClientGameTest {
	private static final int Y = -60;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null) {
			return; // a multiplayer run (NexTechMultiplayerClientTest)
		}
		if (System.getenv("NEXTECH_CLIENT_ONLY") != null && !"main".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return; // only a visual scene (hardware: HardwareVisualClientTest, mounting: MountedDeviceClientTest), for quick model iteration
		}
		TestWorldSave save;
		String apName;
		java.util.List<String> before = new java.util.ArrayList<>();
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			save = world.getWorldSave();
			TestServerContext server = world.getServer();
			server.runCommand("gamerule doDaylightCycle false");
			server.runCommand("time set noon");
			server.runCommand("fill -10 " + (Y - 1) + " -10 12 " + (Y - 1) + " 12 minecraft:smooth_stone");
			server.runCommand("fill -10 " + Y + " -10 12 " + (Y + 6) + " 12 minecraft:air");
			server.runCommand("tp @p 1.5 " + (Y + 3) + " -6.5 0 30");
			server.runCommand("give @p nextech:network_cable 64");
			// T1 - cable - cable - ROUTER - cable - cable - SWITCH - cable - T2, switch south to T3, AP on the router, T4 wireless
			set(server, -3, Y, 0, "nextech:terminal");
			generator(server, -3, Y - 1, 0);
			set(server, 0, Y, 0, "nextech:router");
			set(server, 3, Y, 0, "nextech:network_switch");
			set(server, 6, Y, 0, "nextech:terminal");
			generator(server, 6, Y - 1, 0);
			set(server, 3, Y, 3, "nextech:terminal");
			generator(server, 3, Y - 1, 3);
			set(server, 0, Y + 2, 0, "nextech:access_point");
			// Routers, switches and access points need electricity: a fuelled generator next to each.
			generator(server, 0, Y - 1, 0);
			generator(server, 3, Y - 1, 0);
			generator(server, 0, Y + 3, 0);
			set(server, -5, Y, 5, "nextech:terminal");
			generator(server, -5, Y - 1, 5);
			set(server, -1, Y, 0, "minecraft:glass"); // a cable runs inside this block
			context.waitTicks(10);
			for (int[] c : new int[][] {{-2, Y, 0}, {-1, Y, 0}, {1, Y, 0}, {2, Y, 0}, {4, Y, 0}, {5, Y, 0}, {3, Y, 1}, {3, Y, 2}, {0, Y + 1, 0}}) {
				server.runCommand("nextech cable place " + c[0] + " " + c[1] + " " + c[2]);
			}
			context.waitTicks(60); // links, addresses and the wireless join (every 20 ticks)
			world.getClientWorld().waitForChunksRender();
			context.takeScreenshot("nextech-network-overview");

			server.runOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
				if (s.overworld().getBlockEntity(new BlockPos(-3, Y, 0)) instanceof TerminalBlockEntity terminal) {
					terminal.showStatus(player);
					terminal.pingAll(player);
				}
			});
			context.waitTicks(10);
			context.takeScreenshot("nextech-terminal-ping");

			set(server, -4, Y, 0, "minecraft:redstone_block");
			context.waitTicks(5);
			boolean lit = server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(6, Y, 0)).getValue(TerminalBlock.LIT));
			context.takeScreenshot("nextech-redstone-signal");
			if (!lit) {
				throw new AssertionError("the far terminal did not light up from the redstone signal");
			}
			server.runCommand("nextech net wifi 0 " + (Y + 2) + " 0 open SaveTest");
			setChannel(server, 3, Y, 3, 5);
			context.waitTicks(5);
			apName = describe(server, 0, Y + 2, 0);
			for (int[] t : TERMINALS) {
				before.add(address(describe(server, t[0], t[1], t[2])));
			}
		}
		// Save and reload: cables are chunk data, the network file keeps links and settings, device state keeps the rest.
		try (TestSingleplayerContext world = save.open()) {
			TestServerContext server = world.getServer();
			context.waitTicks(60);
			world.getClientWorld().waitForChunksRender();
			String t1 = describe(server, -3, Y, 0);
			String t3 = describe(server, 3, Y, 3);
			String ap = describe(server, 0, Y + 2, 0);
			String cable = server.computeOnServer(s -> {
				StringBuilder out = new StringBuilder();
				NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(s.overworld())
						.describe(new CablePos(-1, Y, 0), (label, value) -> out.append(label).append('=').append(value).append("; "));
				return out.toString();
			});
			NexTechLog.MAIN.info("After reload: T1 [{}] T3 [{}] AP [{}] cable [{}]", t1, t3, ap, cable);
			check(t1.contains("address=192.168."), "terminal 1 addressed after reload: " + t1);
			check(t1.contains("connected=cable"), "terminal 1 cabled after reload: " + t1);
			check(t3.contains("redstone channel=5"), "terminal 3 kept its channel: " + t3);
			check(ap.equals(apName) && ap.contains("SaveTest"), "access point kept its network: " + ap + " vs " + apName);
			check(cable.contains("cable=linked"), "the cable inside the glass survived: " + cable);
			java.util.List<String> after = new java.util.ArrayList<>();
			for (int[] t : TERMINALS) {
				after.add(address(describe(server, t[0], t[1], t[2])));
			}
			NexTechLog.MAIN.info("Terminal addresses before {} after {}", before, after);
			check(before.equals(after), "terminals keep their addresses across a reload: " + before + " -> " + after);
			server.runOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
				if (s.overworld().getBlockEntity(new BlockPos(-3, Y, 0)) instanceof TerminalBlockEntity terminal) {
					terminal.showStatus(player);
					terminal.pingAll(player);
				}
			});
			context.waitTicks(10);
			context.takeScreenshot("nextech-after-reload");

			// A real player input: hold a cable, look at a stone block, press "use", then sneak-use.
			set(server, 9, Y, -3, "minecraft:stone");
			server.runCommand("tp @p 9.5 " + Y + " -5.5 0 25"); // eyes at Y+1.62, the stone's north face 2.5 blocks ahead
			context.waitTicks(5);
			int countBefore = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getMainHandItem().getCount());
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(12); // cables are shown every 10 ticks
			int placed = cellAt(server, 9, Y, -3);
			int countAfter = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getMainHandItem().getCount());
			context.takeScreenshot("nextech-cable-placed-by-player");
			check(placed >= 0, "use with a cable lays a cell inside the stone: " + placed);
			check(server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(9, Y, -3)).is(net.minecraft.world.level.block.Blocks.STONE)),
					"the stone is unchanged");
			context.getInput().holdShift();
			context.waitTicks(2);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(5);
			context.getInput().releaseShift();
			int removed = cellAt(server, 9, Y, -3);
			int countBack = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getMainHandItem().getCount());
			NexTechLog.MAIN.info("Player input: cable count {} -> {} -> {}, cell {} -> {}", countBefore, countAfter, countBack, placed, removed);
			check(removed == dev.nextech.core.network.cable.CableWorld.NO_CELL, "sneak-use takes the cell out: " + removed);

			// The cable tool (H2), through real input: a chest in front, a network cable in the off hand.
			// One press lays one cell inside the chest without opening it, and the off-hand cable is not
			// used as well (vanilla's client tries the off hand only after a pass); sneak-use takes it out.
			set(server, 9, Y, -3, "minecraft:chest[facing=north]");
			server.runCommand("item replace entity @p weapon.mainhand with nextech:cable_tool");
			server.runCommand("item replace entity @p weapon.offhand with nextech:network_cable 8");
			context.waitTicks(5);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(5);
			int inChest = cellAt(server, 9, Y, -3);
			int besideChest = cellAt(server, 9, Y, -4);
			int offhandLeft = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getOffhandItem().getCount());
			check(inChest >= 0, "the tool lays a cell inside the chest: " + inChest);
			check(context.computeOnClient(c -> c.screen == null), "the chest did not open");
			check(besideChest == dev.nextech.core.network.cable.CableWorld.NO_CELL && offhandLeft == 7,
					"exactly one cable used, none placed by the off hand: beside " + besideChest + ", off hand " + offhandLeft);
			context.takeScreenshot("nextech-cable-tool");
			context.getInput().holdShift();
			context.waitTicks(2);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(5);
			int toolRemoved = cellAt(server, 9, Y, -3);
			check(toolRemoved == dev.nextech.core.network.cable.CableWorld.NO_CELL, "sneak-use with the tool takes the cell out: " + toolRemoved);
			// in air, with the off hand emptied: one press selects the next layer, exactly once
			server.runCommand("item replace entity @p weapon.offhand with minecraft:air");
			server.runCommand("tp @p 9.5 " + Y + " -5.5 180 -60"); // looking up and away: nothing within reach
			context.waitTicks(8);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(5);
			context.getInput().releaseShift();
			String layer = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getMainHandItem().get(dev.nextech.mod.content.NexTechContent.CABLE_LAYER));
			String shown = context.computeOnClient(c -> c.player.getMainHandItem().getHoverName().getString());
			NexTechLog.MAIN.info("Cable tool input: cell {} -> {}, off hand {}, layer {}, name {}", inChest, toolRemoved, offhandLeft, layer, shown);
			check("energy_copper".equals(layer), "one sneak-use in air selects the next layer once: " + layer);
			check(shown.equals("Cable Tool (Copper Energy)"), "the client shows the layer the server set: " + shown);
			set(server, 9, Y, -3, "minecraft:air");
			server.runCommand("item replace entity @p weapon.mainhand with nextech:network_cable " + countBack);

			// The analyzer, through real input: second hotbar slot, used on terminal 1.
			server.runCommand("give @p nextech:network_analyzer");
			server.runCommand("tp @p -2.5 " + Y + " -2.5 0 25");
			context.getInput().pressKey(options -> options.keyHotbarSlots[1]);
			context.waitTicks(5);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(5);
			context.takeScreenshot("nextech-analyzer");

			laptops(context, server);
			desktop(context, server);
			notifications(context, server);
			appIcons(context, server);
			settings(context, server);
			contacts(context, server);
			offline(context, server);
			groups(context, server);
			files(context, server);
			powerCut(context, server);
			solar(context, server);
			apps(context, server);
			deviceManager(context, server);
			automation(context, server);
			energyApp(context, server);
			batteryMode(context, server);
			batteryAutomation(context, server);
			redstoneSwitch(context, server);
			redstoneAutomation(context, server);
			messageAutomation(context, server);
			switchTrigger(context, server);
			breakerPage(context, server);
			presenceSensor(context, server);
			delayedAutomation(context, server);
			conditionalAutomation(context, server);
			fuelCondition(context, server);
			andCondition(context, server);
			serverPage(context, server);
			servicesApp(context, server);
			controlsApp(context, server);

			// Recovery command: the bare form only warns; "confirm" backs the index file up, then resets.
			java.nio.file.Path data = save.getSaveDirectory().resolve("data");
			server.runCommand("nextech cable reset-index");
			context.waitTicks(5);
			check(!hasBackup(data), "the warning alone changes nothing");
			server.runCommand("nextech cable reset-index confirm");
			context.waitTicks(5);
			check(hasBackup(data), "reset-index confirm keeps a backup of the index file in " + data);
		}
	}

	/**
	 * Three laptops near the access point: one on cable power, one on its battery, one off. The
	 * screen is opened and used through real mouse and keyboard input: a ping, then a message
	 * from one laptop to the other.
	 */
	private static void laptops(ClientGameTestContext context, TestServerContext server) {
		generator(server, -8, Y, -5);
		set(server, -7, Y, -5, "nextech:copper_cable");
		set(server, -6, Y, -5, "nextech:laptop[facing=north]");
		set(server, -4, Y, -5, "nextech:laptop[facing=north]");
		set(server, -2, Y, -5, "nextech:laptop[facing=east]");
		context.waitTicks(60); // bound, charging, wireless join
		server.runOnServer(s -> {
			for (int x : new int[] {-6, -4}) {
				if (s.overworld().getBlockEntity(new BlockPos(x, Y, -5)) instanceof LaptopBlockEntity laptop) {
					if (x == -4) {
						laptop.setCharge(LaptopBlockEntity.CAPACITY / 3);
						laptop.setState(laptop.state().withHostname("lab-laptop"));
					}
					check(laptop.switchOn(), "laptop at " + x + " starts");
				}
			}
		});
		server.runCommand("give @p nextech:laptop");
		server.runCommand("tp @p -4.0 " + Y + " -7.5 0 32");
		context.getInput().pressKey(options -> options.keyHotbarSlots[2]);
		context.waitTicks(40);
		context.takeScreenshot("nextech-laptops");

		// Open laptop 1 by using it (real input: it is in the crosshair from here).
		server.runCommand("tp @p -5.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(30);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "using the laptop opens its screen");
		context.takeScreenshot("nextech-laptop-status");

		launch(context, "Network");
		click(context, "Ping all");
		context.waitTicks(30);
		context.takeScreenshot("nextech-laptop-network");

		launch(context, "Messages");
		context.takeScreenshot("nextech-laptop-messages-empty");
		click(context, "People"); // contacts, then the reachable laptops
		context.waitTicks(10);
		click(context, "Chat"); // the only one: lab-laptop
		context.waitTicks(25);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.chatSelection().startsWith("dev:")),
				"New -> Chat opens a conversation with the laptop's device");
		clickBox(context);
		context.getInput().typeChars("hello from the workshop");
		click(context, "Send");
		context.waitTicks(40);
		java.util.List<dev.nextech.mod.sync.LaptopScreenPayload.Line> sentLines = context.computeOnClient(c ->
				c.screen instanceof dev.nextech.client.LaptopScreen l ? l.data().lines() : java.util.List.of());
		check(sentLines.size() == 1 && sentLines.getFirst().outgoing() && sentLines.getFirst().text().equals("hello from the workshop")
				&& sentLines.getFirst().status() == dev.nextech.core.messaging.MessageStatus.DELIVERED.ordinal(),
				"the sent message shows in the conversation, delivered: " + sentLines);
		context.takeScreenshot("nextech-laptop-messages");
		boolean received = server.computeOnServer(s -> s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l
				&& l.state().inbox().stream().anyMatch(m -> m.text().equals("hello from the workshop")));
		check(received, "the message typed on one laptop arrives in the other's inbox");
		context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE);
		context.waitTicks(5);
	}

	private static dev.nextech.client.LaptopScreen laptopScreen(net.minecraft.client.Minecraft mc) {
		return mc.screen instanceof dev.nextech.client.LaptopScreen l ? l : null;
	}

	private static java.util.List<String> serverWindows(TestServerContext server) {
		return server.computeOnServer(s -> dev.nextech.mod.sync.LaptopActions.sessions(s.getPlayerList().getPlayers().getFirst())
				.map(w -> w.all().stream().map(dev.nextech.mod.laptop.AppSession::app).toList()).orElse(java.util.List.of()));
	}

	private static String serverFocus(TestServerContext server) {
		return server.computeOnServer(s -> dev.nextech.mod.sync.LaptopActions.session(s.getPlayerList().getPlayers().getFirst())
				.map(dev.nextech.mod.laptop.AppSession::app).orElse("-"));
	}

	private static boolean visibleButton(ClientGameTestContext context, String label) {
		return context.computeOnClient(c -> c.screen != null && c.screen.children().stream()
				.anyMatch(w -> w instanceof net.minecraft.client.gui.components.Button b && b.visible && b.getMessage().getString().equals(label)));
	}

	private static String focus(ClientGameTestContext context) {
		return context.computeOnClient(c -> laptopScreen(c) == null ? "no screen" : laptopScreen(c).windows().focused().orElse("-"));
	}

	/**
	 * The laptop desktop through real clicks: the windows left open, the launcher, three
	 * windows (two built-in, one server app), focus by clicking a window behind, minimize and
	 * restore, the taskbar, Ctrl+Tab, closing; the server's sessions follow the windows, and only
	 * the focused window's controls exist.
	 */
	private static void desktop(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("tp @p -5.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(30);
		check(focus(context).equals("local:messages") && context.computeOnClient(c -> laptopScreen(c).windows().stack().size() == 2
				&& laptopScreen(c).chatSelection().startsWith("dev:") && laptopScreen(c).data().lines().size() == 1),
				"a laptop left on continues where it was: the same windows, the same conversation open: " + focus(context));
		context.runOnClient(c -> laptopScreen(c).windows().closeAll());
		context.waitTicks(5);
		check(context.computeOnClient(c -> laptopScreen(c).windows().stack().isEmpty()), "without windows the desktop is empty");
		check(context.computeOnClient(c -> laptopScreen(c).shellButton("desktop", "Status").isPresent()
				&& laptopScreen(c).shellButton("desktop", "Energy").isPresent()), "the desktop has a shortcut for every application");
		check(serverWindows(server).isEmpty(), "no session on the server for an empty desktop: " + serverWindows(server));
		context.takeScreenshot("nextech-laptop-desktop");

		clickShell(context, "start", "Apps");
		check(context.computeOnClient(c -> laptopScreen(c).launcherOpen()), "the Apps button opens the launcher");
		context.takeScreenshot("nextech-laptop-launcher");
		clickShell(context, "launcher", "Status");
		check(focus(context).equals("local:status"), "the launcher opened Status: " + focus(context));
		check(!visibleButton(context, "Rename"), "Status offers no rename to a player who is not the owner");
		launch(context, "Network");
		launch(context, "Power");
		context.waitTicks(30);
		String power = context.computeOnClient(c -> laptopScreen(c).appView() != null ? laptopScreen(c).appView().title() : "no view");
		check(focus(context).equals("power") && power.startsWith("Power Monitor"), "Power is focused with its view: " + focus(context) + " " + power);
		check(context.computeOnClient(c -> laptopScreen(c).windows().running("local:status") && laptopScreen(c).windows().running("local:network")),
				"Status and Network still run behind it");
		check(!visibleButton(context, "Ping all"),
				"windows behind the focused one have no controls (no input reaches them)");
		check(serverWindows(server).equals(java.util.List.of("power")) && serverFocus(server).equals("power"),
				"the server runs one session, for the Power window: " + serverWindows(server) + " focus " + serverFocus(server));
		context.takeScreenshot("nextech-laptop-windows");

		// Click the title bar of the Network window (behind Power, its title bar shows above it).
		int[] at = context.computeOnClient(c -> laptopScreen(c).windowBounds("local:network").orElse(null));
		check(at != null, "the Network window is shown");
		double scale = context.computeOnClient(c -> c.getWindow().getGuiScale());
		context.getInput().setCursorPos((at[0] + 40) * scale, (at[1] + 6) * scale);
		context.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(10);
		check(focus(context).equals("local:network"), "clicking a window behind focuses it: " + focus(context));
		check(visibleButton(context, "Ping all"), "the focused Network window takes input");
		check(serverWindows(server).equals(java.util.List.of("power")) && serverFocus(server).equals("-"),
				"Power keeps its session, without the focus: " + serverWindows(server) + " focus " + serverFocus(server));
		context.takeScreenshot("nextech-laptop-window-focus");

		clickShell(context, "minimize", "");
		check(context.computeOnClient(c -> laptopScreen(c).windows().minimized("local:network")), "the minimize button minimizes Network");
		check(focus(context).equals("power"), "the window on top gets the focus: " + focus(context));
		context.waitTicks(5);
		check(serverFocus(server).equals("power"), "the server streams Power's view again: " + serverFocus(server));
		clickShell(context, "taskbar", "Network");
		check(focus(context).equals("local:network") && !context.computeOnClient(c -> laptopScreen(c).windows().minimized("local:network")),
				"the taskbar restores Network: " + focus(context));

		context.getInput().holdControl();
		context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_TAB);
		context.getInput().releaseControl();
		context.waitTicks(5);
		check(focus(context).equals("power"), "Ctrl+Tab switches to the next window: " + focus(context));
		clickShell(context, "taskbar", "Power");
		check(context.computeOnClient(c -> laptopScreen(c).windows().minimized("power")), "clicking the focused window on the taskbar minimizes it");
		clickShell(context, "taskbar", "Power");
		check(focus(context).equals("power"), "and clicking it again restores it");
		clickShell(context, "close", "");
		context.waitTicks(5);
		check(!context.computeOnClient(c -> laptopScreen(c).windows().running("power")), "the close button closes Power");
		check(serverWindows(server).isEmpty(), "closing the window ended its session on the server: " + serverWindows(server));
		check(focus(context).startsWith("local:"), "a remaining window has the focus: " + focus(context));

		launch(context, "Devices");
		context.waitTicks(10);
		check(serverWindows(server).equals(java.util.List.of("devices")), "Devices runs: " + serverWindows(server));
		context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE);
		context.waitTicks(10);
		check(serverWindows(server).equals(java.util.List.of("devices")) && serverFocus(server).equals("-"),
				"closing the laptop screen keeps the session, without the focus: " + serverWindows(server) + " focus " + serverFocus(server));
	}

	/**
	 * M12.2 app icons, through real clicks: all twelve applications open at once (desktop shortcuts, taskbar and
	 * window title bars), then notifications from Messages, Automate, Files and an application the desktop does
	 * not know (the bell fallback): the toasts and the notification center rows. Every desktop entry has a
	 * dedicated sprite icon. The notifications are cleared afterwards.
	 */
	private static void appIcons(ClientGameTestContext context, TestServerContext server) {
		// laptop 2 runs on its battery and later scenes rely on its charge: give back what this scene uses
		long l2Charge = server.computeOnServer(s -> s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l
				? l.stored() : -1L);
		server.runCommand("tp @p -5.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(30);
		check(context.computeOnClient(c -> laptopScreen(c) != null), "the laptop opens");
		java.util.List<String> sprites = context.computeOnClient(c -> laptopScreen(c).iconSprites()).subList(0, 12); // then other mods'
		check(sprites.size() == 12 && sprites.stream().allMatch(dev.nextech.mod.laptop.AppIcons.ALL::contains)
				&& new java.util.HashSet<>(sprites).size() == 12, "every application has its own sprite icon: " + sprites);
		String[] titles = {"Status", "Network", "Messages", "Files", "Redstone", "Power", "Config", "Devices", "Automate",
				"Energy", "Services", "Settings"};
		for (String title : titles) {
			launch(context, title);
			context.waitTicks(3);
		}
		context.waitTicks(20);
		check(context.computeOnClient(c -> laptopScreen(c).windows().stack().size()) == 12, "all twelve windows run");
		context.takeScreenshot("nextech-icons-all-open");
		clickShell(context, "start", "Apps");
		context.getInput().setCursorPos(0, 0); // no tooltip over the launcher
		context.waitTicks(2);
		context.takeScreenshot("nextech-icons-launcher");
		clickShell(context, "start", "Apps");

		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-6, Y, -5)) instanceof LaptopBlockEntity l1) {
				long t = s.overworld().getGameTime();
				var normal = dev.nextech.mod.laptop.notify.Notification.Severity.NORMAL;
				l1.notifications().add(dev.nextech.mod.laptop.notify.Notification.MESSAGES, "Message from lab-laptop", "Icons check", normal, t);
				l1.notifications().add(dev.nextech.mod.laptop.notify.Notification.FILES, "File received", "notes.txt", normal, t);
				l1.notifications().add(dev.nextech.mod.laptop.notify.Notification.AUTOMATE, "Automation alert", "Icons check",
						dev.nextech.mod.laptop.notify.Notification.Severity.IMPORTANT, t);
				l1.notifications().add("othermod:unknown", "From another mod", "fallback icon", normal, t);
			}
		});
		context.waitTicks(25);
		check(toastTitles(context).size() >= 3, "the new notifications are toasted: " + toastTitles(context));
		context.takeScreenshot("nextech-icons-toasts");
		clickShell(context, "notifications", "");
		check(context.computeOnClient(c -> laptopScreen(c).notificationsOpen()), "the bell opens the center");
		context.takeScreenshot("nextech-icons-notification-center");
		clickShell(context, "notifications", "");
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-6, Y, -5)) instanceof LaptopBlockEntity l1) {
				l1.notifications().clear(s.getPlayerList().getPlayers().getFirst().getUUID());
			}
			if (l2Charge >= 0 && s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l2) {
				l2.setCharge(l2Charge);
			}
		});
		leave(context);
		context.waitTicks(10);
	}

	private static java.util.List<String> toastTitles(ClientGameTestContext context) {
		return context.computeOnClient(c -> laptopScreen(c) == null ? java.util.List.<String>of() : laptopScreen(c).toastTitles());
	}

	private static java.util.List<dev.nextech.mod.sync.LaptopScreenPayload.Note> notes(ClientGameTestContext context) {
		return context.computeOnClient(c -> laptopScreen(c) == null ? java.util.List.<dev.nextech.mod.sync.LaptopScreenPayload.Note>of()
				: laptopScreen(c).notifications());
	}

	/** Laptop 2 (lab-laptop) sends a real network message to laptop 1. */
	private static void messageToL1(TestServerContext server, String text) {
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-6, Y, -5)) instanceof LaptopBlockEntity l1
					&& s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l2) {
				l2.message(l1.deviceId().orElseThrow().uuid(), text);
			}
		});
	}

	private static long messagesWindows(ClientGameTestContext context) {
		return context.computeOnClient(c -> laptopScreen(c).windows().stack().stream().filter(w -> w.app().equals("local:messages")).count());
	}

	/**
	 * Desktop notifications through real input: a message arriving while Power is focused shows a
	 * toast (focus unchanged) and a taskbar badge, refreshes never repeat it, an automation alert is
	 * an important toast, the notification center lists both, dismisses one and opens Messages from
	 * the other; a toast opens the existing Messages window rather than a second one; a message for
	 * the focused Messages window is read at once; reopening the laptop toasts nothing old.
	 */
	private static void notifications(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("tp @p -5.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(30);
		check(context.computeOnClient(c -> laptopScreen(c) != null), "the laptop opens");
		check(toastTitles(context).isEmpty(), "nothing is toasted on opening");
		launch(context, "Power");
		context.waitTicks(10);
		messageToL1(server, "Meet me at the reactor");
		context.waitTicks(40);
		check(toastTitles(context).equals(java.util.List.of("Message from lab-laptop")), "a toast for the message: " + toastTitles(context));
		check(focus(context).equals("power"), "the focused window keeps the focus: " + focus(context));
		check(visibleButton(context, "Notifications"), "the taskbar has the notification bell");
		check(notes(context).stream().filter(n -> !n.read()).count() == 1, "one unread notification: " + notes(context));
		context.takeScreenshot("nextech-laptop-toast");
		context.waitTicks(45); // more refreshes
		check(notes(context).stream().filter(n -> n.body().equals("Meet me at the reactor")).count() == 1, "refreshes add no notification");
		check(toastTitles(context).size() <= 1, "nor a second toast: " + toastTitles(context));

		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-6, Y, -5)) instanceof LaptopBlockEntity l1) {
				l1.alert(java.util.UUID.randomUUID(), "Battery below 20%");
			}
		});
		context.waitTicks(25);
		check(toastTitles(context).contains("Automation alert"), "the alert is toasted too: " + toastTitles(context));
		check(notes(context).getFirst().important(), "and important");
		context.takeScreenshot("nextech-laptop-toasts");

		clickShell(context, "notifications", "");
		check(context.computeOnClient(c -> laptopScreen(c).notificationsOpen()), "the bell opens the notification center");
		check(!visibleButton(context, "Ping all") && context.computeOnClient(c -> laptopScreen(c).shellButton("note", "Automation alert").isPresent()),
				"the center lists the alert");
		context.takeScreenshot("nextech-laptop-notification-center");
		clickShell(context, "note-dismiss", "Automation alert");
		context.waitTicks(10);
		check(notes(context).stream().noneMatch(n -> n.title().equals("Automation alert")), "× dismisses it: " + notes(context));
		check(context.computeOnClient(c -> laptopScreen(c).notificationsOpen()), "the center stays open");
		clickShell(context, "note", "Message from lab-laptop");
		context.waitTicks(10);
		check(focus(context).equals("local:messages") && messagesWindows(context) == 1, "the notification opens Messages: " + focus(context));
		check(!context.computeOnClient(c -> laptopScreen(c).notificationsOpen()), "and closes the center");
		check(notes(context).stream().allMatch(dev.nextech.mod.sync.LaptopScreenPayload.Note::read), "the message notification is read: " + notes(context));
		context.waitTicks(25);
		check(context.computeOnClient(c -> laptopScreen(c).chatSelection().startsWith("dev:")
				&& laptopScreen(c).data().lines().stream().anyMatch(l -> l.text().equals("Meet me at the reactor"))),
				"it opens the sender's conversation with the message");
		context.takeScreenshot("nextech-laptop-notification-opens-messages");

		// A toast opens the existing Messages window, not a second one.
		launch(context, "Power");
		messageToL1(server, "Bring copper");
		context.waitTicks(40);
		int[] toast = context.computeOnClient(c -> laptopScreen(c).toastBounds("Message from lab-laptop").orElse(null));
		check(toast != null, "a toast for the second message");
		double scale = context.computeOnClient(c -> c.getWindow().getGuiScale());
		context.getInput().setCursorPos((toast[0] + 60) * scale, (toast[1] + 18) * scale);
		context.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(10);
		check(focus(context).equals("local:messages") && messagesWindows(context) == 1, "the toast focuses the running Messages window: " + focus(context)
				+ " windows " + messagesWindows(context));
		check(toastTitles(context).isEmpty(), "the toast is gone");

		// Messages focused: a new message is read at once, no toast.
		messageToL1(server, "Thanks");
		context.waitTicks(45);
		check(toastTitles(context).isEmpty(), "no toast for the focused application: " + toastTitles(context));
		check(notes(context).stream().allMatch(dev.nextech.mod.sync.LaptopScreenPayload.Note::read), "its notification is read: " + notes(context));

		// A message the other laptop never stores (it switches off at once) gets no receipt: after the receipt
		// time it waits (queued, with the reason), and once the laptop is back it is delivered by itself (M9.3).
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-6, Y, -5)) instanceof LaptopBlockEntity l1
					&& s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l2) {
				l1.message(l2.deviceId().orElseThrow().uuid(), "Are you still there?");
				l2.switchOff("test");
			}
		});
		context.waitTicks(LaptopBlockEntity.RECEIPT_TICKS + 40);
		var waitingLine = context.computeOnClient(c -> laptopScreen(c).data().lines().stream().filter(l -> l.text().equals("Are you still there?"))
				.findFirst().orElse(null));
		check(waitingLine != null && waitingLine.status() == dev.nextech.core.messaging.MessageStatus.QUEUED.ordinal()
				&& waitingLine.reason().contains(LaptopBlockEntity.NO_RECEIPT) && waitingLine.expiresIn() > 0,
				"no receipt: the message waits, with its reason and deadline: " + waitingLine);
		check(!visibleButton(context, "Retry"), "a waiting message needs no Retry");
		context.takeScreenshot("nextech-laptop-message-waiting");
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l2) {
				l2.switchOn();
			}
		});
		context.waitTicks(LaptopBlockEntity.MAX_BACKOFF / 4 + 80);
		java.util.List<dev.nextech.mod.sync.LaptopScreenPayload.Line> retried = context.computeOnClient(c -> laptopScreen(c).data().lines().stream()
				.filter(l -> l.text().equals("Are you still there?")).toList());
		check(retried.size() == 1 && retried.getFirst().id() == waitingLine.id()
				&& retried.getFirst().status() == dev.nextech.core.messaging.MessageStatus.DELIVERED.ordinal(),
				"once the laptop is back the same message is delivered, once: " + retried);
		click(context, "◄ Back");
		context.waitTicks(25);
		check(context.computeOnClient(c -> laptopScreen(c).chatSelection().isEmpty() && laptopScreen(c).data().chats().size() >= 2),
				"the conversation list: " + context.computeOnClient(c -> laptopScreen(c).data().chats()));
		context.takeScreenshot("nextech-laptop-conversations");

		leave(context);
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(30);
		check(context.computeOnClient(c -> laptopScreen(c) != null) && toastTitles(context).isEmpty(), "reopening toasts nothing old");
		check(notes(context).size() == 3, "the notifications are still there, read: " + notes(context));
		leave(context);
		context.waitTicks(5);
	}

	private static dev.nextech.mod.laptop.notify.LaptopPrefs serverPrefs(TestServerContext server) {
		return server.computeOnServer(s -> dev.nextech.mod.laptop.LaptopPrefsSavedData.get(s)
				.prefs(s.getPlayerList().getPlayers().getFirst().getUUID()));
	}

	private static String appViewText(ClientGameTestContext context) {
		return context.computeOnClient(c -> laptopScreen(c) != null && laptopScreen(c).appView() != null
				? laptopScreen(c).appView().title() + "\n" + viewText(laptopScreen(c).appView()) : "no view");
	}

	/** Clicks the "On" or "Off" button on the Settings line containing a text. */
	private static void toggle(ClientGameTestContext context, String label, String line) {
		int row = rowOf(context, label, line);
		check(row >= 0, "a \"" + label + "\" button on the line \"" + line + "\":\n" + appViewText(context));
		clickNth(context, label, row);
		context.waitTicks(10);
	}

	private static void alertL1(TestServerContext server, String text) {
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-6, Y, -5)) instanceof LaptopBlockEntity l1) {
				l1.alert(java.util.UUID.randomUUID(), text);
			}
		});
	}

	/**
	 * Settings through real clicks: its Notify page, Do not disturb (a message stays quiet but listed
	 * and unread, an important alert still pops up; with the exception off it does not), muting
	 * Messages, the General and System pages, the preferences surviving the screen closing, and the
	 * taskbar with a long laptop name.
	 */
	private static void settings(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("tp @p -5.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(30);
		check(serverPrefs(server).isDefault(), "the player starts with the default preferences");
		var layout = context.computeOnClient(c -> laptopScreen(c).taskbarLayout());
		String hostname = context.computeOnClient(c -> laptopScreen(c).data().hostname());
		check(layout.name().equals(hostname) && layout.nameX0() > layout.iconsEnd() && layout.nameX1() < layout.clockX()
				&& layout.clockX() < layout.batteryX(), "the taskbar shows the whole name between the bell and the clock: " + layout);
		launch(context, "Settings");
		context.waitTicks(20);
		String notify = appViewText(context);
		check(notify.startsWith("Settings") && notify.contains("Do not disturb") && notify.contains("Messages") && notify.contains("Automate"),
				"Settings opens on its Notify page:\n" + notify);
		context.takeScreenshot("nextech-app-settings");

		toggle(context, "On", "Do not disturb");
		check(serverPrefs(server).dnd(), "the click switches Do not disturb on (server)");
		check(appViewText(context).contains("on: no pop-ups"), "and the page shows it");
		context.takeScreenshot("nextech-app-settings-dnd");
		launch(context, "Power");
		messageToL1(server, "Quiet please");
		context.waitTicks(45);
		check(toastTitles(context).isEmpty(), "Do not disturb: no toast for the message: " + toastTitles(context));
		check(notes(context).stream().anyMatch(n -> n.body().equals("Quiet please") && !n.read() && !n.toast()),
				"but it is listed, unread: " + notes(context));
		alertL1(server, "Generator out of fuel");
		context.waitTicks(25);
		check(toastTitles(context).contains("Automation alert"), "an important alert still pops up: " + toastTitles(context));

		launch(context, "Settings"); // the running window, focused
		context.waitTicks(10);
		toggle(context, "Off", "important ones still pop up");
		check(!serverPrefs(server).importantInDnd(), "the exception is off (server)");
		launch(context, "Power");
		alertL1(server, "Battery empty");
		context.waitTicks(45);
		check(!toastTitles(context).contains("Automation alert") || toastTitles(context).size() <= 1,
				"no new toast for the second alert: " + toastTitles(context));
		check(notes(context).stream().anyMatch(n -> n.body().equals("Battery empty") && !n.toast()), "it is listed, quiet: " + notes(context));

		launch(context, "Settings");
		context.waitTicks(10);
		toggle(context, "Off", "Do not disturb");
		toggle(context, "Off", "messages from other laptops");
		check(!serverPrefs(server).dnd() && !serverPrefs(server).allows(dev.nextech.mod.laptop.notify.Notification.MESSAGES),
				"Do not disturb off, Messages muted (server): " + serverPrefs(server));
		context.takeScreenshot("nextech-app-settings-notify");
		launch(context, "Power");
		messageToL1(server, "Muted?");
		context.waitTicks(45);
		check(toastTitles(context).stream().noneMatch(t -> t.startsWith("Message")), "a muted application does not pop up: " + toastTitles(context));
		check(notes(context).stream().anyMatch(n -> n.body().equals("Muted?") && !n.read()), "its notification is listed, unread");

		launch(context, "Settings");
		click(context, "General");
		context.waitTicks(20);
		String general = appViewText(context);
		check(general.contains(hostname) && general.contains("Device id") && general.contains("Battery") && general.contains("Connection"),
				"General identifies the laptop:\n" + general);
		context.takeScreenshot("nextech-app-settings-general");
		click(context, "System");
		context.waitTicks(20);
		check(appViewText(context).contains("NexTech OS") && appViewText(context).contains("installed"), "System information:\n" + appViewText(context));
		context.takeScreenshot("nextech-app-settings-system");

		// Closing and reopening the screen keeps the preferences (they are the server's).
		leave(context);
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(30);
		launch(context, "Settings");
		context.waitTicks(20);
		check(appViewText(context).contains("muted") && !serverPrefs(server).allows(dev.nextech.mod.laptop.notify.Notification.MESSAGES),
				"after reopening, Messages is still muted:\n" + appViewText(context));
		toggle(context, "On", "messages from other laptops");
		toggle(context, "On", "important ones still pop up");
		check(serverPrefs(server).isDefault(), "back to the defaults: " + serverPrefs(server));

		// A long laptop name is shortened between the bell and the clock, never over them.
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-6, Y, -5)) instanceof LaptopBlockEntity l1) {
				l1.setState(l1.state().withHostname("workshop-main-terminal-2"));
			}
		});
		context.waitTicks(30);
		var longLayout = context.computeOnClient(c -> laptopScreen(c).taskbarLayout());
		check(longLayout.name().endsWith("…") && longLayout.nameX0() > longLayout.iconsEnd() && longLayout.nameX1() < longLayout.clockX(),
				"a long name is shortened and overlaps nothing: " + longLayout);
		context.takeScreenshot("nextech-laptop-taskbar-long-name");
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-6, Y, -5)) instanceof LaptopBlockEntity l1) {
				l1.setState(l1.state().withHostname(hostname));
			}
		});
		leave(context);
		context.waitTicks(5);
	}

	private static java.util.List<dev.nextech.core.messaging.Contact> serverContacts(TestServerContext server) {
		return server.computeOnServer(s -> s.overworld().getBlockEntity(new BlockPos(-6, Y, -5)) instanceof LaptopBlockEntity l1
				? l1.state().contacts() : java.util.List.of());
	}

	private static java.util.List<dev.nextech.mod.sync.LaptopScreenPayload.Contact> shownContacts(ClientGameTestContext context) {
		return context.computeOnClient(c -> laptopScreen(c) == null ? java.util.List.<dev.nextech.mod.sync.LaptopScreenPayload.Contact>of()
				: laptopScreen(c).data().contacts());
	}

	/**
	 * Contacts through real clicks: People lists the reachable laptop under Nearby; Save makes it a
	 * contact (its device); Edit renames the contact (the laptop keeps its hostname); Chat opens its
	 * conversation under the contact's name; switched off it stays, unavailable, and Chat still opens
	 * the history; Remove deletes the contact and keeps the conversation.
	 */
	private static void contacts(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("tp @p -5.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(30);
		String l2 = server.computeOnServer(s -> s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l
				? "dev:" + l.deviceId().orElseThrow().uuid() : "?");
		launch(context, "Messages");
		click(context, "People");
		context.waitTicks(25);
		check(serverContacts(server).isEmpty() && shownContacts(context).isEmpty(), "no contacts yet");
		check(visibleButton(context, "Save"), "the reachable laptop is listed with Save");
		context.takeScreenshot("nextech-laptop-people");
		click(context, "Save");
		context.waitTicks(25);
		check(serverContacts(server).size() == 1 && ("dev:" + serverContacts(server).getFirst().device()).equals(l2)
				&& serverContacts(server).getFirst().name().equals("lab-laptop"), "Save keeps the laptop's device as a contact: " + serverContacts(server));
		check(!visibleButton(context, "Save") && visibleButton(context, "Edit"), "it moved from Nearby to Contacts");
		click(context, "Edit");
		context.waitTicks(10);
		clickBox(context);
		for (int i = 0; i < 30; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("Workshop B");
		click(context, "Rename");
		context.waitTicks(25);
		check(serverContacts(server).getFirst().name().equals("Workshop B"), "renamed: " + serverContacts(server));
		check(server.computeOnServer(s -> s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l
				&& l.hostname().equals("lab-laptop")), "the laptop itself keeps its hostname");
		context.takeScreenshot("nextech-laptop-contact-edit");
		click(context, "◄ Back");
		context.waitTicks(10);
		context.takeScreenshot("nextech-laptop-contacts");
		click(context, "Chat");
		context.waitTicks(25);
		check(context.computeOnClient(c -> laptopScreen(c).chatSelection().equals(l2)), "Chat opens the contact's conversation");
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l) {
				l.switchOff("test");
			}
		});
		click(context, "◄ Back");
		click(context, "People");
		context.waitTicks(40);
		check(shownContacts(context).size() == 1 && shownContacts(context).getFirst().state() == dev.nextech.mod.sync.LaptopScreenPayload.UNAVAILABLE,
				"switched off, the contact stays, unavailable: " + shownContacts(context));
		context.takeScreenshot("nextech-laptop-contact-unavailable");
		click(context, "Chat");
		context.waitTicks(25);
		check(context.computeOnClient(c -> laptopScreen(c).chatSelection().equals(l2) && !laptopScreen(c).data().lines().isEmpty()),
				"Chat still opens its history");
		click(context, "◄ Back");
		click(context, "People");
		click(context, "Edit");
		click(context, "Remove");
		context.waitTicks(25);
		check(serverContacts(server).isEmpty(), "Remove deletes the contact");
		check(context.computeOnClient(c -> laptopScreen(c).data().chats().stream().anyMatch(ch -> ch.key().equals(l2))), "and keeps the conversation");
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l) {
				l.switchOn();
			}
		});
		leave(context);
		context.waitTicks(5);
	}

	/** Puts a message into laptop 1's conversation with laptop 2, as a past failure or expiry would leave it. */
	private static void injectOutgoing(TestServerContext server, String text, dev.nextech.core.messaging.MessageStatus status, String reason) {
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-6, Y, -5)) instanceof LaptopBlockEntity l1
					&& s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l2) {
				java.util.UUID peer = l2.deviceId().orElseThrow().uuid();
				dev.nextech.core.messaging.ConversationStore chats = l1.state().store();
				long now = s.overworld().getGameTime();
				dev.nextech.core.messaging.ChatMessage m = chats.send(peer, "lab-laptop", "", text, now, true).message().orElseThrow();
				dev.nextech.core.messaging.Conversation c = chats.get(dev.nextech.core.messaging.ConversationId.device(peer)).orElseThrow();
				java.util.List<dev.nextech.core.messaging.ChatMessage> messages = new java.util.ArrayList<>(c.messages());
				messages.set(messages.size() - 1, new dev.nextech.core.messaging.ChatMessage(m.id(), true, text, now, status, reason, "", "",
						status == dev.nextech.core.messaging.MessageStatus.EXPIRED ? now : m.expires()));
				java.util.List<dev.nextech.core.messaging.Conversation> all = new java.util.ArrayList<>(chats.conversations());
				all.replaceAll(x -> x.id().equals(c.id()) ? new dev.nextech.core.messaging.Conversation(c.id(), c.name(), c.address(), messages, c.seen()) : x);
				l1.setState(l1.state().withStore(dev.nextech.core.messaging.ConversationStore.restore(all, chats.nextId())));
			}
		});
	}

	private static java.util.List<dev.nextech.mod.sync.LaptopScreenPayload.Line> linesWith(ClientGameTestContext context, String text) {
		return context.computeOnClient(c -> laptopScreen(c) == null ? java.util.List.<dev.nextech.mod.sync.LaptopScreenPayload.Line>of()
				: laptopScreen(c).data().lines().stream().filter(l -> l.text().equals(text)).toList());
	}

	/**
	 * Offline delivery through real clicks: a message composed to a saved contact that is off is
	 * queued (one entry, its deadline shown) and delivered by itself, under the same number, once the
	 * contact is back; an expired message shows why and offers no Retry; Retry delivers a failed one.
	 */
	private static void offline(ClientGameTestContext context, TestServerContext server) {
		server.runOnServer(s -> { // laptop 2 runs on its own battery, which earlier scenes have used
			if (s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l2) {
				l2.setCharge(LaptopBlockEntity.CAPACITY);
			}
		});
		server.runCommand("tp @p -5.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(30);
		launch(context, "Messages");
		click(context, "People");
		context.waitTicks(20);
		click(context, "Save"); // lab-laptop as a contact again
		context.waitTicks(20);
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l2) {
				l2.switchOff("test");
			}
		});
		context.waitTicks(45);
		check(shownContacts(context).size() == 1 && shownContacts(context).getFirst().state() == dev.nextech.mod.sync.LaptopScreenPayload.UNAVAILABLE,
				"the contact is unavailable: " + shownContacts(context));
		click(context, "Chat");
		context.waitTicks(25);
		check(visibleButton(context, "Send") && context.computeOnClient(c -> c.screen.children().stream().anyMatch(w ->
				w instanceof net.minecraft.client.gui.components.Button b && b.visible && b.active && b.getMessage().getString().equals("Send"))),
				"Send works for an unavailable contact");
		clickBox(context);
		context.getInput().typeChars("See you tomorrow");
		click(context, "Send");
		context.waitTicks(30);
		var queued = linesWith(context, "See you tomorrow");
		check(queued.size() == 1 && queued.getFirst().status() == dev.nextech.core.messaging.MessageStatus.QUEUED.ordinal()
				&& queued.getFirst().expiresIn() > 0, "queued, one entry, with a deadline: " + queued);
		context.takeScreenshot("nextech-laptop-message-queued");
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l2) {
				l2.switchOn();
			}
		});
		context.waitTicks(LaptopBlockEntity.DELIVERY_TICKS * 3 + 40);
		var delivered = linesWith(context, "See you tomorrow");
		check(delivered.size() == 1 && delivered.getFirst().id() == queued.getFirst().id()
				&& delivered.getFirst().status() == dev.nextech.core.messaging.MessageStatus.DELIVERED.ordinal(),
				"delivered by itself once the contact is back, same entry: " + delivered);
		long arrived = server.computeOnServer(s -> s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l2
				? l2.state().inbox().stream().filter(m -> m.text().equals("See you tomorrow")).count() : -1L);
		check(arrived == 1, "laptop 2 has it exactly once: " + arrived);
		context.takeScreenshot("nextech-laptop-message-delivered-later");

		injectOutgoing(server, "Last week's question", dev.nextech.core.messaging.MessageStatus.EXPIRED,
				dev.nextech.core.messaging.ConversationStore.NOT_IN_TIME);
		context.waitTicks(30);
		check(linesWith(context, "Last week's question").stream().allMatch(l -> l.status() == dev.nextech.core.messaging.MessageStatus.EXPIRED.ordinal())
				&& !visibleButton(context, "Retry"), "an expired message shows as expired, with no Retry");
		context.takeScreenshot("nextech-laptop-message-expired");
		injectOutgoing(server, "Try this again", dev.nextech.core.messaging.MessageStatus.FAILED, "the laptop no longer exists");
		context.waitTicks(30);
		check(visibleButton(context, "Retry"), "a failed message offers Retry");
		String l2State = server.computeOnServer(s -> s.overworld().getBlockEntity(new BlockPos(-4, Y, -5)) instanceof LaptopBlockEntity l2
				&& s.overworld().getBlockEntity(new BlockPos(-6, Y, -5)) instanceof LaptopBlockEntity l1
				? "on=" + l2.isOn() + " stored=" + l2.stored() + " reachable=" + l1.peers().stream().anyMatch(p -> p.id().equals(l2.deviceId().orElseThrow().uuid()))
				: "?");
		check(l2State.contains("reachable=true"), "laptop 2 is reachable before Retry: " + l2State);
		context.takeScreenshot("nextech-laptop-message-failed");
		click(context, "Retry");
		context.waitTicks(40);
		var again = linesWith(context, "Try this again");
		check(again.size() == 1 && again.getFirst().status() == dev.nextech.core.messaging.MessageStatus.DELIVERED.ordinal(),
				"Retry delivers it, one entry: " + again);
		leave(context);
		context.waitTicks(5);
	}

	private static LaptopBlockEntity laptopAt(net.minecraft.server.MinecraftServer s, int x) {
		return s.overworld().getBlockEntity(new BlockPos(x, Y, -5)) instanceof LaptopBlockEntity l ? l : null;
	}

	private static java.util.Optional<dev.nextech.core.messaging.Group> serverGroup(TestServerContext server, int x, String key) {
		return server.computeOnServer(s -> dev.nextech.core.messaging.ConversationId.decode(key).flatMap(id -> laptopAt(s, x).state().store().get(id))
				.map(dev.nextech.core.messaging.Conversation::group));
	}

	private static java.util.List<dev.nextech.mod.sync.LaptopScreenPayload.Recipient> recipientsOf(ClientGameTestContext context, String text) {
		return context.computeOnClient(c -> laptopScreen(c).data().lines().stream().filter(l -> l.outgoing() && l.text().equals(text)).findFirst()
				.map(dev.nextech.mod.sync.LaptopScreenPayload.Line::deliveries).orElse(java.util.List.of()));
	}

	private static boolean allDelivered(java.util.List<dev.nextech.mod.sync.LaptopScreenPayload.Recipient> rs) {
		return !rs.isEmpty() && rs.stream().allMatch(r -> r.status() == dev.nextech.core.messaging.MessageStatus.DELIVERED.ordinal());
	}

	/**
	 * Group conversations through real clicks: People, New group, a name, two laptops picked,
	 * Create: the group opens; a message reaches both, each copy's state shown (Info); with laptop 3
	 * off its copy waits while laptop 2's is delivered, then arrives; the Group page renames the
	 * group and removes laptop 2 (owner); a member's message notifies and the toast opens the group;
	 * a member leaving shows.
	 */
	private static void groups(ClientGameTestContext context, TestServerContext server) {
		server.runOnServer(s -> {
			for (int x : new int[] {-4, -2}) {
				laptopAt(s, x).setCharge(LaptopBlockEntity.CAPACITY);
				laptopAt(s, x).switchOn();
			}
		});
		context.waitTicks(60);
		server.runCommand("tp @p -5.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(30);
		launch(context, "Messages");
		click(context, "People");
		click(context, "New group");
		context.waitTicks(20);
		clickBox(context);
		context.getInput().typeChars("Workshop crew");
		click(context, "Pick");
		click(context, "Pick");
		context.waitTicks(5);
		context.takeScreenshot("nextech-laptop-group-new");
		click(context, "Create");
		context.waitTicks(50);
		String key = context.computeOnClient(c -> laptopScreen(c).chatSelection());
		check(key.startsWith("grp:"), "Create opens the new group's conversation: " + key);
		var created = serverGroup(server, -6, key).orElseThrow();
		check(created.members().size() == 3 && created.name().equals("Workshop crew"), "a group of three on the server: " + created);
		check(serverGroup(server, -4, key).isPresent() && serverGroup(server, -2, key).isPresent(), "both members learned of it");

		clickBox(context);
		context.getInput().typeChars("Shift starts at noon");
		click(context, "Send");
		context.waitTicks(40);
		check(recipientsOf(context, "Shift starts at noon").size() == 2 && allDelivered(recipientsOf(context, "Shift starts at noon")),
				"one message, both copies delivered: " + recipientsOf(context, "Shift starts at noon"));
		context.takeScreenshot("nextech-laptop-group");
		server.runOnServer(s -> laptopAt(s, -2).switchOff("test"));
		context.waitTicks(45);
		clickBox(context);
		context.getInput().typeChars("Anyone there?");
		click(context, "Send");
		context.waitTicks(40);
		var waiting = recipientsOf(context, "Anyone there?");
		check(waiting.stream().filter(r -> r.status() == dev.nextech.core.messaging.MessageStatus.DELIVERED.ordinal()).count() == 1
				&& waiting.stream().filter(r -> r.status() == dev.nextech.core.messaging.MessageStatus.QUEUED.ordinal()).count() == 1,
				"laptop 2's copy delivered, laptop 3's waits: " + waiting);
		java.util.List<dev.nextech.mod.sync.LaptopScreenPayload.Line> before = context.computeOnClient(c -> laptopScreen(c).data().lines());
		int infoRow = 0;
		for (dev.nextech.mod.sync.LaptopScreenPayload.Line l : before) {
			if (l.outgoing() && !l.deliveries().isEmpty() && !l.text().equals("Anyone there?")) {
				infoRow++;
			}
		}
		clickNth(context, "Info", infoRow); // the waiting message's Info
		context.waitTicks(10);
		context.takeScreenshot("nextech-laptop-group-delivery");
		check(visibleButton(context, "◄ Back"), "the delivery page");
		click(context, "◄ Back");
		server.runOnServer(s -> laptopAt(s, -2).switchOn());
		context.waitTicks(LaptopBlockEntity.DELIVERY_TICKS * 3 + LaptopBlockEntity.BACKOFF);
		check(allDelivered(recipientsOf(context, "Anyone there?")), "laptop 3 back: its copy delivered from the queue: " + recipientsOf(context, "Anyone there?"));
		long copies = server.computeOnServer(s -> dev.nextech.core.messaging.ConversationId.decode(key).flatMap(id -> laptopAt(s, -2).state().store().get(id))
				.map(c -> c.messages().stream().filter(m -> m.text().equals("Anyone there?")).count()).orElse(-1L));
		check(copies == 1, "laptop 3 has it once: " + copies);

		click(context, "Group");
		context.waitTicks(20);
		context.waitTicks(60); // across a periodic refresh: the group page keeps its group
		check(visibleButton(context, "Rename") && visibleButton(context, "Remove"), "the owner's group page with Rename and Remove");
		clickBox(context);
		context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_END);
		for (int i = 0; i < 30; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("Night crew");
		click(context, "Rename");
		context.waitTicks(30);
		check(serverGroup(server, -6, key).orElseThrow().name().equals("Night crew"), "renamed on the owner's laptop");
		context.takeScreenshot("nextech-laptop-group-members");
		click(context, "Remove"); // the first member after the owner: laptop 2
		context.waitTicks(40);
		var afterRemove = serverGroup(server, -6, key).orElseThrow();
		check(afterRemove.members().size() == 2 && serverGroup(server, -4, key).map(dev.nextech.core.messaging.Group::left).orElse(false),
				"laptop 2 removed, and it knows: " + afterRemove.members());

		launch(context, "Power");
		server.runOnServer(s -> dev.nextech.core.messaging.ConversationId.decode(key).ifPresent(id -> laptopAt(s, -2).groupMessage(id, "Night shift ready")));
		context.waitTicks(40);
		java.util.List<String> toasts = toastTitles(context);
		check(toasts.stream().anyMatch(t -> t.endsWith("in Night crew")), "a member's message notifies: " + toasts);
		String title = toasts.stream().filter(t -> t.endsWith("in Night crew")).findFirst().orElse("");
		int[] toast = context.computeOnClient(c -> laptopScreen(c).toastBounds(title).orElse(null));
		double scale = context.computeOnClient(c -> c.getWindow().getGuiScale());
		context.getInput().setCursorPos((toast[0] + 60) * scale, (toast[1] + 18) * scale);
		context.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(30);
		check(context.computeOnClient(c -> laptopScreen(c).chatSelection().equals(key)), "the toast opens the group conversation");
		server.runOnServer(s -> dev.nextech.core.messaging.ConversationId.decode(key).ifPresent(id -> laptopAt(s, -2).leaveGroup(id)));
		context.waitTicks(40);
		check(serverGroup(server, -6, key).orElseThrow().members().size() == 1, "laptop 3 left: only the owner remains");
		context.takeScreenshot("nextech-laptop-group-left");
		leave(context);
		context.waitTicks(5);
	}

	private static java.util.List<dev.nextech.core.storage.StoredFile> serverFiles(TestServerContext server, int x) {
		return server.computeOnServer(s -> laptopAt(s, x).state().files());
	}

	private static java.util.Optional<dev.nextech.core.storage.Transfer> serverTransfer(TestServerContext server, int x, String name) {
		return server.computeOnServer(s -> laptopAt(s, x).state().transfers().stream().filter(t -> t.outgoing() && t.name().equals(name)).reduce((a, b) -> b));
	}

	/** Clicks the visible multi-line text area (the file editor). */
	private static void clickEditor(ClientGameTestContext context) {
		double[] at = context.computeOnClient(c -> {
			double scale = c.getWindow().getGuiScale();
			for (net.minecraft.client.gui.components.events.GuiEventListener child : c.screen.children()) {
				if (child instanceof net.minecraft.client.gui.components.MultiLineEditBox b && b.visible) {
					return new double[] {(b.getX() + 20) * scale, (b.getY() + 8) * scale};
				}
			}
			return null;
		});
		check(at != null, "no visible editor");
		context.getInput().setCursorPos(at[0], at[1]);
		context.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
	}

	/**
	 * Files through real clicks: an empty Files window; New, a name, Create opens the editor; text
	 * typed on two lines, Save (on the server: the file, its text); Rename; Info; a report record;
	 * Send to laptop 2 (Pick, Send): delivered, stored there; laptop 2 off before the file arrives:
	 * the transfer fails with its reason, Retry once it is back delivers it; a file from laptop 2
	 * notifies, the toast opens it; Transfers shows both directions; Delete asks once more.
	 */
	private static void files(ClientGameTestContext context, TestServerContext server) {
		server.runOnServer(s -> {
			for (int x : new int[] {-4, -2}) {
				laptopAt(s, x).setCharge(LaptopBlockEntity.CAPACITY);
				laptopAt(s, x).switchOn();
			}
		});
		context.waitTicks(40);
		server.runCommand("tp @p -5.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(30);
		launch(context, "Files");
		context.waitTicks(20);
		check(serverFiles(server, -6).isEmpty(), "no files yet");
		context.takeScreenshot("nextech-files-empty");
		click(context, "New");
		context.waitTicks(5);
		clickBox(context);
		context.getInput().typeChars("Shopping list");
		click(context, "Create");
		context.waitTicks(40);
		check(serverFiles(server, -6).stream().anyMatch(f -> f.name().equals("Shopping list")), "created on the server: " + serverFiles(server, -6));
		check(visibleButton(context, "Save"), "Create opens the editor");
		clickEditor(context);
		context.getInput().typeChars("2 iron blocks");
		context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER);
		context.getInput().typeChars("16 redstone dust");
		context.waitTicks(5);
		context.takeScreenshot("nextech-files-edit");
		click(context, "Save");
		context.waitTicks(30);
		dev.nextech.core.storage.StoredFile list = serverFiles(server, -6).stream().filter(f -> f.name().equals("Shopping list")).findFirst().orElseThrow();
		check(list.text().equals("2 iron blocks\n16 redstone dust"), "saved: [" + list.text() + "]");
		check(visibleButton(context, "Edit") && visibleButton(context, "Send"), "the file view");
		context.takeScreenshot("nextech-files-view");
		click(context, "Rename");
		context.waitTicks(5);
		clickBox(context);
		context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_END);
		for (int i = 0; i < 40; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("Supplies");
		click(context, "Rename");
		context.waitTicks(30);
		check(serverFiles(server, -6).stream().anyMatch(f -> f.name().equals("Supplies") && f.id().equals(list.id())), "renamed, same id");
		click(context, "Info");
		context.waitTicks(10);
		context.takeScreenshot("nextech-files-info");
		click(context, "◄ Back");
		click(context, "◄ Back");
		context.waitTicks(10);
		click(context, "Report");
		context.waitTicks(30);
		check(serverFiles(server, -6).stream().anyMatch(f -> f.name().equals("report") && !f.fields().isEmpty()), "a report record");
		context.takeScreenshot("nextech-files");

		// send Supplies to laptop 2
		int row = context.computeOnClient(c -> {
			java.util.List<dev.nextech.mod.sync.LaptopScreenPayload.FileEntry> fs = new java.util.ArrayList<>(laptopScreen(c).data().files().list());
			fs.sort(java.util.Comparator.comparing(f -> f.name().toLowerCase(java.util.Locale.ROOT)));
			for (int i = 0; i < fs.size(); i++) {
				if (fs.get(i).name().equals("Supplies")) {
					return i;
				}
			}
			return -1;
		});
		clickNth(context, "Open", row);
		context.waitTicks(20);
		click(context, "Send");
		context.waitTicks(10);
		click(context, "Pick"); // laptop 2, nearest first
		context.waitTicks(5);
		context.takeScreenshot("nextech-files-send");
		click(context, "Send");
		context.waitTicks(40);
		check(serverTransfer(server, -6, "Supplies").map(t -> t.state() == dev.nextech.core.storage.TransferState.COMPLETED).orElse(false),
				"delivered: " + serverTransfer(server, -6, "Supplies"));
		check(serverFiles(server, -4).stream().filter(f -> f.name().equals("Supplies") && f.text().equals(list.text())).count() == 1,
				"stored once on laptop 2");

		// a failed transfer and its Retry: sent again under the same name, laptop 2 refuses it (the name is taken)
		click(context, "◄ Back");
		context.waitTicks(10);
		clickNth(context, "Open", row);
		context.waitTicks(20);
		click(context, "Send");
		context.waitTicks(10);
		click(context, "Pick");
		click(context, "Send");
		context.waitTicks(40);
		java.util.Optional<dev.nextech.core.storage.Transfer> refused = serverTransfer(server, -6, "Supplies");
		check(refused.map(t -> t.state() == dev.nextech.core.storage.TransferState.FAILED && t.reason().contains("already exists")).orElse(false),
				"refused by laptop 2, the name is taken: " + refused);
		check(serverFiles(server, -4).stream().filter(f -> f.name().equals("Supplies")).count() == 1, "nothing overwritten");
		context.takeScreenshot("nextech-files-transfer-failed");
		server.runOnServer(s -> laptopAt(s, -4).state().files().stream().filter(f -> f.name().equals("Supplies")).findFirst()
				.ifPresent(f -> laptopAt(s, -4).deleteFile(f.id())));
		click(context, "Retry");
		context.waitTicks(40);
		check(server.computeOnServer(s -> laptopAt(s, -6).state().transferLog().outgoing(refused.get().id()).map(t -> t.state()))
				.orElse(null) == dev.nextech.core.storage.TransferState.COMPLETED, "Retry delivers it (same transfer)");
		check(serverFiles(server, -4).stream().filter(f -> f.name().equals("Supplies")).count() == 1, "stored once");

		// a file from laptop 2: the notification opens it
		launch(context, "Power");
		server.runOnServer(s -> {
			LaptopBlockEntity l2 = laptopAt(s, -4);
			java.util.UUID f = l2.createFile("Blueprint", "tower: 9x9, glass roof").orElseThrow();
			l2.sendFile(f, laptopAt(s, -6).deviceId().orElseThrow().uuid(), "Blueprint");
		});
		context.waitTicks(40);
		java.util.List<String> toasts = toastTitles(context);
		String title = toasts.stream().filter(t -> t.startsWith("File from")).findFirst().orElse("");
		check(!title.isEmpty(), "a received file notifies: " + toasts);
		int[] toast = context.computeOnClient(c -> laptopScreen(c).toastBounds(title).orElse(null));
		double scale = context.computeOnClient(c -> c.getWindow().getGuiScale());
		context.getInput().setCursorPos((toast[0] + 60) * scale, (toast[1] + 18) * scale);
		context.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(30);
		check(context.computeOnClient(c -> laptopScreen(c).data().files().text().equals("tower: 9x9, glass roof")), "the toast opens the received file");
		context.takeScreenshot("nextech-files-received");
		click(context, "◄ Back");
		context.waitTicks(10);
		click(context, "Transfers");
		context.waitTicks(20);
		check(context.computeOnClient(c -> laptopScreen(c).data().files().transfers().stream().anyMatch(t -> !t.outgoing() && t.name().equals("Blueprint"))),
				"Transfers lists the received one");
		context.takeScreenshot("nextech-files-transfers");
		click(context, "Open"); // the newest: the received Blueprint
		context.waitTicks(20);
		check(context.computeOnClient(c -> laptopScreen(c).data().files().text().startsWith("tower")), "Open shows the received file");
		click(context, "Delete");
		context.waitTicks(5);
		check(visibleButton(context, "Delete?"), "Delete asks once more");
		click(context, "Delete?");
		context.waitTicks(30);
		check(serverFiles(server, -6).stream().noneMatch(f -> f.name().equals("Blueprint")), "deleted on the server");
		leave(context);
		context.waitTicks(5);
	}


	/**
	 * Takes the power from the access point and the router: both go dark and offline, the laptop
	 * (on its battery) says why it has no network; with power back it gets its address again.
	 */
	private static void powerCut(ClientGameTestContext context, TestServerContext server) {
		set(server, 0, Y + 3, 0, "minecraft:air"); // the access point's generator
		set(server, 0, Y - 1, 0, "minecraft:smooth_stone"); // the router's generator
		context.waitTicks(40);
		server.runCommand("tp @p 1.5 " + (Y + 3) + " -6.5 0 30");
		context.waitTicks(10);
		context.takeScreenshot("nextech-network-unpowered");
		boolean dark = server.computeOnServer(s -> !s.overworld().getBlockState(new BlockPos(0, Y, 0)).getValue(NetworkBlock.POWERED)
				&& !s.overworld().getBlockState(new BlockPos(0, Y + 2, 0)).getValue(NetworkBlock.POWERED));
		check(dark, "router and access point show no power");
		server.runCommand("tp @p -5.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(30);
		String connection = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l ? l.data().connection() : "no screen");
		context.takeScreenshot("nextech-laptop-no-power");
		check(connection.endsWith("AP has no power"), "the laptop's screen says why it is cut off: " + connection);
		leave(context);
		generator(server, 0, Y - 1, 0);
		generator(server, 0, Y + 3, 0);
		context.waitTicks(80);
		boolean back = server.computeOnServer(s -> s.overworld().getBlockEntity(new BlockPos(-6, Y, -5)) instanceof LaptopBlockEntity l
				&& l.connectionStatus().startsWith("wireless") && !l.connectionStatus().endsWith("no power") && !l.peers().isEmpty());
		check(back, "power back: the laptop is on its network again");
	}

	/** Solar panels by day and by night, as the player sees them. */
	private static void solar(ClientGameTestContext context, TestServerContext server) {
		for (int x = -9; x <= -6; x++) {
			set(server, x, Y, -9, "nextech:solar_panel");
		}
		set(server, -5, Y, -9, "nextech:copper_cable");
		set(server, -4, Y, -9, "nextech:battery");
		server.runCommand("time set noon");
		server.runCommand("tp @p -6.5 " + (Y + 1) + " -12.5 0 35");
		context.waitTicks(60);
		boolean day = server.computeOnServer(s -> s.overworld().getBlockEntity(new BlockPos(-9, Y, -9))
				instanceof dev.nextech.mod.content.energy.SolarPanelBlockEntity p && p.output() > 0
				&& s.overworld().getBlockState(new BlockPos(-9, Y, -9)).getValue(dev.nextech.mod.content.energy.SolarPanelBlock.ACTIVE));
		context.takeScreenshot("nextech-solar-noon");
		check(day, "at noon the solar panels produce and show it");
		server.runCommand("time set midnight");
		context.waitTicks(60);
		boolean night = server.computeOnServer(s -> !s.overworld().getBlockState(new BlockPos(-9, Y, -9))
				.getValue(dev.nextech.mod.content.energy.SolarPanelBlock.ACTIVE));
		check(night, "at midnight the solar panels are inactive");
		server.runCommand("time set noon");
		context.waitTicks(5);
	}

	/**
	 * The laptop's apps through real clicks: Power Monitor, then Network Config with a router opened;
	 * the player is neither the router's owner nor an operator, so a change is refused.
	 */
	private static void apps(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("tp @p -5.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the laptop screen opens");
		launch(context, "Power");
		context.waitTicks(30);
		String power = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? l.appView().title() + "\n" + viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-power");
		check(power.startsWith("Power Monitor") && power.contains("Generator") && power.contains("Router"), "the Power Monitor lists the site:\n" + power);
		launch(context, "Config");
		context.waitTicks(30);
		click(context, "Open");
		context.waitTicks(30);
		context.takeScreenshot("nextech-app-config");
		String router = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		check(router.contains("Faces") && router.contains("Read only"), "a router page, read only for this player:\n" + router);
		// The change buttons are greyed out for this player (the server would refuse them too: LaptopAppGameTests).
		boolean greyed = context.computeOnClient(c -> c.screen.children().stream()
				.filter(w -> w instanceof net.minecraft.client.gui.components.Button b && b.visible && b.getMessage().getString().equals("Transit"))
				.allMatch(w -> !((net.minecraft.client.gui.components.Button) w).active));
		check(greyed, "a player who may not change the router gets no active Transit button");
		launch(context, "Status");
		context.waitTicks(5);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.openApp() == null), "back on the Status tab");
		leave(context);
		context.waitTicks(5);
	}

	private static String viewText(dev.nextech.mod.laptop.AppView view) {
		StringBuilder out = new StringBuilder();
		for (dev.nextech.mod.laptop.AppView.Line line : view.lines()) {
			line.spans().forEach(s -> out.append(s.text()));
			out.append('\n');
		}
		return out.toString();
	}

	/**
	 * Device Manager through real input: the player owns this terminal (placed by hand-equivalent
	 * ownership), opens it in the app, types a channel and a key and sets them; the server stores them.
	 */
	private static void deviceManager(ClientGameTestContext context, TestServerContext server) {
		// A laptop and a terminal owned by the player (Device Manager lists the laptop owner's devices).
		server.runOnServer(s -> {
			ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
			s.overworld().setBlockAndUpdate(new BlockPos(-10, Y, -5), dev.nextech.mod.content.network.NetworkContent.LAPTOP.defaultBlockState()
					.setValue(dev.nextech.mod.content.network.LaptopBlock.FACING, net.minecraft.core.Direction.NORTH));
			s.overworld().setBlockAndUpdate(new BlockPos(-10, Y, -3), dev.nextech.mod.content.network.NetworkContent.TERMINAL.defaultBlockState());
			for (BlockPos p : new BlockPos[] {new BlockPos(-10, Y, -5), new BlockPos(-10, Y, -3)}) {
				if (s.overworld().getBlockEntity(p) instanceof dev.nextech.mod.device.DeviceHostBlockEntity host) {
					host.setPendingOwner(player.getUUID());
				}
			}
		});
		context.waitTicks(20);
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(-10, Y, -5)) instanceof LaptopBlockEntity l) {
				l.setCharge(LaptopBlockEntity.CAPACITY);
				l.switchOn();
			}
		});
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the player's own laptop opens");
		launch(context, "Devices");
		context.waitTicks(30);
		String list = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-devices");
		check(list.contains("Terminal") && list.contains("Laptop"), "Device Manager lists the player's laptop and terminal:\n" + list);
		// The terminal is listed after the laptop (nearest first): open the second "Open".
		clickNth(context, "Open", list.indexOf("Terminal") < list.indexOf("Laptop") ? 0 : 1);
		context.waitTicks(30);
		String page = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		check(page.contains("Redstone channel") && !page.contains("Read only"), "the terminal page, changeable:\n" + page);
		clickBox(context); // the channel field
		for (int i = 0; i < 3; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("12");
		click(context, "Set channel");
		context.waitTicks(20);
		context.takeScreenshot("nextech-app-devices-terminal");
		int channel = server.computeOnServer(s -> s.overworld().getBlockEntity(new BlockPos(-10, Y, -3)) instanceof TerminalBlockEntity t
				? t.settings().channel() : -1);
		check(channel == 12, "the typed channel reached the terminal: " + channel);
		leave(context);
		context.waitTicks(5);
	}

	/** Clicks the n-th visible text box. */
	private static void clickBoxNth(ClientGameTestContext context, int n) {
		double[] at = context.computeOnClient(c -> {
			double scale = c.getWindow().getGuiScale();
			int seen = 0;
			for (net.minecraft.client.gui.components.events.GuiEventListener child : c.screen.children()) {
				if (child instanceof net.minecraft.client.gui.components.EditBox b && b.visible && seen++ == n) {
					return new double[] {(b.getX() + b.getWidth() / 2.0) * scale, (b.getY() + b.getHeight() / 2.0) * scale};
				}
			}
			return null;
		});
		check(at != null, "no visible text box #" + n);
		context.getInput().setCursorPos(at[0], at[1]);
		context.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
	}

	/** Clicks the n-th visible button with this label. */
	private static void clickNth(ClientGameTestContext context, String label, int n) {
		double[] at = context.computeOnClient(c -> {
			double scale = c.getWindow().getGuiScale();
			int seen = 0;
			for (net.minecraft.client.gui.components.events.GuiEventListener child : c.screen.children()) {
				if (child instanceof net.minecraft.client.gui.components.Button b && b.visible && b.getMessage().getString().equals(label)
						&& !dev.nextech.client.LaptopScreen.isShellWidget(child)) {
					if (seen++ == n) {
						return new double[] {(b.getX() + b.getWidth() / 2.0) * scale, (b.getY() + b.getHeight() / 2.0) * scale};
					}
				}
			}
			return null;
		});
		check(at != null, "no visible button #" + n + " \"" + label + "\"");
		context.getInput().setCursorPos(at[0], at[1]);
		context.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(5);
	}

	/**
	 * Redstone Automation through real input on the player's own laptop: New, Use (the player's
	 * terminal), channel 7 typed, Save; the server stores it; then Del removes it.
	 */
	private static void automation(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the laptop opens");
		launch(context, "Automate");
		context.waitTicks(20);
		click(context, "New");
		context.waitTicks(20);
		click(context, "Use");
		context.waitTicks(20);
		clickBox(context); // channel
		for (int i = 0; i < 3; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("7");
		context.takeScreenshot("nextech-app-automation-edit");
		click(context, "Save");
		context.waitTicks(20);
		String stored = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream().map(a -> a.channel() + "/" + a.mode() + "/" + a.interval() + "/" + a.pulse())
				.toList().toString());
		context.takeScreenshot("nextech-app-automation");
		check(stored.equals("[7/REPEAT/200/10]"), "the automation made in the app is stored: " + stored);
		// An event automation: the same terminal listens on channel 3 and sends on channel 7.
		click(context, "New");
		context.waitTicks(20);
		click(context, "Use"); // the sending terminal
		context.waitTicks(20);
		click(context, "Signal");
		context.waitTicks(20);
		click(context, "Use"); // the terminal to listen to
		context.waitTicks(20);
		clickBoxNth(context, 1); // the incoming channel
		context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		context.getInput().typeChars("3");
		context.takeScreenshot("nextech-app-automation-signal");
		click(context, "Save");
		context.waitTicks(20);
		String events = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream().filter(a -> a.mode().event())
				.map(a -> a.mode() + "/in " + a.trigger().orElseThrow().channel() + "/out " + a.channel() + "/" + a.trigger().orElseThrow().source()
						.equals(a.target())).toList().toString());
		context.takeScreenshot("nextech-app-automation-list");
		check(events.equals("[ON_SIGNAL/in 3/out 0/true]"), "the signal automation made in the app is stored: " + events);
		// A direct energy action: the player's power switch, turned off every 100 ticks.
		server.runOnServer(s -> {
			ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
			s.overworld().setBlockAndUpdate(new BlockPos(-12, Y, -3), dev.nextech.mod.content.energy.EnergyContent.POWER_SWITCH.defaultBlockState());
			if (s.overworld().getBlockEntity(new BlockPos(-12, Y, -3)) instanceof dev.nextech.mod.device.DeviceHostBlockEntity host) {
				host.setPendingOwner(player.getUUID());
			}
		});
		context.waitTicks(10);
		click(context, "New");
		context.waitTicks(20);
		click(context, "Cancel"); // leave the terminal list: the action is chosen on the "To" line
		context.waitTicks(20);
		click(context, "Pulse ▸");
		context.waitTicks(20);
		click(context, "Use"); // the power switch
		context.waitTicks(20);
		click(context, "On"); // the toggle: turn it off
		context.waitTicks(20);
		context.takeScreenshot("nextech-app-automation-switch");
		click(context, "Save");
		context.waitTicks(20);
		String actions = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream().filter(a -> a.action().isPresent())
				.map(a -> a.act().kind() + "/" + a.act().on() + "/" + a.mode() + "/" + a.interval()).toList().toString());
		context.takeScreenshot("nextech-app-automation-actions");
		check(actions.equals("[SWITCH/false/REPEAT/200]"), "the switch automation made in the app is stored: " + actions);
		click(context, "Del");
		context.waitTicks(20);
		click(context, "Del");
		context.waitTicks(20);
		click(context, "Del");
		context.waitTicks(20);
		int left = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).size());
		check(left == 0, "deleted from the app: " + left);
		leave(context);
		context.waitTicks(5);
	}

	/** The Energy app through real clicks on the player's laptop: overview, devices, a device's page. */
	private static void energyApp(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the laptop opens");
		launch(context, "Energy");
		context.waitTicks(30);
		String overview = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-energy");
		check(overview.contains("Production") && overview.contains("Devices") && overview.contains("Status"), "the Energy overview:\n" + overview);
		click(context, "List");
		context.waitTicks(20);
		String devices = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? l.appView().title() + "\n" + viewText(l.appView()) : "no view");
		check(devices.startsWith("Energy devices") && devices.contains("Power Switch") && devices.contains("Terminal"),
				"the player's energy devices:\n" + devices);
		click(context, "Info");
		context.waitTicks(20);
		String detail = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-energy-device");
		check(detail.contains("From this laptop") && detail.contains("At "), "a device's page:\n" + detail);
		check(detail.contains("Connection "), "the device's connection:\n" + detail);
		click(context, "Grid");
		context.waitTicks(20);
		String grid = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? l.appView().title() + "\n" + viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-energy-grid");
		check(grid.startsWith("Energy grid") && grid.contains("Grid #") && grid.contains("This laptop's devices on it"), "the grid page:\n" + grid);
		leave(context);
		context.waitTicks(5);
	}

	/** A battery's mode by real input: sneak-use with an empty hand makes it "charge only". */
	private static void batteryMode(ClientGameTestContext context, TestServerContext server) {
		server.runOnServer(s -> {
			s.overworld().setBlockAndUpdate(new BlockPos(-12, Y, -10), dev.nextech.mod.content.energy.EnergyContent.BATTERY.defaultBlockState());
			if (s.overworld().getBlockEntity(new BlockPos(-12, Y, -10)) instanceof dev.nextech.mod.device.DeviceHostBlockEntity host) {
				host.setPendingOwner(s.getPlayerList().getPlayers().getFirst().getUUID());
			}
		});
		server.runCommand("tp @p -11.5 " + Y + " -11.0 0 30"); // looking at the battery's top
		server.runCommand("item replace entity @p hotbar.8 with minecraft:air");
		context.getInput().pressKey(options -> options.keyHotbarSlots[8]); // an empty hand
		context.waitTicks(20);
		context.getInput().holdShift();
		context.waitTicks(2);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(5);
		context.getInput().releaseShift();
		context.waitTicks(5);
		String mode = server.computeOnServer(s -> s.overworld().getBlockEntity(new BlockPos(-12, Y, -10))
				instanceof dev.nextech.mod.content.energy.BatteryBlockEntity b ? b.mode().name() : "none");
		context.takeScreenshot("nextech-battery-mode");
		check(mode.equals("INPUT_ONLY"), "sneak-use with an empty hand switched the battery to charge only: " + mode);
	}

	/**
	 * A battery automation by real clicks: action "Battery", the player's battery (charge only now),
	 * "Discharge", saved; edited to "Off"; then run and shown in the Energy app.
	 */
	private static void batteryAutomation(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the laptop opens");
		launch(context, "Automate");
		context.waitTicks(20);
		click(context, "New");
		context.waitTicks(20);
		click(context, "Cancel");
		context.waitTicks(20);
		click(context, "Pulse ▸");
		context.waitTicks(20);
		click(context, "Cancel");
		context.waitTicks(20);
		click(context, "Switch ▸");
		context.waitTicks(20);
		click(context, "Cancel");
		context.waitTicks(20);
		click(context, "Gen ▸");
		context.waitTicks(20);
		String picker = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		check(picker.contains("Pick the battery to set") && picker.contains("(now charge only)"), "the battery picker with its mode:\n" + picker);
		click(context, "Use");
		context.waitTicks(20);
		click(context, "Discharge");
		context.waitTicks(20);
		context.takeScreenshot("nextech-app-automation-battery");
		click(context, "Save");
		context.waitTicks(20);
		java.util.function.Supplier<String> stored = () -> server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream().filter(a -> a.action().isPresent())
				.map(a -> a.act().kind() + "/" + a.act().battery() + "/" + a.mode() + "/" + a.interval()).toList().toString());
		check(stored.get().equals("[BATTERY/OUTPUT_ONLY/REPEAT/200]"), "the battery automation made in the app is stored: " + stored.get());
		String list = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		check(list.contains(": set discharge only"), "listed with its mode:\n" + list);
		click(context, "Edit");
		context.waitTicks(20);
		click(context, "Off"); // the battery mode "off" (the edit page has no other "Off")
		context.waitTicks(20);
		clickBox(context);
		for (int i = 0; i < 9; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("20");
		click(context, "Save");
		context.waitTicks(20);
		check(stored.get().equals("[BATTERY/DISABLED/REPEAT/20]"), "edited: " + stored.get());
		context.waitTicks(60); // it runs within a second
		String mode = server.computeOnServer(s -> s.overworld().getBlockEntity(new BlockPos(-12, Y, -10))
				instanceof dev.nextech.mod.content.energy.BatteryBlockEntity b ? b.mode().name() : "none");
		check(mode.equals("DISABLED"), "the automation set the battery off: " + mode);
		launch(context, "Energy");
		context.waitTicks(20);
		click(context, "List");
		context.waitTicks(20);
		String energy = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-energy-battery-off");
		check(energy.contains("[off]"), "the Energy app shows the automation's mode:\n" + energy);
		launch(context, "Automate");
		context.waitTicks(20);
		click(context, "Del");
		context.waitTicks(20);
		leave(context);
		context.waitTicks(5);
	}

	/**
	 * Redstone control by real input: sneak-use with an empty hand sets the power switch to follow
	 * redstone; a redstone block the player places on it closes it.
	 */
	private static void redstoneSwitch(ClientGameTestContext context, TestServerContext server) {
		BlockPos at = new BlockPos(-15, Y, -10);
		server.runOnServer(s -> {
			s.overworld().setBlockAndUpdate(at, dev.nextech.mod.content.energy.EnergyContent.POWER_SWITCH.defaultBlockState());
			if (s.overworld().getBlockEntity(at) instanceof dev.nextech.mod.device.DeviceHostBlockEntity host) {
				host.setPendingOwner(s.getPlayerList().getPlayers().getFirst().getUUID()); // the player's, as if placed by hand
			}
		});
		server.runCommand("tp @p -14.5 " + Y + " -11.0 0 30"); // looking at the switch
		server.runCommand("item replace entity @p hotbar.8 with minecraft:air");
		context.getInput().pressKey(options -> options.keyHotbarSlots[8]);
		context.waitTicks(20);
		context.getInput().holdShift();
		context.waitTicks(2);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(5);
		String mode = server.computeOnServer(s -> s.overworld().getBlockState(at).getValue(dev.nextech.mod.content.energy.RedstoneControl.PROPERTY).name());
		context.getInput().releaseShift(); // standing: the eye is higher again
		context.waitTicks(5);
		server.runCommand("item replace entity @p hotbar.8 with minecraft:redstone_block");
		server.runCommand("tp @p -13.5 " + Y + " -12.2 0 30"); // looking at the floor just east of the switch
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse); // places the block on the floor, against the switch
		context.waitTicks(10);
		String placed = server.computeOnServer(s -> {
			StringBuilder found = new StringBuilder(s.overworld().getBlockState(at.east()).getBlock().toString());
			for (BlockPos p : BlockPos.betweenClosed(at.offset(-2, -1, -2), at.offset(2, 2, 2))) {
				if (s.overworld().getBlockState(p).is(net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK)) {
					found.append(" redstone at ").append(p.toShortString());
				}
			}
			found.append(" held ").append(s.getPlayerList().getPlayers().getFirst().getMainHandItem());
			return found.toString();
		});
		boolean closed = server.computeOnServer(s -> s.overworld().getBlockState(at).getValue(dev.nextech.mod.content.energy.PowerSwitchBlock.CLOSED));
		context.takeScreenshot("nextech-redstone-switch");
		check(mode.equals("ON_WHEN_POWERED") && placed.contains("redstone_block") && closed,
				"sneak-use set the switch to follow redstone and the placed redstone block closed it: " + mode + " / " + placed + " / " + closed);
	}

	/**
	 * A redstone-mode automation by real clicks, on the switch the player just set to "on while
	 * powered" (its redstone block keeps it closed): action "Redstone", that switch, "Off" (off while
	 * powered), every 20 ticks, saved; it runs, the switch opens against the same signal, and the list
	 * shows the mode set and the switch's mode now.
	 */
	private static void redstoneAutomation(ClientGameTestContext context, TestServerContext server) {
		BlockPos at = new BlockPos(-15, Y, -10);
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 30");
		server.runCommand("item replace entity @p hotbar.8 with minecraft:air");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the laptop opens");
		launch(context, "Automate");
		context.waitTicks(20);
		click(context, "New");
		context.waitTicks(20);
		click(context, "Cancel");
		context.waitTicks(20);
		for (String kind : new String[] {"Pulse ▸", "Switch ▸", "Gen ▸", "Battery ▸"}) {
			click(context, kind);
			context.waitTicks(20);
			if (!kind.equals("Battery ▸")) {
				click(context, "Cancel");
				context.waitTicks(20);
			}
		}
		String picker = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		check(picker.contains("Pick the switch, generator or machine") && picker.contains("(now on while powered)"), "the switch and generator picker:\n" + picker);
		int row = context.computeOnClient(c -> {
			if (!(c.screen instanceof dev.nextech.client.LaptopScreen l) || l.appView() == null) {
				return -1;
			}
			int uses = 0;
			for (dev.nextech.mod.laptop.AppView.Line line : l.appView().lines()) {
				String text = line.spans().stream().map(dev.nextech.mod.laptop.AppView.Span::text).reduce("", String::concat);
				boolean use = line.buttons().stream().anyMatch(b -> b.label().equals("Use"));
				if (use && text.contains("Power Switch") && text.contains("-15")) {
					return uses;
				}
				uses += use ? 1 : 0;
			}
			return -1;
		});
		check(row >= 0, "the switch is offered:\n" + picker);
		clickNth(context, "Use", row);
		context.waitTicks(20);
		click(context, "Off"); // off while powered (the edit page has no other "Off")
		context.waitTicks(20);
		clickBox(context);
		for (int i = 0; i < 9; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("20");
		context.takeScreenshot("nextech-app-automation-redstone-edit");
		click(context, "Save");
		context.waitTicks(60); // it runs within a second
		String stored = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream().filter(a -> a.action().isPresent())
				.map(a -> a.act().kind() + "/" + a.act().redstone() + "/" + a.mode() + "/" + a.interval() + "/" + a.last()).toList().toString());
		String state = server.computeOnServer(s -> s.overworld().getBlockState(at).getValue(dev.nextech.mod.content.energy.RedstoneControl.PROPERTY).name()
				+ "/" + (s.overworld().getBlockState(at).getValue(dev.nextech.mod.content.energy.PowerSwitchBlock.CLOSED) ? "closed" : "open"));
		String list = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-automation-redstone");
		check(stored.startsWith("[REDSTONE/OFF_WHEN_POWERED/REPEAT/20/redstone"), "the redstone automation made in the app is stored and ran: " + stored);
		check(state.equals("OFF_WHEN_POWERED/open"), "it set the switch to off while powered; the redstone block now holds it open: " + state);
		check(list.contains("redstone: off while powered (now off while powered)"), "listed with the mode:\n" + list);
		click(context, "Del");
		context.waitTicks(20);
		leave(context);
		context.waitTicks(5);
	}

	/** System chat lines the client received (the alert's chat line). */
	private static final java.util.List<String> RECEIVED = new java.util.concurrent.CopyOnWriteArrayList<>();

	/**
	 * A laptop alert by real clicks on the player's open laptop: action "Message", this laptop, trigger
	 * "Once" in 40 ticks, a typed text, saved; it arrives in this laptop's inbox (Messages tab) and as a
	 * chat line for the player.
	 */
	private static void messageAutomation(ClientGameTestContext context, TestServerContext server) {
		net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (!overlay) {
				RECEIVED.add(message.getString());
			}
		});
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 30");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the laptop opens");
		BlockPos at = context.computeOnClient(c -> ((dev.nextech.client.LaptopScreen) c.screen).data().pos());
		String hostname = context.computeOnClient(c -> ((dev.nextech.client.LaptopScreen) c.screen).data().hostname());
		launch(context, "Automate");
		context.waitTicks(20);
		click(context, "New");
		context.waitTicks(20);
		click(context, "Cancel");
		context.waitTicks(20);
		for (String kind : new String[] {"Pulse ▸", "Switch ▸", "Gen ▸", "Battery ▸", "Redstone ▸"}) {
			click(context, kind);
			context.waitTicks(20);
			if (!kind.equals("Redstone ▸")) {
				click(context, "Cancel");
				context.waitTicks(20);
			}
		}
		String picker = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		String name = "Laptop " + at.getX() + " " + at.getY() + " " + at.getZ();
		check(picker.contains("Pick the laptop to alert") && picker.contains(name + " (now on)"), "the laptop picker (" + name + "):\n" + picker);
		int row = context.computeOnClient(c -> {
			if (!(c.screen instanceof dev.nextech.client.LaptopScreen l) || l.appView() == null) {
				return -1;
			}
			int uses = 0;
			for (dev.nextech.mod.laptop.AppView.Line line : l.appView().lines()) {
				String text = line.spans().stream().map(dev.nextech.mod.laptop.AppView.Span::text).reduce("", String::concat);
				boolean use = line.buttons().stream().anyMatch(b -> b.label().equals("Use"));
				if (use && text.contains(name)) {
					return uses;
				}
				uses += use ? 1 : 0;
			}
			return -1;
		});
		check(row >= 0, "this laptop is offered");
		clickNth(context, "Use", row);
		context.waitTicks(20);
		click(context, "Once");
		context.waitTicks(20);
		clickBoxNth(context, 0); // the text
		context.getInput().typeChars("Furnace is done");
		clickBoxNth(context, 1); // the time
		for (int i = 0; i < 9; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("+40");
		context.takeScreenshot("nextech-app-automation-message-edit");
		click(context, "Save");
		context.waitTicks(20);
		String stored = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream().filter(a -> a.action().isPresent())
				.map(a -> a.act().kind() + "/" + a.act().text() + "/" + a.mode()).toList().toString());
		check(stored.equals("[MESSAGE/Furnace is done/ONCE]"), "the alert made in the app is stored: " + stored);
		context.waitTicks(60); // due 40 ticks after saving
		String inbox = server.computeOnServer(s -> s.overworld().getBlockEntity(at) instanceof dev.nextech.mod.content.network.LaptopBlockEntity l
				? l.state().inbox().toString() : "none");
		check(inbox.contains("from=automation") && inbox.contains("text=Furnace is done"), "it arrived in the laptop's inbox: " + inbox);
		check(RECEIVED.contains("[" + hostname + "] Furnace is done"), "and in the player's chat: " + RECEIVED);
		launch(context, "Messages");
		context.waitTicks(20);
		boolean shown = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l
				&& l.data().chats().stream().anyMatch(ch -> ch.kind() == dev.nextech.mod.sync.LaptopScreenPayload.AUTOMATION
						&& ch.last().equals("Furnace is done")));
		click(context, "Open"); // the most recent conversation: Automation
		context.waitTicks(25);
		shown &= context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.chatSelection().equals("auto")
				&& l.data().lines().stream().anyMatch(x -> x.text().equals("Furnace is done")));
		context.takeScreenshot("nextech-laptop-alert");
		check(shown, "the Messages tab shows the alert");
		launch(context, "Automate");
		context.waitTicks(20);
		click(context, "Del");
		context.waitTicks(20);
		leave(context);
		context.waitTicks(10);
		context.takeScreenshot("nextech-laptop-alert-chat");
	}

	/** The row (n-th "Use" button) of the open app's list whose text contains this. */
	private static int useRow(ClientGameTestContext context, String contains) {
		return context.computeOnClient(c -> {
			if (!(c.screen instanceof dev.nextech.client.LaptopScreen l) || l.appView() == null) {
				return -1;
			}
			int uses = 0;
			for (dev.nextech.mod.laptop.AppView.Line line : l.appView().lines()) {
				String text = line.spans().stream().map(dev.nextech.mod.laptop.AppView.Span::text).reduce("", String::concat);
				boolean use = line.buttons().stream().anyMatch(b -> b.label().equals("Use"));
				if (use && text.contains(contains)) {
					return uses;
				}
				uses += use ? 1 : 0;
			}
			return -1;
		});
	}

	/**
	 * A switch trigger by real clicks: Message to this laptop, trigger "Switch", the player's power
	 * switch, "Closes", a typed text, Save; then the player closes that switch by hand and the alert
	 * arrives (chat line and inbox).
	 */
	private static void switchTrigger(ClientGameTestContext context, TestServerContext server) {
		BlockPos sw = new BlockPos(-15, Y, -10);
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 30");
		server.runCommand("item replace entity @p hotbar.8 with minecraft:air");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the laptop opens");
		BlockPos at = context.computeOnClient(c -> ((dev.nextech.client.LaptopScreen) c.screen).data().pos());
		String hostname = context.computeOnClient(c -> ((dev.nextech.client.LaptopScreen) c.screen).data().hostname());
		launch(context, "Automate");
		context.waitTicks(20);
		click(context, "New");
		context.waitTicks(20);
		click(context, "Cancel");
		context.waitTicks(20);
		for (String kind : new String[] {"Pulse ▸", "Switch ▸", "Gen ▸", "Battery ▸", "Redstone ▸"}) {
			click(context, kind);
			context.waitTicks(20);
			if (!kind.equals("Redstone ▸")) {
				click(context, "Cancel");
				context.waitTicks(20);
			}
		}
		int lap = useRow(context, "Laptop " + at.getX() + " " + at.getY() + " " + at.getZ());
		check(lap >= 0, "this laptop is offered");
		clickNth(context, "Use", lap);
		context.waitTicks(20);
		click(context, "Switch"); // the trigger (the action's button reads "Message ▸")
		context.waitTicks(20);
		String picker = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		check(picker.contains("Pick the power switch to watch"), "the switch picker:\n" + picker);
		int row = useRow(context, "Power Switch -15 ");
		check(row >= 0, "the player's switch is offered:\n" + picker);
		clickNth(context, "Use", row);
		context.waitTicks(20);
		click(context, "Closes");
		context.waitTicks(20);
		clickBoxNth(context, 0); // the text: a switch trigger has no number field
		context.getInput().typeChars("Lights on");
		context.takeScreenshot("nextech-app-automation-switch-trigger");
		click(context, "Save");
		context.waitTicks(20);
		String stored = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream()
				.map(a -> a.mode() + "/" + a.trigger().flatMap(dev.nextech.mod.automation.Automation.Trigger::change).map(Enum::name).orElse("-") + "/"
						+ a.act().kind() + "/" + a.act().text()).toList().toString());
		check(stored.equals("[ON_SWITCH/CLOSE/MESSAGE/Lights on]"), "the switch trigger made in the app is stored: " + stored);
		String list = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		check(list.contains("when Power Switch -15 ") && list.contains(" closes"), "listed with its source and filter:\n" + list);
		context.takeScreenshot("nextech-app-automation-switch-list");
		leave(context);
		context.waitTicks(10);
		boolean wasClosed = server.computeOnServer(s -> s.overworld().getBlockState(sw).getValue(dev.nextech.mod.content.energy.PowerSwitchBlock.CLOSED));
		check(!wasClosed, "the switch is open (its redstone block holds it open)");
		int before = RECEIVED.size();
		server.runCommand("tp @p -14.5 " + Y + " -11.0 0 30"); // looking at the switch
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse); // closes it by hand
		context.waitTicks(30);
		boolean closedNow = server.computeOnServer(s -> s.overworld().getBlockState(sw).getValue(dev.nextech.mod.content.energy.PowerSwitchBlock.CLOSED));
		String last = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream().map(dev.nextech.mod.automation.Automation::last).toList().toString());
		context.takeScreenshot("nextech-switch-trigger-alert");
		check(closedNow, "the player closed the switch");
		check(last.equals("[message delivered]"), "the automation ran: " + last);
		check(RECEIVED.subList(before, RECEIVED.size()).contains("[" + hostname + "] Lights on"), "the alert reached the chat: " + RECEIVED);
		String inbox = server.computeOnServer(s -> s.overworld().getBlockEntity(at) instanceof dev.nextech.mod.content.network.LaptopBlockEntity l
				? l.state().inbox().toString() : "none");
		check(inbox.contains("text=Lights on"), "and the inbox: " + inbox);
		server.runOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow().of(s.getPlayerList().getPlayers().getFirst().getUUID())
				.forEach(a -> dev.nextech.mod.automation.Automations.get().orElseThrow().delete(a.id())));
	}

	/** The n-th button with this label whose line contains this text, or -1. */
	private static int rowOf(ClientGameTestContext context, String label, String contains) {
		return context.computeOnClient(c -> {
			if (!(c.screen instanceof dev.nextech.client.LaptopScreen l) || l.appView() == null) {
				return -1;
			}
			int seen = 0;
			for (dev.nextech.mod.laptop.AppView.Line line : l.appView().lines()) {
				String text = line.spans().stream().map(dev.nextech.mod.laptop.AppView.Span::text).reduce("", String::concat);
				boolean has = line.buttons().stream().anyMatch(b -> b.label().equals(label));
				if (has && text.contains(contains)) {
					return seen;
				}
				seen += has ? 1 : 0;
			}
			return -1;
		});
	}

	/**
	 * Remote breaker control by real clicks: a tripped breaker of the player's next to the laptop; the
	 * Devices app's breaker page shows it tripped; Reset closes it on the server.
	 */
	private static void breakerPage(ClientGameTestContext context, TestServerContext server) {
		BlockPos placed = server.computeOnServer(s -> {
			BlockPos laptop = new BlockPos(-10, Y, -5);
			for (BlockPos p : java.util.List.of(laptop.west(), laptop.east(), laptop.south(), laptop.west(2), laptop.east(2), laptop.south(2))) {
				if (s.overworld().getBlockState(p).isAir()) {
					s.overworld().setBlockAndUpdate(p, dev.nextech.mod.content.energy.EnergyContent.CIRCUIT_BREAKER.defaultBlockState());
					if (s.overworld().getBlockEntity(p) instanceof dev.nextech.mod.device.DeviceHostBlockEntity host) {
						host.setPendingOwner(s.getPlayerList().getPlayers().getFirst().getUUID());
					}
					return p;
				}
			}
			return null;
		});
		check(placed != null, "a free block next to the laptop for the breaker");
		context.waitTicks(10);
		String tripped = server.computeOnServer(s -> s.overworld().getBlockEntity(placed) instanceof dev.nextech.mod.content.energy.CircuitBreakerBlockEntity b
				? b.deviceId().map(id -> NexTechRuntime.energy().orElseThrow().tripBreaker(id).name()).orElse("unbound") : "none");
		check(tripped.equals("DONE"), "the breaker is tripped (by hand, on the server): " + tripped);
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 30");
		server.runCommand("item replace entity @p hotbar.8 with minecraft:air");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the laptop opens");
		launch(context, "Devices");
		context.waitTicks(30);
		String list = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		int row = rowOf(context, "Open", "Breaker");
		check(row >= 0, "the breaker is listed:\n" + list);
		clickNth(context, "Open", row);
		context.waitTicks(30);
		String page = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-devices-breaker-tripped");
		check(page.contains("Breaker TRIPPED by hand") && page.contains("Trips at"), "the breaker page:\n" + page);
		click(context, "Reset");
		context.waitTicks(30);
		boolean still = server.computeOnServer(s -> s.overworld().getBlockEntity(placed) instanceof dev.nextech.mod.content.energy.CircuitBreakerBlockEntity b
				&& NexTechRuntime.energy().orElseThrow().breakerState(b.deviceId().orElseThrow(), dev.nextech.mod.content.energy.CircuitBreakerBlockEntity.STATE)
						.tripped());
		String after = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) + "\n" + l.appView().feedback() : "no view");
		context.takeScreenshot("nextech-app-devices-breaker-reset");
		check(!still, "Reset closed the breaker on the server");
		check(after.contains("Breaker closed") && after.contains("Breaker reset"), "the page shows it closed:\n" + after);
		// protection settings by real input: Settings, a typed threshold, Set; Settings again, Auto, Done
		click(context, "Settings");
		context.waitTicks(30);
		clickBoxNth(context, 0); // the trip threshold
		for (int i = 0; i < 12; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("300");
		context.takeScreenshot("nextech-app-devices-breaker-settings");
		click(context, "Set");
		context.waitTicks(30);
		click(context, "Settings");
		context.waitTicks(30);
		click(context, "Auto");
		context.waitTicks(30);
		click(context, "Done");
		context.waitTicks(30);
		String config = server.computeOnServer(s -> s.overworld().getBlockEntity(placed) instanceof dev.nextech.mod.content.energy.CircuitBreakerBlockEntity b
				? NexTechRuntime.energy().orElseThrow().breakerState(b.deviceId().orElseThrow(), dev.nextech.mod.content.energy.CircuitBreakerBlockEntity.STATE)
						.config().toString() : "none");
		String settings = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) + "\n" + l.appView().feedback() : "no view");
		context.takeScreenshot("nextech-app-devices-breaker-protection");
		check(config.equals("Optional[BreakerConfig[threshold=300, autoReset=true, delay=200, retries=3]]"), "the settings are stored: " + config);
		check(settings.contains("Trips at 300 FE/t") && settings.contains("Reset automatic after 10 s, 3 attempts"), "the page shows them:\n" + settings);
		leave(context);
		context.waitTicks(5);
		server.runOnServer(s -> s.overworld().setBlockAndUpdate(placed, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()));
	}

	/**
	 * The presence sensor by real input: placed next to the laptop with a generator in the floor, seen
	 * detecting the player (in-world screenshot); its Devices page (a typed radius); a Presence
	 * trigger made in the Automate app; then the player walks away and back and the alert arrives.
	 */
	private static void presenceSensor(ClientGameTestContext context, TestServerContext server) {
		BlockPos placed = server.computeOnServer(s -> {
			BlockPos laptop = new BlockPos(-10, Y, -5);
			for (BlockPos p : java.util.List.of(laptop.west(), laptop.east(), laptop.south(), laptop.west(2), laptop.east(2), laptop.south(2))) {
				if (s.overworld().getBlockState(p).isAir()) {
					s.overworld().setBlockAndUpdate(p.below(), dev.nextech.mod.content.energy.EnergyContent.GENERATOR.defaultBlockState());
					if (s.overworld().getBlockEntity(p.below()) instanceof dev.nextech.mod.content.energy.GeneratorBlockEntity g) {
						g.addFuel(dev.nextech.mod.content.energy.GeneratorBlockEntity.MAX_FUEL);
					}
					s.overworld().setBlockAndUpdate(p, dev.nextech.mod.content.energy.EnergyContent.PRESENCE_SENSOR.defaultBlockState());
					if (s.overworld().getBlockEntity(p) instanceof dev.nextech.mod.device.DeviceHostBlockEntity host) {
						host.setPendingOwner(s.getPlayerList().getPlayers().getFirst().getUUID());
					}
					return p;
				}
			}
			return null;
		});
		check(placed != null, "a free block next to the laptop for the sensor");
		server.runCommand("tp @p " + (placed.getX() + 0.5) + " " + Y + " " + (placed.getZ() - 1.6) + " 0 40"); // looking down at it
		context.waitTicks(60);
		String look = server.computeOnServer(s -> s.overworld().getBlockState(placed).getValue(dev.nextech.mod.content.energy.PresenceSensorBlock.ACTIVE) + "/"
				+ s.overworld().getBlockState(placed).getValue(dev.nextech.mod.content.energy.PresenceSensorBlock.PRESENT));
		context.takeScreenshot("nextech-presence-sensor");
		check(look.equals("true/true"), "powered and detecting the player next to it: " + look);
		// its Devices page
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 30");
		server.runCommand("item replace entity @p hotbar.8 with minecraft:air");
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the laptop opens");
		BlockPos at = context.computeOnClient(c -> ((dev.nextech.client.LaptopScreen) c.screen).data().pos());
		String hostname = context.computeOnClient(c -> ((dev.nextech.client.LaptopScreen) c.screen).data().hostname());
		launch(context, "Devices");
		context.waitTicks(30);
		int row = rowOf(context, "Open", "Presence Sensor");
		check(row >= 0, "the sensor is listed");
		clickNth(context, "Open", row);
		context.waitTicks(30);
		String page = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		check(page.contains("Power on, 2 FE/t") && page.contains("someone here (1 player)") && page.contains("Radius 8 blocks"), "the sensor page:\n" + page);
		clickBoxNth(context, 0);
		for (int i = 0; i < 4; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("6");
		click(context, "Set");
		context.waitTicks(30);
		String set = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) + "\n" + l.appView().feedback() : "no view");
		context.takeScreenshot("nextech-app-devices-presence-sensor");
		check(set.contains("Radius 6 blocks") && set.contains("Radius 6 blocks"), "the radius is set:\n" + set);
		// a Presence trigger: Message to this laptop when someone arrives
		launch(context, "Automate");
		context.waitTicks(20);
		click(context, "New");
		context.waitTicks(20);
		click(context, "Cancel");
		context.waitTicks(20);
		for (String kind : new String[] {"Pulse ▸", "Switch ▸", "Gen ▸", "Battery ▸", "Redstone ▸"}) {
			click(context, kind);
			context.waitTicks(20);
			if (!kind.equals("Redstone ▸")) {
				click(context, "Cancel");
				context.waitTicks(20);
			}
		}
		int lap = useRow(context, "Laptop " + at.getX() + " " + at.getY() + " " + at.getZ());
		check(lap >= 0, "this laptop is offered");
		clickNth(context, "Use", lap);
		context.waitTicks(20);
		click(context, "Presence");
		context.waitTicks(20);
		int sensorRow = useRow(context, "Presence Sensor");
		check(sensorRow >= 0, "the sensor is offered as a source");
		clickNth(context, "Use", sensorRow);
		context.waitTicks(20);
		click(context, "Enters");
		context.waitTicks(20);
		clickBoxNth(context, 0);
		context.getInput().typeChars("Someone at the door");
		context.takeScreenshot("nextech-app-automation-presence");
		click(context, "Save");
		context.waitTicks(20);
		String stored = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream()
				.map(a -> a.mode() + "/" + a.trigger().flatMap(dev.nextech.mod.automation.Automation.Trigger::change).map(Enum::name).orElse("-") + "/"
						+ a.act().kind()).toList().toString());
		check(stored.equals("[ON_PRESENCE/CLOSE/MESSAGE]"), "the presence trigger made in the app is stored: " + stored);
		leave(context);
		context.waitTicks(10);
		// walk away (out of 6 blocks), then come back: the alert arrives
		int before = RECEIVED.size();
		server.runCommand("tp @p " + (placed.getX() + 0.5) + " " + Y + " " + (placed.getZ() + 20.5));
		context.waitTicks(40);
		check(server.computeOnServer(s -> !s.overworld().getBlockState(placed).getValue(dev.nextech.mod.content.energy.PresenceSensorBlock.PRESENT)),
				"away: nobody");
		server.runCommand("tp @p " + (placed.getX() + 0.5) + " " + Y + " " + (placed.getZ() - 1.6) + " 0 40");
		context.waitTicks(40);
		check(RECEIVED.subList(before, RECEIVED.size()).contains("[" + hostname + "] Someone at the door"), "back: the alert arrives: " + RECEIVED);
		server.runOnServer(s -> {
			var autos = dev.nextech.mod.automation.Automations.get().orElseThrow();
			autos.of(s.getPlayerList().getPlayers().getFirst().getUUID()).forEach(a -> autos.delete(a.id()));
			s.overworld().setBlockAndUpdate(placed, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
		});
	}

	/**
	 * A delayed action by real clicks: Message to this laptop every 40 ticks, "+" three times (5 s),
	 * a typed text, Save; the list shows the delay and what waits; the alert arrives after the delay.
	 */
	private static void delayedAutomation(ClientGameTestContext context, TestServerContext server) {
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 30");
		server.runCommand("item replace entity @p hotbar.8 with minecraft:air");
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the laptop opens");
		BlockPos at = context.computeOnClient(c -> ((dev.nextech.client.LaptopScreen) c.screen).data().pos());
		String hostname = context.computeOnClient(c -> ((dev.nextech.client.LaptopScreen) c.screen).data().hostname());
		launch(context, "Automate");
		context.waitTicks(20);
		click(context, "New");
		context.waitTicks(20);
		click(context, "Cancel");
		context.waitTicks(20);
		for (String kind : new String[] {"Pulse ▸", "Switch ▸", "Gen ▸", "Battery ▸", "Redstone ▸"}) {
			click(context, kind);
			context.waitTicks(20);
			if (!kind.equals("Redstone ▸")) {
				click(context, "Cancel");
				context.waitTicks(20);
			}
		}
		int lap = useRow(context, "Laptop " + at.getX() + " " + at.getY() + " " + at.getZ());
		check(lap >= 0, "this laptop is offered");
		clickNth(context, "Use", lap);
		context.waitTicks(20);
		for (int i = 0; i < 3; i++) { // no delay → 1 s → 2 s → 5 s
			click(context, "+");
			context.waitTicks(20);
		}
		clickBoxNth(context, 0); // the text
		context.getInput().typeChars("Delayed check");
		clickBoxNth(context, 1); // every … ticks
		for (int i = 0; i < 9; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("40");
		String edit = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-automation-delay-edit");
		check(edit.contains("Delay 5 s (100 t)"), "the editor shows the delay:\n" + edit);
		click(context, "Save");
		context.waitTicks(20);
		String stored = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream()
				.map(a -> a.mode() + "/" + a.interval() + "/" + a.delay() + "/" + a.act().kind()).toList().toString());
		check(stored.equals("[REPEAT/40/100/MESSAGE]"), "stored with its delay: " + stored);
		int before = RECEIVED.size();
		context.waitTicks(55); // it fires at +40: one action waits
		String list = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-automation-delay-list");
		check(list.contains("every 40 t (2 s), then 5 s") && list.contains("waiting)"), "the list shows the delay and what waits:\n" + list);
		check(RECEIVED.subList(before, RECEIVED.size()).stream().noneMatch(m -> m.endsWith("Delayed check")), "nothing yet: it waits 5 s");
		context.waitTicks(110);
		check(RECEIVED.subList(before, RECEIVED.size()).contains("[" + hostname + "] Delayed check"), "after the delay the alert arrives: " + RECEIVED);
		click(context, "Del");
		context.waitTicks(20);
		int pending = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow().pending().size());
		check(pending == 0, "deleting it cancelled what waited: " + pending);
		leave(context);
		context.waitTicks(5);
	}

	/**
	 * A condition by real clicks: Message to this laptop every 40 ticks, Condition → Switch → the
	 * player's switch → Closed → Done, Save; the list shows "if … is closed"; with the switch closed the
	 * alert arrives; opened by hand, the next run is skipped as "condition not met".
	 */
	private static void conditionalAutomation(ClientGameTestContext context, TestServerContext server) {
		BlockPos sw = new BlockPos(-15, Y, -10);
		server.runOnServer(s -> dev.nextech.mod.content.energy.PowerSwitchBlock.setClosed(s.overworld(), sw, true));
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 30");
		server.runCommand("item replace entity @p hotbar.8 with minecraft:air");
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the laptop opens");
		BlockPos at = context.computeOnClient(c -> ((dev.nextech.client.LaptopScreen) c.screen).data().pos());
		String hostname = context.computeOnClient(c -> ((dev.nextech.client.LaptopScreen) c.screen).data().hostname());
		launch(context, "Automate");
		context.waitTicks(20);
		click(context, "New");
		context.waitTicks(20);
		click(context, "Cancel");
		context.waitTicks(20);
		for (String kind : new String[] {"Pulse ▸", "Switch ▸", "Gen ▸", "Battery ▸", "Redstone ▸"}) {
			click(context, kind);
			context.waitTicks(20);
			if (!kind.equals("Redstone ▸")) {
				click(context, "Cancel");
				context.waitTicks(20);
			}
		}
		int lap = useRow(context, "Laptop " + at.getX() + " " + at.getY() + " " + at.getZ());
		check(lap >= 0, "this laptop is offered");
		clickNth(context, "Use", lap);
		context.waitTicks(20);
		click(context, "Condition");
		context.waitTicks(20);
		click(context, "Switch");
		context.waitTicks(20);
		int row = useRow(context, "Power Switch -15 ");
		check(row >= 0, "the player's switch is offered for the condition");
		clickNth(context, "Use", row);
		context.waitTicks(20);
		click(context, "Closed");
		context.waitTicks(20);
		String cond = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-automation-condition");
		check(cond.contains("Must be closed") && cond.contains("Device Power Switch -15 "), "the condition view:\n" + cond);
		click(context, "Done");
		context.waitTicks(20);
		clickBoxNth(context, 0);
		context.getInput().typeChars("Lights check");
		clickBoxNth(context, 1);
		for (int i = 0; i < 9; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("40");
		click(context, "Save");
		context.waitTicks(20);
		String stored = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream()
				.map(a -> a.condition().map(c -> c.kind().name()).orElse("none") + "/" + a.act().kind()).toList().toString());
		check(stored.equals("[SWITCH_CLOSED/MESSAGE]"), "stored with its condition: " + stored);
		int before = RECEIVED.size();
		context.waitTicks(60); // it fires at +40, the switch is closed: the alert arrives
		String list = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-automation-condition-list");
		check(list.contains("if Power Switch -15 ") && list.contains(" is closed"), "the list shows the condition:\n" + list);
		check(RECEIVED.subList(before, RECEIVED.size()).contains("[" + hostname + "] Lights check"), "condition true: the alert arrives: " + RECEIVED);
		server.runOnServer(s -> dev.nextech.mod.content.energy.PowerSwitchBlock.setClosed(s.overworld(), sw, false));
		context.waitTicks(60);
		String last = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream().map(dev.nextech.mod.automation.Automation::last).toList().toString());
		check(last.equals("[skipped: condition not met (switch open)]"), "switch opened: skipped: " + last);
		click(context, "Del");
		context.waitTicks(20);
		leave(context);
		context.waitTicks(5);
	}

	/**
	 * A generator fuel condition by real clicks: a half-full generator of the player's (not touching the
	 * laptop, so nothing burns); Message every 40 ticks, Condition → Generator → it → Below → "60" →
	 * Set %, Done, Save; the list shows "if Generator … fuel below 60%", and the alert arrives (50 % < 60 %).
	 */
	private static void fuelCondition(ClientGameTestContext context, TestServerContext server) {
		BlockPos placed = server.computeOnServer(s -> {
			BlockPos laptop = new BlockPos(-10, Y, -5);
			for (BlockPos p : java.util.List.of(laptop.west(3), laptop.east(3), laptop.south(3), laptop.west(4), laptop.east(4))) {
				if (s.overworld().getBlockState(p).isAir() && s.overworld().getBlockState(p.west()).isAir() && s.overworld().getBlockState(p.east()).isAir()) {
					s.overworld().setBlockAndUpdate(p, dev.nextech.mod.content.energy.EnergyContent.GENERATOR.defaultBlockState());
					if (s.overworld().getBlockEntity(p) instanceof dev.nextech.mod.content.energy.GeneratorBlockEntity g) {
						g.setPendingOwner(s.getPlayerList().getPlayers().getFirst().getUUID());
						g.addFuel(dev.nextech.mod.content.energy.GeneratorBlockEntity.MAX_FUEL / 2);
					}
					return p;
				}
			}
			return null;
		});
		check(placed != null, "a free spot for the generator");
		context.waitTicks(20);
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 30");
		server.runCommand("item replace entity @p hotbar.8 with minecraft:air");
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the laptop opens");
		BlockPos at = context.computeOnClient(c -> ((dev.nextech.client.LaptopScreen) c.screen).data().pos());
		String hostname = context.computeOnClient(c -> ((dev.nextech.client.LaptopScreen) c.screen).data().hostname());
		launch(context, "Automate");
		context.waitTicks(20);
		click(context, "New");
		context.waitTicks(20);
		click(context, "Cancel");
		context.waitTicks(20);
		for (String kind : new String[] {"Pulse ▸", "Switch ▸", "Gen ▸", "Battery ▸", "Redstone ▸"}) {
			click(context, kind);
			context.waitTicks(20);
			if (!kind.equals("Redstone ▸")) {
				click(context, "Cancel");
				context.waitTicks(20);
			}
		}
		int lap = useRow(context, "Laptop " + at.getX() + " " + at.getY() + " " + at.getZ());
		check(lap >= 0, "this laptop is offered");
		clickNth(context, "Use", lap);
		context.waitTicks(20);
		click(context, "Condition");
		context.waitTicks(20);
		click(context, "Generator");
		context.waitTicks(20);
		int row = useRow(context, "Generator " + placed.getX() + " " + placed.getY() + " " + placed.getZ());
		check(row >= 0, "the player's generator is offered for the condition");
		clickNth(context, "Use", row);
		context.waitTicks(20);
		click(context, "Below");
		context.waitTicks(20);
		clickBoxNth(context, 0);
		for (int i = 0; i < 4; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("60");
		click(context, "Set %");
		context.waitTicks(20);
		String cond = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-automation-condition-fuel");
		check(cond.contains("Fuel below 60%"), "the fuel condition:\n" + cond);
		click(context, "Done");
		context.waitTicks(20);
		clickBoxNth(context, 0);
		context.getInput().typeChars("Refuel soon");
		clickBoxNth(context, 1);
		for (int i = 0; i < 9; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("40");
		click(context, "Save");
		context.waitTicks(20);
		String stored = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream()
				.map(a -> a.condition().map(c -> c.kind().name() + ":" + c.threshold()).orElse("none")).toList().toString());
		check(stored.equals("[FUEL_BELOW:60]"), "stored: " + stored);
		int before = RECEIVED.size();
		context.waitTicks(60);
		String list = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-automation-condition-fuel-list");
		check(list.contains("if Generator") && list.contains("fuel below 60%"), "the list shows the condition:\n" + list);
		check(RECEIVED.subList(before, RECEIVED.size()).contains("[" + hostname + "] Refuel soon"), "50 % is below 60 %: the alert arrives: " + RECEIVED);
		click(context, "Del");
		context.waitTicks(20);
		leave(context);
		context.waitTicks(5);
		server.runOnServer(s -> s.overworld().setBlockAndUpdate(placed, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()));
	}

	/**
	 * Two conditions by real clicks: Message every 40 ticks, Condition → If: Time → Day, then And if →
	 * Generator → a half-full one of the player's → Below → "60" → Set %; the list shows "if it is day"
	 * and "and if Generator … fuel below 60%"; by day the alert arrives, at night the run is skipped and
	 * the result names the "if" slot.
	 */
	private static void andCondition(ClientGameTestContext context, TestServerContext server) {
		BlockPos laptopPos = new BlockPos(-10, Y, -5);
		BlockPos placed = server.computeOnServer(s -> {
			// the laptop has run through every scene: charged again so this one does not depend on what is left
			if (s.overworld().getBlockEntity(laptopPos) instanceof dev.nextech.mod.content.network.LaptopBlockEntity l) {
				l.setCharge(dev.nextech.mod.content.network.LaptopBlockEntity.CAPACITY);
			}
			for (BlockPos p : java.util.List.of(laptopPos.west(3), laptopPos.east(3), laptopPos.south(3), laptopPos.west(4), laptopPos.east(4))) {
				if (s.overworld().getBlockState(p).isAir() && s.overworld().getBlockState(p.west()).isAir() && s.overworld().getBlockState(p.east()).isAir()) {
					s.overworld().setBlockAndUpdate(p, dev.nextech.mod.content.energy.EnergyContent.GENERATOR.defaultBlockState());
					if (s.overworld().getBlockEntity(p) instanceof dev.nextech.mod.content.energy.GeneratorBlockEntity g) {
						g.setPendingOwner(s.getPlayerList().getPlayers().getFirst().getUUID());
						g.addFuel(dev.nextech.mod.content.energy.GeneratorBlockEntity.MAX_FUEL / 2);
					}
					return p;
				}
			}
			return null;
		});
		check(placed != null, "a free spot for the generator");
		server.runCommand("time set noon"); // day (the daylight cycle is off in this world)
		context.waitTicks(20);
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 30");
		server.runCommand("item replace entity @p hotbar.8 with minecraft:air");
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the laptop opens");
		BlockPos at = context.computeOnClient(c -> ((dev.nextech.client.LaptopScreen) c.screen).data().pos());
		String hostname = context.computeOnClient(c -> ((dev.nextech.client.LaptopScreen) c.screen).data().hostname());
		launch(context, "Automate");
		context.waitTicks(20);
		click(context, "New");
		context.waitTicks(20);
		click(context, "Cancel");
		context.waitTicks(20);
		for (String kind : new String[] {"Pulse ▸", "Switch ▸", "Gen ▸", "Battery ▸", "Redstone ▸"}) {
			click(context, kind);
			context.waitTicks(20);
			if (!kind.equals("Redstone ▸")) {
				click(context, "Cancel");
				context.waitTicks(20);
			}
		}
		int lap = useRow(context, "Laptop " + at.getX() + " " + at.getY() + " " + at.getZ());
		check(lap >= 0, "this laptop is offered");
		clickNth(context, "Use", lap);
		context.waitTicks(20);
		click(context, "Condition");
		context.waitTicks(20);
		click(context, "Time");
		context.waitTicks(20);
		click(context, "Day");
		context.waitTicks(20);
		click(context, "And if");
		context.waitTicks(20);
		click(context, "Generator");
		context.waitTicks(20);
		int row = useRow(context, "Generator " + placed.getX() + " " + placed.getY() + " " + placed.getZ());
		check(row >= 0, "the player's generator is offered for the second condition");
		clickNth(context, "Use", row);
		context.waitTicks(20);
		click(context, "Below");
		context.waitTicks(20);
		clickBoxNth(context, 0);
		for (int i = 0; i < 4; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("60");
		click(context, "Set %");
		context.waitTicks(20);
		String cond = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-automation-condition-and");
		check(cond.contains("Editing And if") && cond.contains("Device Generator") && cond.contains("Fuel below 60%"), "the second condition:\n" + cond);
		click(context, "Done");
		context.waitTicks(20);
		String page = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		check(page.contains("If it is day") && page.contains("and if Generator"), "the edit page shows both:\n" + page);
		clickBoxNth(context, 0);
		context.getInput().typeChars("Day and fuel low");
		clickBoxNth(context, 1);
		for (int i = 0; i < 9; i++) {
			context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE);
		}
		context.getInput().typeChars("40");
		click(context, "Save");
		context.waitTicks(20);
		String stored = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream()
				.map(a -> a.conditions().stream().map(c -> c.kind().name() + ":" + c.threshold()).toList().toString()).toList().toString());
		check(stored.equals("[[DAY:0, FUEL_BELOW:60]]"), "stored: " + stored);
		int before = RECEIVED.size();
		context.waitTicks(60);
		String list = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		context.takeScreenshot("nextech-app-automation-condition-and-list");
		check(list.contains("if it is day") && list.contains("and if Generator") && list.contains("fuel below 60%"), "the list shows both:\n" + list);
		check(RECEIVED.subList(before, RECEIVED.size()).contains("[" + hostname + "] Day and fuel low"), "day and 50 % < 60 %: the alert arrives: " + RECEIVED);
		// night: the first condition fails, the second still holds; skipped, naming the slot
		server.runCommand("time set midnight");
		context.waitTicks(60);
		String last = server.computeOnServer(s -> dev.nextech.mod.automation.Automations.get().orElseThrow()
				.of(s.getPlayerList().getPlayers().getFirst().getUUID()).stream().map(dev.nextech.mod.automation.Automation::last).toList().toString());
		check(last.equals("[skipped: condition not met (if: night)]"), "at night: " + last);
		server.runCommand("time set noon");
		click(context, "Del");
		context.waitTicks(20);
		leave(context);
		context.waitTicks(5);
		server.runOnServer(s -> s.overworld().setBlockAndUpdate(placed, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()));
	}

	/**
	 * M11.1 server: a Server owned by the player sits on the laptop under power from a generator above
	 * it; a laptop of another player has asked for access (recorded the way the server records it).
	 * Through real input the player opens it in the Devices app, sees the request and allows it; the
	 * server stores the grant.
	 */
	private static void serverPage(ClientGameTestContext context, TestServerContext server) {
		BlockPos laptopPos = new BlockPos(-10, Y, -5);
		BlockPos srvPos = laptopPos.above();
		java.util.UUID visitor = new java.util.UUID(0x5e7e7L, 0x1abL);
		server.runOnServer(s -> {
			ServerPlayer player = s.getPlayerList().getPlayers().getFirst();
			s.overworld().setBlockAndUpdate(srvPos, dev.nextech.mod.content.network.NetworkContent.SERVER.defaultBlockState()
					.setValue(dev.nextech.mod.content.network.ServerBlock.FACING, net.minecraft.core.Direction.NORTH));
			if (s.overworld().getBlockEntity(srvPos) instanceof dev.nextech.mod.device.DeviceHostBlockEntity host) {
				host.setPendingOwner(player.getUUID());
			}
			s.overworld().setBlockAndUpdate(srvPos.above(), dev.nextech.mod.content.energy.EnergyContent.GENERATOR.defaultBlockState());
			if (s.overworld().getBlockEntity(srvPos.above()) instanceof dev.nextech.mod.content.energy.GeneratorBlockEntity g) {
				g.addFuel(dev.nextech.mod.content.energy.GeneratorBlockEntity.MAX_FUEL);
			}
			if (s.overworld().getBlockEntity(laptopPos) instanceof LaptopBlockEntity l) {
				l.setCharge(LaptopBlockEntity.CAPACITY);
				l.switchOn();
			}
		});
		context.waitTicks(30);
		boolean configured = server.computeOnServer(s -> {
			if (!(s.overworld().getBlockEntity(srvPos) instanceof dev.nextech.mod.content.network.ServerBlockEntity srv) || srv.deviceId().isEmpty()) {
				return false;
			}
			dev.nextech.core.service.ServiceAccess access = srv.state().access().ask(visitor, "visitor-laptop", false, s.overworld().getGameTime()).access();
			return srv.setState(srv.state().withName("Base server").withAccess(access));
		});
		check(configured, "the server is bound and configured");
		boolean powered = server.computeOnServer(s -> s.overworld().getBlockEntity(srvPos) instanceof dev.nextech.mod.content.network.ServerBlockEntity srv
				&& srv.hasPower());
		check(powered, "the server is powered by the generator on it");
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 5");
		context.waitTicks(10);
		context.takeScreenshot("nextech-server");
		server.runCommand("tp @p -9.5 " + Y + " -7.0 0 30");
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the player's laptop opens");
		launch(context, "Devices");
		context.waitTicks(30);
		int index = context.computeOnClient(c -> {
			if (!(c.screen instanceof dev.nextech.client.LaptopScreen l) || l.appView() == null) {
				return -1;
			}
			int n = 0;
			for (dev.nextech.mod.laptop.AppView.Line line : l.appView().lines()) {
				boolean open = line.buttons().stream().anyMatch(b -> b.label().equals("Open"));
				if (open && line.spans().stream().anyMatch(sp -> sp.text().startsWith("Server Base server"))) {
					return n;
				}
				if (open) {
					n++;
				}
			}
			return -1;
		});
		check(index >= 0, "the Devices list shows the server");
		clickNth(context, "Open", index);
		context.waitTicks(30);
		String page = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		check(page.contains("Waiting requests 1/8") && page.contains("visitor-laptop") && page.contains("Allowed laptops 0/16")
				&& page.contains("shown to laptops") && !page.contains("Read only"), "the server page:\n" + page);
		context.takeScreenshot("nextech-app-devices-server");
		click(context, "Allow view");
		context.waitTicks(20);
		int grants = server.computeOnServer(s -> s.overworld().getBlockEntity(srvPos) instanceof dev.nextech.mod.content.network.ServerBlockEntity srv
				? (int) srv.state().grants().stream().filter(g -> g.laptop().equals(visitor)).count() : -1);
		check(grants == 1, "the click allowed the visitor's laptop: " + grants);
		String after = context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				? viewText(l.appView()) : "no view");
		check(after.contains("Allowed laptops 1/16") && after.contains("Waiting requests 0/8"), "the page shows the grant:\n" + after);
		context.takeScreenshot("nextech-app-devices-server-allowed");
		leave(context);
		context.waitTicks(5);
	}

	private static String appText(ClientGameTestContext context) {
		return context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null ? viewText(l.appView()) : "no view");
	}

	/** Waits (up to about 10 s) until the focused app window shows the text. */
	private static String waitForText(ClientGameTestContext context, String expected) {
		String t = "";
		for (int i = 0; i < 20; i++) {
			context.waitTicks(10);
			t = appText(context);
			if (t.contains(expected)) {
				return t;
			}
		}
		check(false, "the app never showed \"" + expected + "\":\n" + t);
		return t;
	}

	/** Clicks the first visible (non-desktop) button with the label without waiting afterwards. */
	private static void pressNoWait(ClientGameTestContext context, String label) {
		double[] at = context.computeOnClient(c -> {
			double scale = c.getWindow().getGuiScale();
			for (net.minecraft.client.gui.components.events.GuiEventListener child : c.screen.children()) {
				if (child instanceof net.minecraft.client.gui.components.Button b && b.visible && b.getMessage().getString().equals(label)
						&& !dev.nextech.client.LaptopScreen.isShellWidget(child)) {
					return new double[] {(b.getX() + b.getWidth() / 2.0) * scale, (b.getY() + b.getHeight() / 2.0) * scale};
				}
			}
			return null;
		});
		check(at != null, "no visible button \"" + label + "\"");
		context.getInput().setCursorPos(at[0], at[1]);
		context.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT);
	}

	/** Index of the line's "Open" button among the "Open" buttons of the focused app view, for the line that has the text. */
	private static int openIndex(ClientGameTestContext context, String text) {
		return context.computeOnClient(c -> {
			if (!(c.screen instanceof dev.nextech.client.LaptopScreen l) || l.appView() == null) {
				return -1;
			}
			int n = 0;
			for (dev.nextech.mod.laptop.AppView.Line line : l.appView().lines()) {
				boolean open = line.buttons().stream().anyMatch(b -> b.label().equals("Open"));
				if (open && line.spans().stream().anyMatch(sp -> sp.text().contains(text))) {
					return n;
				}
				if (open) {
					n++;
				}
			}
			return -1;
		});
	}

	/**
	 * M11.2 Services through real input: a server of another player ("Plant", on the switch's north
	 * port, under power) is listed; the player opens it (no access), requests access (pending); its
	 * owner allows it (as the Devices app does, on the server); Refresh shows the access, Status the
	 * summary, Next the devices, Report saves it to Files; without power the status is stale and the
	 * server offline.
	 */
	private static void servicesApp(ClientGameTestContext context, TestServerContext server) {
		BlockPos laptopPos = new BlockPos(-6, Y, -5); // the wireless laptop of the router's access point (see powerCut)
		BlockPos srvPos = new BlockPos(3, Y, -2);
		java.util.UUID otherOwner = new java.util.UUID(0x0711eeL, 0x2L);
		boolean free = server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(3, Y, -1)).isAir() && s.overworld().getBlockState(srvPos).isAir());
		check(free, "the switch's north side is free");
		server.runOnServer(s -> {
			s.overworld().setBlockAndUpdate(srvPos, dev.nextech.mod.content.network.NetworkContent.SERVER.defaultBlockState()
					.setValue(dev.nextech.mod.content.network.ServerBlock.FACING, net.minecraft.core.Direction.WEST));
			if (s.overworld().getBlockEntity(srvPos) instanceof dev.nextech.mod.device.DeviceHostBlockEntity host) {
				host.setPendingOwner(otherOwner);
			}
			if (s.overworld().getBlockEntity(laptopPos) instanceof LaptopBlockEntity l) {
				l.setCharge(LaptopBlockEntity.CAPACITY);
				l.switchOn();
			}
		});
		generator(server, 3, Y - 1, -2);
		context.waitTicks(40);
		boolean named = server.computeOnServer(s -> s.overworld().getBlockEntity(srvPos) instanceof dev.nextech.mod.content.network.ServerBlockEntity srv
				&& srv.setState(srv.state().withName("Plant")));
		check(named, "the server is bound");
		server.runCommand("nextech cable place 3 " + Y + " -1"); // after the server is bound: a cable links the devices beside it when laid
		boolean listed = false;
		for (int i = 0; i < 20 && !listed; i++) {
			context.waitTicks(10);
			listed = server.computeOnServer(s -> s.overworld().getBlockEntity(laptopPos) instanceof LaptopBlockEntity l
					&& l.services().discover().stream().anyMatch(f -> f.name().equals("Plant")));
		}
		String why = server.computeOnServer(s -> {
			if (!(s.overworld().getBlockEntity(laptopPos) instanceof LaptopBlockEntity l) || l.deviceId().isEmpty()
					|| !(s.overworld().getBlockEntity(srvPos) instanceof dev.nextech.mod.content.network.ServerBlockEntity srv) || srv.deviceId().isEmpty()) {
				return "not bound";
			}
			dev.nextech.core.network.NetworkEngine e = dev.nextech.mod.NexTechRuntime.network().orElseThrow().engine();
			return "laptop " + l.connectionStatus() + ", server online " + e.info(srv.deviceId().get()).map(dev.nextech.api.network.NetworkDeviceInfo::online)
					.orElse(false) + ", power " + srv.hasPower() + ", route " + e.route(l.deviceId().get(), srv.deviceId().get()).reachable();
		});
		check(listed, "the laptop reaches the new server: " + why);
		server.runCommand("tp @p -5.5 " + Y + " -7.0 0 30");
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the player's laptop opens");
		launch(context, "Services");
		String browse = waitForText(context, "Plant");
		check(browse.contains("Servers this laptop can reach") && browse.contains("Saved servers 0/8"), "browse:\n" + browse);
		context.takeScreenshot("nextech-services-browse");
		clickNth(context, "Open", openIndex(context, "Plant"));
		String details = waitForText(context, "Access no access");
		check(details.contains("State online") && details.contains("Services Status"), "details:\n" + details);
		context.takeScreenshot("nextech-services-server");
		context.waitTicks(12); // the page's own access check went out just now
		click(context, "Request access");
		waitForText(context, "request pending");
		context.takeScreenshot("nextech-services-pending");
		// the owner allows it (the Devices app's Allow, done on the server for the owner who is not playing here)
		boolean allowed = server.computeOnServer(s -> {
			if (!(s.overworld().getBlockEntity(srvPos) instanceof dev.nextech.mod.content.network.ServerBlockEntity srv)
					|| !(s.overworld().getBlockEntity(laptopPos) instanceof LaptopBlockEntity l) || l.deviceId().isEmpty()) {
				return false;
			}
			java.util.Optional<dev.nextech.core.service.ServiceAccess> next = srv.state().access().approve(l.deviceId().get().uuid(),
					dev.nextech.core.service.AccessLevel.VIEW);
			return next.isPresent() && srv.setState(srv.state().withAccess(next.get()));
		});
		check(allowed, "the request was waiting at the server and is allowed");
		context.waitTicks(12);
		click(context, "Refresh");
		waitForText(context, "view (allowed)");
		context.waitTicks(12);
		click(context, "Status");
		String status = waitForText(context, "Updated ");
		check(status.contains("Production ") && status.contains("Devices ") && status.contains("page 1 of"), "status:\n" + status);
		context.takeScreenshot("nextech-services-status");
		context.waitTicks(12);
		click(context, "Next");
		String devices = waitForText(context, "this server");
		check(devices.contains("page 2 of"), "device page:\n" + devices);
		context.takeScreenshot("nextech-services-devices");
		click(context, "Report");
		context.waitTicks(10);
		click(context, "Save");
		context.waitTicks(20);
		boolean saved = server.computeOnServer(s -> s.overworld().getBlockEntity(laptopPos) instanceof LaptopBlockEntity l
				&& l.state().fileStore().byName("Plant status").isPresent());
		check(saved, "the report is in the laptop's Files");
		String after = appText(context);
		context.takeScreenshot("nextech-services-report-saved");
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen l && l.appView() != null
				&& l.appView().feedback().equals("Saved to Files as Plant status")), "the app says where it went:\n" + after);
		// no power: the status is kept but marked stale, the server offline
		server.runCommand("setblock 3 " + (Y - 1) + " -2 minecraft:smooth_stone");
		String stale = waitForText(context, "STALE");
		check(stale.contains("server offline (unloaded or no power)"), "offline:\n" + stale);
		context.takeScreenshot("nextech-services-offline");
		leave(context);
		context.waitTicks(5);
	}

	/**
	 * M11.3 controls through real input, on the "Plant" server of the previous scene (another player
	 * owns it): its power back, two switches and a battery of that owner exposed (as the owner does in
	 * the Devices app), one switch then unloaded. With VIEW the server page says controls are not
	 * available; once the grant is CONTROL, Controls lists the points (the unloaded one unavailable);
	 * "On" shows the pending request, then "Done"; a point the owner removed meanwhile is refused.
	 */
	private static void controlsApp(ClientGameTestContext context, TestServerContext server) {
		BlockPos laptopPos = new BlockPos(-6, Y, -5);
		BlockPos srvPos = new BlockPos(3, Y, -2);
		BlockPos sw1 = new BlockPos(5, Y, -3);
		BlockPos sw2 = new BlockPos(5, Y, -5);
		BlockPos bat = new BlockPos(7, Y, -3);
		java.util.UUID otherOwner = new java.util.UUID(0x0711eeL, 0x2L);
		// that laptop was placed by command (no owner): the player uses its controls as an operator (the existing rule)
		server.runOnServer(s -> {
			ServerPlayer p = s.getPlayerList().getPlayers().getFirst();
			s.getPlayerList().op(p.nameAndId());
		});
		generator(server, 3, Y - 1, -2); // the previous scene took its power away
		server.runOnServer(s -> {
			for (BlockPos p : new BlockPos[] {sw1, sw2, bat}) {
				s.overworld().setBlockAndUpdate(p, (p.equals(bat) ? dev.nextech.mod.content.energy.EnergyContent.BATTERY
						: dev.nextech.mod.content.energy.EnergyContent.POWER_SWITCH).defaultBlockState());
				if (s.overworld().getBlockEntity(p) instanceof dev.nextech.mod.device.DeviceHostBlockEntity h) {
					h.setPendingOwner(otherOwner);
				}
			}
			if (s.overworld().getBlockEntity(laptopPos) instanceof LaptopBlockEntity l) {
				l.setCharge(LaptopBlockEntity.CAPACITY);
			}
		});
		context.waitTicks(40);
		boolean exposed = server.computeOnServer(s -> {
			if (!(s.overworld().getBlockEntity(srvPos) instanceof dev.nextech.mod.content.network.ServerBlockEntity srv)) {
				return false;
			}
			java.util.List<dev.nextech.core.service.ControlPoint> points = new java.util.ArrayList<>();
			for (BlockPos p : new BlockPos[] {sw1, sw2, bat}) {
				java.util.Optional<dev.nextech.api.device.DeviceId> id = s.overworld().getBlockEntity(p) instanceof dev.nextech.mod.device.DeviceHostBlockEntity h
						? h.deviceId() : java.util.Optional.empty();
				if (id.isEmpty()) {
					return false;
				}
				dev.nextech.core.service.ControlCapability cap = p.equals(bat) ? dev.nextech.core.service.ControlCapability.BATTERY_MODE
						: dev.nextech.core.service.ControlCapability.SWITCH;
				// the Devices app's own check: a device of the server's scope with that capability
				if (dev.nextech.mod.service.ServerControls.exposable(srv, id.get().uuid(), cap).isEmpty()) {
					return false;
				}
				points.add(new dev.nextech.core.service.ControlPoint(java.util.UUID.randomUUID(), id.get().uuid(), cap, p.equals(bat) ? "Battery" : "Power Switch"));
			}
			return srv.setState(srv.state().withControls(points));
		});
		check(exposed, "the owner's switches and battery are exposed");
		boolean online = false;
		for (int i = 0; i < 20 && !online; i++) {
			context.waitTicks(10);
			online = server.computeOnServer(s -> s.overworld().getBlockEntity(laptopPos) instanceof LaptopBlockEntity l
					&& l.services().discover().stream().anyMatch(f -> f.name().equals("Plant")));
		}
		check(online, "the server is back online");
		server.runCommand("tp @p -5.5 " + Y + " -7.0 0 30");
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		check(context.computeOnClient(c -> c.screen instanceof dev.nextech.client.LaptopScreen), "the laptop opens");
		launch(context, "Services");
		context.waitTicks(20);
		String start = appText(context);
		if (start.contains("page 1 of")) {
			click(context, "Back"); // the window kept the status view of the previous scene
		} else if (start.contains("Servers this laptop can reach")) {
			waitForText(context, "Plant");
			clickNth(context, "Open", openIndex(context, "Plant")); // it opened again at Browse
		}
		waitForText(context, "Access ");
		context.waitTicks(12);
		click(context, "Refresh");
		String viewOnly = waitForText(context, "Controls: not available (this laptop has view access).");
		check(viewOnly.contains("view (allowed)"), "VIEW page:\n" + viewOnly);
		context.takeScreenshot("nextech-services-view-only");
		// the owner makes the grant CONTROL (the Devices app's "Make control") and one switch is unloaded
		boolean upgraded = server.computeOnServer(s -> {
			if (!(s.overworld().getBlockEntity(srvPos) instanceof dev.nextech.mod.content.network.ServerBlockEntity srv)
					|| !(s.overworld().getBlockEntity(laptopPos) instanceof LaptopBlockEntity l) || l.deviceId().isEmpty()
					|| !(s.overworld().getBlockEntity(sw2) instanceof dev.nextech.mod.device.DeviceHostBlockEntity h)) {
				return false;
			}
			java.util.Optional<dev.nextech.core.service.ServiceAccess> next = srv.state().access().setLevel(l.deviceId().get().uuid(),
					dev.nextech.core.service.AccessLevel.CONTROL);
			dev.nextech.mod.NexTechRuntime.devices().orElseThrow().hostUnloaded(s.overworld(), h);
			return next.isPresent() && srv.setState(srv.state().withAccess(next.get()));
		});
		check(upgraded, "the grant is now CONTROL");
		context.waitTicks(12);
		click(context, "Refresh");
		String control = waitForText(context, "control (allowed)");
		check(!control.contains("Controls: not available"), "CONTROL page:\n" + control);
		context.takeScreenshot("nextech-services-control");
		context.waitTicks(12);
		click(context, "Controls");
		String list = waitForText(context, "Updated ");
		check(list.contains("Switch Power Switch") && list.contains("UNAVAILABLE: the device is not loaded") && list.contains("Battery mode Battery"),
				"controls list:\n" + list);
		context.takeScreenshot("nextech-services-controls");
		context.waitTicks(12);
		pressNoWait(context, "On"); // the view sent back for the click shows the request waiting, until the next refresh
		context.waitTicks(1);
		String pending = appText(context);
		context.takeScreenshot("nextech-services-control-pending");
		check(pending.contains("Waiting for the server: Switch Power Switch: On") || pending.contains("Done: switch turned on"), "after On:\n" + pending);
		String done = waitForText(context, "Done: switch turned on");
		boolean on = server.computeOnServer(s -> s.overworld().getBlockEntity(sw1) instanceof dev.nextech.mod.content.energy.PowerSwitchBlockEntity sw
				&& sw.switchClosed());
		check(on, "the switch is on");
		waitForText(context, "  on\n"); // the list asked again shows the new state
		context.takeScreenshot("nextech-services-control-done");
		// the owner removes the battery's exposure; the laptop's list still shows it: the server refuses
		boolean removed = server.computeOnServer(s -> s.overworld().getBlockEntity(srvPos) instanceof dev.nextech.mod.content.network.ServerBlockEntity srv
				&& srv.setState(srv.state().withControls(srv.state().controls().stream()
						.filter(p -> p.capability() != dev.nextech.core.service.ControlCapability.BATTERY_MODE).toList())));
		check(removed, "the battery's exposure is removed");
		context.waitTicks(25); // 20 ticks between one laptop's operations
		click(context, "Charge");
		String refused = waitForText(context, "Refused (not exposed)");
		context.takeScreenshot("nextech-services-control-refused");
		boolean untouched = server.computeOnServer(s -> s.overworld().getBlockEntity(bat) instanceof dev.nextech.mod.content.energy.BatteryBlockEntity b
				&& b.mode() == dev.nextech.core.energy.StorageMode.BOTH);
		check(untouched, "the battery is untouched:\n" + refused + "\n" + done);
		server.runOnServer(s -> {
			ServerPlayer p = s.getPlayerList().getPlayers().getFirst();
			s.getPlayerList().deop(p.nameAndId());
		});
		leave(context);
		context.waitTicks(5);
	}

	/** Clicks the first visible button with this label on the open screen. */
	private static void click(ClientGameTestContext context, String label) {
		double[] at = context.computeOnClient(c -> {
			double scale = c.getWindow().getGuiScale();
			for (net.minecraft.client.gui.components.events.GuiEventListener child : c.screen.children()) {
				if (child instanceof net.minecraft.client.gui.components.Button b && b.visible && b.getMessage().getString().equals(label)
						&& !dev.nextech.client.LaptopScreen.isShellWidget(child)) {
					return new double[] {(b.getX() + b.getWidth() / 2.0) * scale, (b.getY() + b.getHeight() / 2.0) * scale};
				}
			}
			return null;
		});
		check(at != null, "no visible button \"" + label + "\"");
		context.getInput().setCursorPos(at[0], at[1]);
		context.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(5);
	}

	/** Clicks the first visible text box on the open screen. */
	private static void clickBox(ClientGameTestContext context) {
		double[] at = context.computeOnClient(c -> {
			double scale = c.getWindow().getGuiScale();
			for (net.minecraft.client.gui.components.events.GuiEventListener child : c.screen.children()) {
				if (child instanceof net.minecraft.client.gui.components.EditBox b && b.visible) {
					return new double[] {(b.getX() + b.getWidth() / 2.0) * scale, (b.getY() + b.getHeight() / 2.0) * scale};
				}
			}
			return null;
		});
		check(at != null, "no visible text box");
		context.getInput().setCursorPos(at[0], at[1]);
		context.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
	}

	private static int cellAt(TestServerContext server, int x, int y, int z) {
		return server.computeOnServer(s -> NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow()
				.service(s.overworld()).world().cellAt(new CablePos(x, y, z)));
	}

	private static final int[][] TERMINALS = {{-3, Y, 0}, {6, Y, 0}, {3, Y, 3}, {-5, Y, 5}};

	private static String address(String description) {
		int i = description.indexOf("address=");
		return i < 0 ? "none" : description.substring(i + 8, description.indexOf(';', i));
	}

	private static boolean hasBackup(java.nio.file.Path dir) {
		try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.list(dir)) {
			return files.anyMatch(f -> f.getFileName().toString().startsWith("nextech_cable_chunks.idx.bak-"));
		} catch (java.io.IOException e) {
			return false;
		}
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	private static String describe(TestServerContext server, int x, int y, int z) {
		return server.computeOnServer(s -> {
			StringBuilder out = new StringBuilder();
			if (s.overworld().getBlockEntity(new BlockPos(x, y, z)) instanceof NetworkBlockEntity host) {
				host.describe((label, value) -> out.append(label).append('=').append(value).append("; "));
			}
			return out.toString();
		});
	}

	private static void setChannel(TestServerContext server, int x, int y, int z, int channel) {
		server.runOnServer(s -> {
			if (s.overworld().getBlockEntity(new BlockPos(x, y, z)) instanceof TerminalBlockEntity terminal) {
				terminal.setSettings(new TerminalState(channel, terminal.settings().wifiKey()));
			}
		});
	}

	private static void generator(TestServerContext server, int x, int y, int z) {
		set(server, x, y, z, "nextech:generator");
		server.runCommand("nextech energy fuel " + x + " " + y + " " + z + " 2560000");
	}

	private static void set(TestServerContext server, int x, int y, int z, String block) {
		server.runCommand("setblock " + x + " " + y + " " + z + " " + block);
	}

	/** Opens (or brings to the front) a laptop application through the desktop's launcher, with real clicks. */
	private static void launch(ClientGameTestContext context, String title) {
		clickShell(context, "start", "Apps");
		clickShell(context, "launcher", title);
	}

	/** Closes every window, then the screen: windows stay open until the laptop shuts down, and the next scene wants an empty desktop. */
	private static void leave(ClientGameTestContext context) {
		context.runOnClient(c -> {
			if (c.screen instanceof dev.nextech.client.LaptopScreen l) {
				l.windows().closeAll();
			}
		});
		context.waitTicks(2);
		context.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE);
	}

	/** Clicks one of the laptop desktop's own buttons (see LaptopScreen#shellButton) with real input. */
	private static void clickShell(ClientGameTestContext context, String kind, String label) {
		double[] at = context.computeOnClient(mc -> {
			if (!(mc.screen instanceof dev.nextech.client.LaptopScreen l)) {
				return null;
			}
			double scale = mc.getWindow().getGuiScale();
			return l.shellButton(kind, label)
					.map(b -> new double[] {(b.getX() + b.getWidth() / 2.0) * scale, (b.getY() + b.getHeight() / 2.0) * scale}).orElse(null);
		});
		check(at != null, "the desktop " + kind + " button \"" + label + "\" is shown");
		if (at != null) {
			context.getInput().setCursorPos(at[0], at[1]);
			context.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT);
		}
		context.waitTicks(5);
	}

}
