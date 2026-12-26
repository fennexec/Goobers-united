package dev.nextech.gametest;

import dev.nextech.client.LaptopScreen;
import dev.nextech.mod.api.machine.Fastening;
import dev.nextech.mod.content.kit.Assembly;
import dev.nextech.mod.content.network.LaptopBlock;
import dev.nextech.mod.content.network.NetworkBlock;
import org.lwjgl.glfw.GLFW;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.TerminalBlock;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Two real clients on one real dedicated server (scripts/multiplayer-test.sh). PlayerA is an
 * operator and drives the test; PlayerB is an ordinary player who acts when A asks (through files
 * in the sync directory). Everything a player does goes through real key presses (use, sneak-use,
 * hotbar) or chat commands; observations are what each client receives (chat, action bar, block
 * states). Every check is logged as {@code MP-CHECK PASS|FAIL}; the run fails if any check failed.
 * Runs only when {@code nextech.mp.role} is set.
 */
public final class NexTechMultiplayerClientTest implements FabricClientGameTest {
	private static final String ADDRESS = "localhost:25599";
	private static final int Y = -60;
	private static final BlockPos T1 = new BlockPos(-4, Y, 0);
	private static final BlockPos GLASS = new BlockPos(-2, Y, 0);
	private static final BlockPos ROUTER = new BlockPos(0, Y, 0);
	private static final BlockPos SWITCH = new BlockPos(3, Y, 0);
	private static final BlockPos T2 = new BlockPos(5, Y, 0);
	private static final BlockPos AP = new BlockPos(0, Y, 3);
	private static final BlockPos T3 = new BlockPos(-6, Y, 8);
	private static final BlockPos T4 = new BlockPos(70, Y, 3);
	private static final BlockPos L1 = new BlockPos(-6, Y, -6);
	private static final BlockPos L2 = new BlockPos(-4, Y, -6);
	/** A's own laptop (M11.2), placed by hand beside A's server, powered by the server's generator. */
	private static final BlockPos L3 = new BlockPos(-6, Y, -11);
	/** B's own laptop (M11.4), placed by hand by B, on the wireless network of an access point on the laptops' router. */
	private static final BlockPos L4 = new BlockPos(-1, Y, -6);
	/** A battery placed by command (no owner): A (operator) may configure it, B may not. */
	private static final BlockPos BAT = new BlockPos(-8, Y, -6);
	private static final String MAIL = "lab report ready";
	private static final String QUEUED_MAIL = "read this when you are back";
	private static final String GROUP_MAIL = "group meeting at dusk";
	private static final String FROM_B = "hello from B";
	private static final String MP_FILE = "mp-notes";
	private static final String MP_TEXT = "shared from A";
	private static final Pattern REPLY = Pattern.compile("Reply from (\\S+) \\(terminal at (-?\\d+ -?\\d+ -?\\d+)\\)");

	private static final List<String> CHAT = new CopyOnWriteArrayList<>();
	private static boolean listening;

	private final List<String> failures = new ArrayList<>();
	private Path sync;
	private String role;

	@Override
	public void runTest(ClientGameTestContext context) {
		role = System.getProperty("nextech.mp.role");
		if (role == null) {
			return;
		}
		sync = Path.of(System.getProperty("nextech.mp.sync"));
		if (Files.exists(sync.resolve("scenario-bank"))) {
			return; // the battery-bank scenario (BatteryBankMultiplayerClientTest, scripts/bank-multiplayer-test.sh)
		}
		// Two windows share one desktop and only one has focus: without this, the other opens the pause
		// menu, which swallows its key presses and clicks.
		context.runOnClient(mc -> {
			mc.options.pauseOnLostFocus = false;
			mc.options.enableVsync().set(false); // a hidden window with vsync gets hardly any frames (Wayland), and ticks wait for frames
			mc.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
		});
		if (!listening) {
			listening = true;
			ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
				String text = message.getString();
				CHAT.add(text);
				System.out.println("[MP " + System.getProperty("nextech.mp.role") + " chat" + (overlay ? " overlay" : "") + "] " + text);
			});
		}
		if (role.equals("A")) {
			runA(context);
		} else {
			runB(context);
		}
		log("finished with " + failures.size() + " failed checks");
		if (!failures.isEmpty()) {
			throw new AssertionError("multiplayer checks failed: " + failures);
		}
	}

	// ====================================================================== player A (operator, owner)

	private int requests;

	private void runA(ClientGameTestContext ctx) {
		connect(ctx);
		touch("A-joined", "");
		awaitFile(ctx, "B-joined", 6000);
		cmd(ctx, "time set noon");
		cmd(ctx, "weather clear");
		cmd(ctx, "gamemode creative @a");
		give(ctx, "@s", 0, "nextech:router");
		give(ctx, "@s", 1, "nextech:access_point");
		give(ctx, "@s", 2, "nextech:network_cable 64");
		give(ctx, "@s", 3, "nextech:network_analyzer");
		give(ctx, "@s", 4, "minecraft:paper[custom_name=\"secret\"]");
		give(ctx, "PlayerB", 0, "nextech:network_cable 64");
		give(ctx, "PlayerB", 1, "nextech:network_analyzer");
		give(ctx, "PlayerB", 2, "minecraft:paper[custom_name=\"secret\"]");
		tp(ctx, "@s", 0.5, -3.5);
		tp(ctx, "PlayerB", 2.5, -5.5);
		pause(ctx, 60); // let the area load around the players
		set(ctx, T1, "nextech:terminal");
		set(ctx, SWITCH, "nextech:network_switch");
		set(ctx, T2, "nextech:terminal");
		set(ctx, T3, "nextech:terminal");
		set(ctx, T4, "nextech:terminal");
		set(ctx, GLASS, "minecraft:glass");

		// Real input: A places the router and the access point (so A owns them).
		tp(ctx, "@s", 0.5, -3.5);
		slot(ctx, 0);
		lookAt(ctx, 0.5, Y, 0.5);
		use(ctx);
		tp(ctx, "@s", 0.5, 6.5);
		slot(ctx, 1);
		lookAt(ctx, 0.5, Y, 3.5);
		use(ctx);
		pause(ctx, 20);
		check(blockAt(ctx, ROUTER).is(NetworkContent.ROUTER), "A: the router placed by A's real input is in A's client world");
		check(blockAt(ctx, AP).is(NetworkContent.ACCESS_POINT), "A: the access point placed by A's real input is in A's client world");
		// Network devices and terminals need electricity: a fuelled generator in the floor under each.
		for (BlockPos device : new BlockPos[] {ROUTER, SWITCH, AP, T1, T2, T3, T4}) {
			generator(ctx, device.below());
		}
		pause(ctx, 40);

		// Cables: commands, plus one laid by real input inside the glass.
		cable(ctx, -3, Y, 0);
		tp(ctx, "@s", -1.5, -3.5);
		slot(ctx, 2);
		int mark = CHAT.size();
		lookAt(ctx, -1.5, Y + 0.5, 0.0);
		use(ctx);
		check(awaitChat(ctx, mark, "Cable placed", 60) != null, "A: real use of a cable on the glass lays a cable (action bar)");
		cable(ctx, -1, Y, 0);
		cable(ctx, 1, Y, 0);
		cable(ctx, 2, Y, 0);
		cable(ctx, 4, Y, 0);
		cable(ctx, 0, Y, 1);
		cable(ctx, 0, Y, 2);
		pause(ctx, 80);
		screenshot(ctx, "mp-a-overview");
		assembly(ctx);

		// Analyzer: A, then B, on the glass.
		slot(ctx, 3);
		mark = CHAT.size();
		lookAt(ctx, -1.5, Y + 0.5, 0.0);
		use(ctx);
		check(awaitChat(ctx, mark, "cable: linked", 60) != null, "A: the analyzer shows the cable inside the glass as linked");
		tp(ctx, "PlayerB", -1.0, -4.5);
		resultOfB(ctx, "analyze-glass");

		// Router and switch connectivity, wireless: ping from T1 by A's real use with an empty hand.
		Map<String, String> before = ping(ctx);
		check(before.containsKey("5 -60 0"), "A: T2 behind router and switch answers a ping " + before);
		check(before.containsKey("-6 -60 8"), "A: T3 (wireless, no cable) answers a ping " + before);
		check(!before.containsKey("70 -60 3"), "A: T4 at 70 blocks (outside 64) does not answer " + before);
		check(statusContains(ctx, T4, "connected: nothing"), "A: T4 outside the access point's range is not connected");
		cmd(ctx, "nextech net wifi 0 " + Y + " 3 range 128");
		check(awaitStatus(ctx, T4, "connected: wireless", 200), "A: after range 128, T4 joins the access point");

		// Redstone: A pulses T1; B (and A) see T2 light up in their own client worlds.
		tp(ctx, "PlayerB", 4.5, -4.5);
		pause(ctx, 20);
		int n = request(ctx, "observe-lit");
		awaitFile(ctx, "ack-" + n, 1200);
		set(ctx, new BlockPos(-5, Y, 0), "minecraft:redstone_block");
		boolean seenByA = waitUntil(ctx, 100, mc -> lit(mc, T2));
		check(seenByA, "A: T2 lights up in A's client after a redstone pulse into T1");
		checkResult(ctx, n);
		set(ctx, new BlockPos(-5, Y, 0), "minecraft:air");

		// B takes a cable out (real sneak-use); A sees the effect; A puts it back.
		tp(ctx, "PlayerB", 1.5, -3.5);
		resultOfB(ctx, "remove-cell");
		mark = CHAT.size();
		cmd(ctx, "nextech cable info 1 " + Y + " 0");
		check(awaitChat(ctx, mark, "cable: none", 60) != null, "A: the cable B removed is gone on the server");
		pause(ctx, 60);
		Map<String, String> cut = ping(ctx);
		check(!cut.containsKey("5 -60 0") && cut.containsKey("-6 -60 8"), "A: with the cable cut, T2 no longer answers, T3 still does " + cut);
		cable(ctx, 1, Y, 0);
		pause(ctx, 80);
		Map<String, String> back = ping(ctx);
		check(back.containsKey("5 -60 0"), "A: with the cable back, T2 answers again " + back);

		// Permissions and ownership.
		tp(ctx, "PlayerB", 0.5, 6.5);
		resultOfB(ctx, "paper-ap");
		resultOfB(ctx, "op-command");
		tp(ctx, "@s", -0.5, 7.5);
		slot(ctx, 4);
		mark = CHAT.size();
		lookAt(ctx, 0.5, Y + 0.5, 4.0);
		use(ctx);
		check(awaitChat(ctx, mark, "secured", 60) != null, "A: the owner secures the access point with a renamed paper");
		check(awaitStatus(ctx, T3, "connected: nothing", 200), "A: T3 without the key loses the secured wireless network");
		tp(ctx, "@s", -5.5, 4.5);
		mark = CHAT.size();
		lookAt(ctx, -5.5, Y + 0.5, 8.0);
		use(ctx);
		check(awaitChat(ctx, mark, "key set", 60) != null, "A: an operator sets T3's key with a renamed paper");
		check(awaitStatus(ctx, T3, "connected: wireless", 200), "A: with the key, T3 joins the secured network");

		Map<String, String> secured = ping(ctx);
		check(secured.containsKey("-6 -60 8") && !secured.containsKey("70 -60 3"),
				"A: on the secured network T3 (key) answers, T4 (no key) does not " + secured);

		// Chunk unload and reload (both players far away; nothing may load the chunks).
		cmd(ctx, "tp @a 3000 " + Y + " 3000");
		boolean unloaded = false;
		for (int i = 0; i < 40 && !unloaded; i++) {
			pause(ctx, 40);
			mark = CHAT.size();
			cmd(ctx, "nextech chunk 0 " + Y + " 0");
			unloaded = awaitChat(ctx, mark, "loaded=false", 40) != null;
		}
		check(unloaded, "A: the network's chunk unloads when both players are away (not kept loaded by NexTech)");
		mark = CHAT.size();
		cmd(ctx, "nextech net status 0 " + Y + " 0");
		String unloadedReply = awaitChat(ctx, mark, "No loaded NexTech network block|That position is not loaded", 60);
		check(unloadedReply != null, "A: a router in an unloaded chunk is reported as not loaded (and not loaded for it): " + unloadedReply);
		tp(ctx, "PlayerB", 4.5, -4.5);
		tp(ctx, "@s", -3.5, -3.5);
		pause(ctx, 200);
		Map<String, String> reloaded = ping(ctx);
		check(reloaded.equals(secured), "A: after the reload the same terminals answer with the same addresses " + secured + " -> "
				+ reloaded);

		// B disconnects and reconnects, then sees a redstone pulse again.
		resultOfB(ctx, "reconnect");
		tp(ctx, "PlayerB", -1.0, -4.5);
		resultOfB(ctx, "analyze-glass");
		tp(ctx, "PlayerB", 4.5, -4.5);
		n = request(ctx, "observe-lit");
		awaitFile(ctx, "ack-" + n, 1200);
		set(ctx, new BlockPos(-5, Y, 0), "minecraft:redstone_block");
		checkResult(ctx, n);
		set(ctx, new BlockPos(-5, Y, 0), "minecraft:air");

		laptops(ctx);

		// Server restart.
		String apBefore = status(ctx, AP);
		n = request(ctx, "await-restart");
		touch("restart-request", "");
		waitUntil(ctx, 2400, mc -> mc.level == null);
		awaitFile(ctx, "server-up-2", 6000);
		connect(ctx);
		checkResult(ctx, n);
		tp(ctx, "@s", -3.5, -3.5);
		pause(ctx, 200);
		Map<String, String> restarted = ping(ctx);
		check(restarted.equals(reloaded), "A: after a server restart the same terminals answer with the same addresses " + reloaded + " -> "
				+ restarted);
		String apAfter = status(ctx, AP);
		check(apAfter.equals(apBefore) && apAfter.contains("secured"), "A: the access point keeps its secured network: " + apBefore + " -> "
				+ apAfter);
		check(statusContains(ctx, T3, "connected: wireless"), "A: T3 rejoins with its stored key after the restart");
		tp(ctx, "PlayerB", -2.5, -3.5); // not where A stands to ping (-3.5, -3.5): a player in the way takes the click
		resultOfB(ctx, "laptop-inbox");
		resultOfB(ctx, "group-once");
		resultOfB(ctx, "observe-automation-again"); // after A's disconnect and the server restart
		tp(ctx, "@s", -5.5, -3.5);
		closeScreen(ctx);
		slot(ctx, 8);
		lookAt(ctx, -5.5, Y + 0.1, -5.5);
		use(ctx);
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen), "A: L1 opens after the restart");
		launch(ctx, "Automate");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("every 100 t") && appText(mc).contains("runs)")),
				"A: the automation survived the restart, with its runs: " + ctx.computeOnClient(NexTechMultiplayerClientTest::appText));
		check(appTextNow(ctx).contains("on signal ch 0 at Terminal -4 -60 0") && appTextNow(ctx).contains("listening"),
				"A: the signal automation survived the restart, listening: " + appTextNow(ctx));
		check(appTextNow(ctx).contains(": set charge only") && appTextNow(ctx).contains("(now charge only)"),
				"A: the battery automation survived the restart, and the battery is charge only: " + appTextNow(ctx));
		click(ctx, "Del");
		pause(ctx, 10);
		click(ctx, "Del");
		pause(ctx, 10);
		click(ctx, "Del");
		check(waitUntil(ctx, 200, mc -> appText(mc).startsWith("Redstone Automation") && !appText(mc).contains("every 100 t")
				&& !appText(mc).contains("on signal") && !appText(mc).contains("set charge only")), "A: all three deleted");
		// Energy app, both players at their own laptops at once
		launch(ctx, "Energy");
		check(waitUntil(ctx, 200, mc -> appText(mc).startsWith("Energy") && appText(mc).contains("Production") && appText(mc).contains("Grid networks")),
				"A: L1's Energy overview: " + appTextNow(ctx));
		click(ctx, "List");
		check(waitUntil(ctx, 200, mc -> appText(mc).startsWith("Energy devices") && appText(mc).contains("Generator")), "A: the energy device list");
		check(appTextNow(ctx).contains("[charge only]"), "A: the Energy list shows the mode the automation set: " + appTextNow(ctx));
		resultOfB(ctx, "energy-view");
		check(ctx.computeOnClient(mc -> appText(mc).startsWith("Energy devices")), "A: A's page is still the list");
		UUID t1grid = ctx.computeOnClient(mc -> ((dev.nextech.mod.device.DeviceHostBlockEntity) mc.level.getBlockEntity(T1)).clientDeviceId()
				.orElseThrow().uuid());
		sendApp(ctx, L1, "energy", "grid:" + t1grid + "|devices");
		check(waitUntil(ctx, 200, mc -> appText(mc).startsWith("Energy grid") && appText(mc).contains("Grid #") && appText(mc).contains("fed by")),
				"A: T1's grid page, fed by a generator");
		closeScreen(ctx);
		tp(ctx, "@s", -1.5, -3.5);
		slot(ctx, 3);
		mark = CHAT.size();
		lookAt(ctx, -1.5, Y + 0.5, 0.0);
		use(ctx);
		check(awaitChat(ctx, mark, "cable: linked", 60) != null, "A: the cable inside the glass survived the restart");
		tp(ctx, "PlayerB", 0.5, 6.5);
		resultOfB(ctx, "paper-ap");
		screenshot(ctx, "mp-a-after-restart");
		request(ctx, "exit");
		disconnect(ctx);
		touch("A-done", failures.isEmpty() ? "PASS" : String.join("\n", failures));
	}

	/**
	 * Laptops: a generator between two laptops, each cabled to its own face of a router (not linked
	 * to the terminals' network). B switches L2 on through real input; A sees the block change, opens
	 * L1, and types and sends a message to L2; B opens L2 and finds it in the inbox.
	 */
	private void laptops(ClientGameTestContext ctx) {
		set(ctx, L1, "nextech:laptop[facing=south]");
		generator(ctx, new BlockPos(-5, Y, -6));
		set(ctx, L2, "nextech:laptop[facing=south]");
		set(ctx, new BlockPos(-5, Y, -8), "nextech:router");
		generator(ctx, new BlockPos(-5, Y - 1, -8));
		pause(ctx, 20);
		for (int[] c : new int[][] {{-6, -7}, {-6, -8}, {-4, -7}, {-4, -8}}) {
			cable(ctx, c[0], Y, c[1]);
		}
		check(awaitStatus(ctx, L1, "address: 1", 400) && awaitStatus(ctx, L2, "address: 1", 400), "A: both laptops get addresses from the router");
		tp(ctx, "PlayerB", -2.5, -3.5); // not where A stands to ping (-3.5, -3.5): a player in the way takes the click
		resultOfB(ctx, "laptop-on");
		check(waitUntil(ctx, 200, mc -> blockAt(mc, L2).getValue(LaptopBlock.ON)), "A: A's client shows L2 switched on (lid open) after B starts it");

		tp(ctx, "@s", -5.5, -3.5);
		closeScreen(ctx);
		slot(ctx, 8);
		lookAt(ctx, -5.5, Y + 0.1, -5.5);
		use(ctx);
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen), "A: using L1 switches it on and opens its screen");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().devices().stream().anyMatch(p -> p.laptop())),
				"A: L1 lists L2 as reachable (through the router)");
		launch(ctx, "Messages");
		click(ctx, "People");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().devices().stream().anyMatch(p -> p.laptop())),
				"A: L2 is listed as reachable");
		click(ctx, "Chat");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.chatSelection().startsWith("dev:")), "A: a conversation with L2 opens");
		clickBox(ctx);
		ctx.getInput().typeChars(MAIL);
		pause(ctx, 5);
		click(ctx, "Send");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().log().stream().anyMatch(l -> l.contains("Delivered to"))),
				"A: L1's screen shows the delivery receipt from L2");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().lines().stream().anyMatch(l -> l.outgoing()
				&& l.text().equals(MAIL) && l.status() == dev.nextech.core.messaging.MessageStatus.DELIVERED.ordinal())),
				"A: the sent message is marked delivered in A's conversation");
		screenshot(ctx, "mp-a-laptop-sent");
		// A saves L2 as a contact on L1 (People: Nearby laptops, Save): its device, not its name
		click(ctx, "◄ Back");
		click(ctx, "People");
		click(ctx, "Save");
		String l2Key = ctx.computeOnClient(mc -> ((dev.nextech.mod.device.DeviceHostBlockEntity) mc.level.getBlockEntity(L2)).clientDeviceId()
				.map(id -> "dev:" + id.uuid()).orElse("?"));
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().contacts().stream().anyMatch(c -> c.key().equals(l2Key))),
				"A: L2 saved as a contact on L1 under its device id " + l2Key);
		closeScreen(ctx);
		pause(ctx, 10);
		resultOfB(ctx, "laptop-inbox");
		resultOfB(ctx, "contacts-isolated");

		// Offline delivery (M9.3): B switches L2 off; A writes to the contact L2 on L1 (queued); B switches L2 on:
		// the message arrives exactly once and A sees its own message delivered, the same entry.
		tp(ctx, "PlayerB", -2.5, -3.5);
		resultOfB(ctx, "laptop-off");
		check(waitUntil(ctx, 200, mc -> !blockAt(mc, L2).getValue(LaptopBlock.ON)), "A: A's client shows L2 off");
		tp(ctx, "@s", -5.5, -3.5);
		closeScreen(ctx);
		slot(ctx, 8);
		lookAt(ctx, -5.5, Y + 0.1, -5.5);
		use(ctx);
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen), "A: L1 opens");
		launch(ctx, "Messages");
		click(ctx, "People");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().contacts().stream()
				.anyMatch(c -> c.state() == dev.nextech.mod.sync.LaptopScreenPayload.UNAVAILABLE)), "A: the contact L2 shows unavailable");
		click(ctx, "Chat");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.chatSelection().equals(l2Key)), "A: its conversation opens");
		clickBox(ctx);
		ctx.getInput().typeChars(QUEUED_MAIL);
		pause(ctx, 5);
		click(ctx, "Send");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().lines().stream().anyMatch(l -> l.text().equals(QUEUED_MAIL)
				&& l.status() == dev.nextech.core.messaging.MessageStatus.QUEUED.ordinal())), "A: the message to the unavailable contact is queued");
		long queuedId = ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s ? s.data().lines().stream()
				.filter(l -> l.text().equals(QUEUED_MAIL)).findFirst().map(dev.nextech.mod.sync.LaptopScreenPayload.Line::id).orElse(-1L) : -1L);
		// a forged recipient (a made-up device) is refused: nothing is queued for it
		int conversations = ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s ? s.data().chats().size() : -1);
		ctx.runOnClient(mc -> net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.nextech.mod.sync.LaptopActionPayload(
				L1, dev.nextech.mod.sync.LaptopActionPayload.Action.MESSAGE, java.util.Optional.of(UUID.randomUUID()), 0, "to nobody")));
		pause(ctx, 30);
		check(ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s && s.data().chats().size() == conversations
				&& s.data().log().stream().anyMatch(l -> l.contains("not reachable"))), "A: a message to a made-up device is refused, nothing queued");
		closeScreen(ctx);
		// B, out of reach of L1, cannot touch L1's queue
		tp(ctx, "PlayerB", 30.5, 30.5);
		resultOfB(ctx, "far-queue");
		tp(ctx, "PlayerB", -2.5, -3.5);
		resultOfB(ctx, "laptop-on-receive");
		use(ctx);
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen), "A: L1 opens again");
		launch(ctx, "Messages");
		click(ctx, "People");
		click(ctx, "Chat"); // the contact L2
		check(waitUntil(ctx, 400, mc -> mc.screen instanceof LaptopScreen s && s.chatSelection().equals(l2Key) && s.data().lines().stream()
				.filter(l -> l.text().equals(QUEUED_MAIL)).toList().equals(s.data().lines().stream().filter(l -> l.text().equals(QUEUED_MAIL)
						&& l.id() == queuedId && l.status() == dev.nextech.core.messaging.MessageStatus.DELIVERED.ordinal()).toList())
				&& s.data().lines().stream().anyMatch(l -> l.text().equals(QUEUED_MAIL))),
				"A: the queued message is delivered, the same single entry (no second copy)");

		// Groups (M9.4): A creates a group with L2 through the UI; B, a member, cannot change it, writes to it;
		// with L2 off A's group message waits for L2 and arrives once when B switches it back on.
		click(ctx, "◄ Back");
		click(ctx, "People");
		click(ctx, "New group");
		clickBox(ctx);
		ctx.getInput().typeChars("Lab crew");
		pause(ctx, 5);
		click(ctx, "Pick");
		click(ctx, "Create");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.chatSelection().startsWith("grp:")), "A: the new group opens");
		String groupKey = ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s ? s.chatSelection() : "?");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().group().stream().anyMatch(g -> g.mine() && g.members().size() == 2)),
				"A: A owns a group of two");
		closeScreen(ctx);
		touch("group-key", groupKey);
		tp(ctx, "PlayerB", -2.5, -3.5);
		resultOfB(ctx, "group-member");
		use(ctx);
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen), "A: L1 opens");
		launch(ctx, "Messages");
		openChatRow(ctx, groupKey);
		check(waitUntil(ctx, 300, mc -> mc.screen instanceof LaptopScreen s && s.data().lines().stream().filter(l -> !l.outgoing()
				&& l.text().equals(FROM_B)).count() == 1), "A: B's group message arrives once");
		check(ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s && s.data().group().stream().anyMatch(g -> g.name().equals("Lab crew")
				&& g.members().size() == 2)), "A: B's forged rename and removal changed nothing on A's side");
		closeScreen(ctx);
		resultOfB(ctx, "laptop-off");
		check(waitUntil(ctx, 200, mc -> !blockAt(mc, L2).getValue(LaptopBlock.ON)), "A: L2 is off");
		use(ctx);
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen), "A: L1 opens");
		launch(ctx, "Messages");
		openChatRow(ctx, groupKey);
		clickBox(ctx);
		ctx.getInput().typeChars(GROUP_MAIL);
		pause(ctx, 5);
		click(ctx, "Send");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().lines().stream().anyMatch(l -> l.text().equals(GROUP_MAIL)
				&& l.deliveries().size() == 1 && l.deliveries().getFirst().status() == dev.nextech.core.messaging.MessageStatus.QUEUED.ordinal())),
				"A: with L2 off, its copy of the group message is queued");
		closeScreen(ctx);
		resultOfB(ctx, "group-receive");
		use(ctx);
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen), "A: L1 opens");
		launch(ctx, "Messages");
		openChatRow(ctx, groupKey);
		check(waitUntil(ctx, 400, mc -> mc.screen instanceof LaptopScreen s && s.data().lines().stream().filter(l -> l.text().equals(GROUP_MAIL)).count() == 1
				&& s.data().lines().stream().anyMatch(l -> l.text().equals(GROUP_MAIL) && !l.deliveries().isEmpty()
				&& l.deliveries().getFirst().status() == dev.nextech.core.messaging.MessageStatus.DELIVERED.ordinal())),
				"A: L2's copy delivered, one entry");
		closeScreen(ctx);

		// Files (M10): A creates a file on L1 through the UI and sends it to L2; B finds it on L2 once; B's
		// forged requests (another laptop's file, a made-up destination, A's transfer, from afar) change nothing.
		use(ctx);
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen), "A: L1 opens");
		launch(ctx, "Files");
		click(ctx, "New");
		clickBox(ctx);
		ctx.getInput().typeChars(MP_FILE);
		pause(ctx, 5);
		click(ctx, "Create");
		check(waitUntil(ctx, 200, mc -> visible(mc, "Save")), "A: Create opens the editor");
		clickEditor(ctx);
		ctx.getInput().typeChars(MP_TEXT);
		pause(ctx, 5);
		click(ctx, "Save");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().files().text().equals(MP_TEXT)), "A: the file is saved on L1");
		click(ctx, "Send");
		pause(ctx, 10);
		click(ctx, "Pick");
		pause(ctx, 5);
		click(ctx, "Send");
		check(waitUntil(ctx, 300, mc -> mc.screen instanceof LaptopScreen s && s.data().files().transfers().stream().anyMatch(t -> t.outgoing()
				&& t.name().equals(MP_FILE) && t.state() == dev.nextech.core.storage.TransferState.COMPLETED.ordinal())),
				"A: the transfer to L2 is completed (L2 confirmed it)");
		String fileId = ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s ? s.data().files().list().stream()
				.filter(f -> f.name().equals(MP_FILE)).findFirst().map(f -> f.id()).orElse("?") : "?");
		String transferId = ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s ? s.data().files().transfers().stream()
				.filter(t -> t.outgoing() && t.name().equals(MP_FILE)).findFirst().map(t -> t.id()).orElse("?") : "?");
		touch("file-id", fileId);
		touch("transfer-id", transferId);
		closeScreen(ctx);
		tp(ctx, "PlayerB", -2.5, -3.5);
		resultOfB(ctx, "file-receive");
		tp(ctx, "PlayerB", 30.5, 30.5);
		resultOfB(ctx, "far-files");
		use(ctx);
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen), "A: L1 opens");
		launch(ctx, "Files");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().files().list().stream().filter(f -> f.name().equals(MP_FILE))
				.count() == 1), "A: B's forged delete from afar changed nothing: L1's file is there");
		check(ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s && s.data().files().transfers().stream().anyMatch(t -> t.id().equals(transferId)
				&& t.state() == dev.nextech.core.storage.TransferState.COMPLETED.ordinal())), "A: B's forged cancel changed nothing: still completed");
		closeScreen(ctx);

		// Services (M11.2): A places a server by hand on the laptops' router; B's laptop lists it and asks for
		// access; A allows it in L1's Devices app; B reads its status; A revokes it; B is refused again.
		BlockPos srvPos = new BlockPos(-5, Y, -10);
		give(ctx, "@s", 6, "nextech:server");
		tp(ctx, "@s", -4.5, -12.5);
		closeScreen(ctx);
		slot(ctx, 6);
		lookAt(ctx, -4.5, Y, -9.5);
		use(ctx);
		check(waitUntil(ctx, 200, mc -> blockAt(mc, srvPos).getBlock() instanceof dev.nextech.mod.content.network.ServerBlock), "A: A places a server by hand");
		// L1 was placed by command (no owner): A manages its server from a laptop of its own, placed by hand
		give(ctx, "@s", 7, "nextech:laptop");
		tp(ctx, "@s", -5.5, -13.5);
		closeScreen(ctx);
		slot(ctx, 7);
		lookAt(ctx, -5.5, Y, -10.5);
		use(ctx);
		check(waitUntil(ctx, 200, mc -> blockAt(mc, L3).getBlock() instanceof LaptopBlock), "A: A places its own laptop by hand");
		generator(ctx, new BlockPos(-5, Y, -11)); // touches the server and A's laptop
		cable(ctx, -5, Y, -9);
		check(awaitStatus(ctx, srvPos, "status: online", 400), "A: the server is online on the laptops' router");
		String srvId = ctx.computeOnClient(mc -> ((dev.nextech.mod.device.DeviceHostBlockEntity) mc.level.getBlockEntity(srvPos)).clientDeviceId()
				.map(d -> d.uuid().toString()).orElse("?"));
		String l2Id = ctx.computeOnClient(mc -> ((dev.nextech.mod.device.DeviceHostBlockEntity) mc.level.getBlockEntity(L2)).clientDeviceId()
				.map(d -> d.uuid().toString()).orElse("?"));
		touch("srv-id", srvId);
		tp(ctx, "PlayerB", -2.5, -3.5);
		resultOfB(ctx, "services-request");
		openL3(ctx);
		launch(ctx, "Devices");
		sendApp(ctx, L3, "devices", "open:" + srvId);
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Waiting requests 1/8")), "A: A's laptop's Devices app shows L2's request on A's server");
		click(ctx, "Allow view");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Allowed laptops 1/16")), "A: A allows L2 (" + l2Id.substring(0, 8) + ")");
		closeScreen(ctx);
		resultOfB(ctx, "services-view");
		// M11.3: A places a power switch by hand, exposes it and gives L2 CONTROL; B is neither L2's owner (L2 was placed by
		// command) nor an operator, so the player rule keeps B from controlling through L2 even with that grant.
		BlockPos aSwitch = new BlockPos(-7, Y, -11);
		give(ctx, "@s", 5, "nextech:power_switch");
		tp(ctx, "@s", -5.5, -13.5);
		closeScreen(ctx);
		slot(ctx, 5);
		lookAt(ctx, -6.5, Y, -10.5);
		use(ctx);
		check(waitUntil(ctx, 200, mc -> blockAt(mc, aSwitch).getBlock() instanceof dev.nextech.mod.content.energy.PowerSwitchBlock), "A: A places a power switch by hand");
		String switchId = ctx.computeOnClient(mc -> ((dev.nextech.mod.device.DeviceHostBlockEntity) mc.level.getBlockEntity(aSwitch)).clientDeviceId()
				.map(d -> d.uuid().toString()).orElse("?"));
		openL3(ctx);
		launch(ctx, "Devices");
		sendApp(ctx, L3, "devices", "open:" + srvId);
		sendApp(ctx, L3, "devices", "srv:exposing");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Expose a control") && appText(mc).contains("Power Switch")), "A: the switch can be exposed");
		sendApp(ctx, L3, "devices", "srv:expose:" + switchId + ":switch");
		sendApp(ctx, L3, "devices", "srv:done");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Control points 1/16")), "A: the switch is exposed");
		click(ctx, "Make control");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("control") && appText(mc).contains("Allowed laptops 1/16")
				&& mc.screen instanceof LaptopScreen l && l.appView() != null && l.appView().feedback().startsWith("Changed to control")), "A: L2's grant is now CONTROL");
		closeScreen(ctx);
		resultOfB(ctx, "services-control-refused");
		check(!blockAt(ctx, aSwitch).getValue(dev.nextech.mod.content.energy.PowerSwitchBlock.CLOSED), "A: A's switch is still off");
		openL3(ctx);
		launch(ctx, "Devices");
		sendApp(ctx, L3, "devices", "open:" + srvId);
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Allowed laptops 1/16")), "A: the grant is listed");
		click(ctx, "Revoke");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Allowed laptops 0/16")), "A: A revokes it");
		pressAction(ctx, L3, "Remove"); // the switch's exposure: exposed again below for B's own laptop
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Control points 0/16")), "A: A removes the exposure");
		closeScreen(ctx);
		resultOfB(ctx, "services-revoked");

		// M11.4 full workflow with B's own laptop L4 (B places it, so B owns it): an access point on the laptops'
		// router gives it the network; B finds the server, saves it, asks; A allows VIEW; B reads the status and
		// saves a report; A gives CONTROL and exposes the switch; B turns it on; A makes it VIEW: B's controls go;
		// A gives CONTROL again and removes the exposure: none left for B; A revokes: B is refused.
		set(ctx, new BlockPos(-5, Y + 2, -8), "nextech:access_point");
		generator(ctx, new BlockPos(-5, Y + 3, -8));
		pause(ctx, 40);
		cable(ctx, -5, Y + 1, -8); // after the access point exists: a cable links the devices beside it when laid
		give(ctx, "PlayerB", 3, "nextech:laptop");
		tp(ctx, "PlayerB", -2.5, -3.5);
		resultOfB(ctx, "place-l4");
		generator(ctx, new BlockPos(0, Y, -6)); // touches B's laptop
		check(awaitStatus(ctx, L4, "connected: wireless", 600), "A: B's laptop joins the access point");
		resultOfB(ctx, "flow-find-save-request");
		openL3(ctx);
		launch(ctx, "Devices");
		sendApp(ctx, L3, "devices", "open:" + srvId);
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Waiting requests 1/8")), "A: L4's request is waiting");
		pressAction(ctx, L3, "Allow view");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Allowed laptops 1/16") && appText(mc).contains("view")), "A: A allows L4 to view");
		closeScreen(ctx);
		resultOfB(ctx, "flow-status-report");
		openL3(ctx);
		launch(ctx, "Devices");
		sendApp(ctx, L3, "devices", "open:" + srvId);
		pressAction(ctx, L3, "Make control");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null && l.appView().feedback().startsWith("Changed to control")),
				"A: L4's grant is now CONTROL");
		sendApp(ctx, L3, "devices", "srv:exposing");
		sendApp(ctx, L3, "devices", "srv:expose:" + switchId + ":switch");
		sendApp(ctx, L3, "devices", "srv:done");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Control points 1/16")), "A: the switch is exposed again");
		closeScreen(ctx);
		resultOfB(ctx, "flow-control");
		check(waitUntil(ctx, 200, mc -> blockAt(mc, aSwitch).getValue(dev.nextech.mod.content.energy.PowerSwitchBlock.CLOSED)),
				"A: A's client shows the switch turned on by B's laptop");
		openL3(ctx);
		launch(ctx, "Devices");
		sendApp(ctx, L3, "devices", "open:" + srvId);
		pressAction(ctx, L3, "Make view");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null && l.appView().feedback().startsWith("Changed to view")),
				"A: A makes L4 view only");
		closeScreen(ctx);
		resultOfB(ctx, "flow-downgraded");
		openL3(ctx);
		launch(ctx, "Devices");
		sendApp(ctx, L3, "devices", "open:" + srvId);
		pressAction(ctx, L3, "Make control");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null && l.appView().feedback().startsWith("Changed to control")),
				"A: A gives CONTROL again");
		pressAction(ctx, L3, "Remove");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Control points 0/16")), "A: A removes the exposed switch");
		closeScreen(ctx);
		resultOfB(ctx, "flow-removed");
		openL3(ctx);
		launch(ctx, "Devices");
		sendApp(ctx, L3, "devices", "open:" + srvId);
		pressAction(ctx, L3, "Revoke");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Allowed laptops 0/16")), "A: A revokes L4");
		closeScreen(ctx);
		resultOfB(ctx, "flow-revoked");
		check(blockAt(ctx, aSwitch).getValue(dev.nextech.mod.content.energy.PowerSwitchBlock.CLOSED), "A: the switch stayed as B's one allowed operation left it");

		// Power cut: the laptops' router loses its generator; both clients see it go dark.
		BlockPos router = new BlockPos(-5, Y, -8);
		set(ctx, router.below(), "minecraft:stone");
		check(waitUntil(ctx, 200, mc -> !blockAt(mc, router).getValue(NetworkBlock.POWERED)), "A: A's client shows the unpowered router dark");
		check(awaitStatus(ctx, router, "offline: no power", 200), "A: the unpowered router reports itself offline for lack of power");
		resultOfB(ctx, "router-dark");
		generator(ctx, router.below());
		check(waitUntil(ctx, 200, mc -> blockAt(mc, router).getValue(NetworkBlock.POWERED)), "A: with power back the router lights up again");
		check(awaitStatus(ctx, L1, "address: 1", 400), "A: and L1 gets its address back");

		// Apps: A (operator) changes the laptops' router from L1's Network Config; B (neither owner nor
		// operator) sees it read-only on L2 and a forged change from B's client is refused by the server.
		tp(ctx, "@s", -5.5, -3.5);
		closeScreen(ctx);
		slot(ctx, 8);
		lookAt(ctx, -5.5, Y + 0.1, -5.5);
		use(ctx);
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen), "A: L1's screen opens again");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().contacts().stream().anyMatch(c -> c.key().equals(l2Key))),
				"A: after the server restart L1 still has L2 as a contact");
		launch(ctx, "Messages");
		click(ctx, "People");
		click(ctx, "Chat");
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().lines().stream().filter(l -> l.text().equals(QUEUED_MAIL)
				&& l.status() == dev.nextech.core.messaging.MessageStatus.DELIVERED.ordinal()).count() == 1),
				"A: after the restart the queued message is still delivered, once, not queued again");
		click(ctx, "◄ Back");
		openChatRow(ctx, read("group-key").trim());
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().lines().stream().filter(l -> l.text().equals(GROUP_MAIL)).count() == 1
				&& s.data().lines().stream().filter(l -> l.text().equals(FROM_B)).count() == 1),
				"A: after the restart the group holds each message once");
		launch(ctx, "Power");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Generator") && appText(mc).contains("Router")),
				"A: L1's Power Monitor lists the generators and the router: " + ctx.computeOnClient(NexTechMultiplayerClientTest::appText));
		launch(ctx, "Config");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Router")), "A: Network Config lists the router");
		click(ctx, "Open");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Faces") && !appText(mc).contains("Read only")), "A: the router page, changeable for A");
		click(ctx, "Transit"); // the first face: down (no cable there)
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("down") && line(mc, "down").contains("transit")),
				"A: the down face is transit in the engine (A's view): " + ctx.computeOnClient(mc -> line(mc, "down")));
		tp(ctx, "PlayerB", -2.5, -3.5);
		resultOfB(ctx, "config-refused");
		check(ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen l && "netconfig".equals(l.openApp()) && line(mc, "down").contains("transit")),
				"A: A's screen still shows its own router page, unchanged by B: " + ctx.computeOnClient(mc -> line(mc, "down")));
		click(ctx, "Auto");
		check(waitUntil(ctx, 200, mc -> line(mc, "down").contains("auto")), "A: and back to an automatic subnet");
		screenshot(ctx, "mp-a-network-config");

		// Settings: preferences are each player's. A switches Do not disturb on (the button's action);
		// B, at L2, still has it off; A switches it back.
		launch(ctx, "Settings");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Do not disturb")), "A: Settings opens on its Notify page");
		sendApp(ctx, L1, "settings", "set:dnd:on");
		check(waitUntil(ctx, 200, mc -> line(mc, "Do not disturb").contains("on: no pop-ups")), "A: A's Do not disturb is on");
		tp(ctx, "PlayerB", -2.5, -3.5);
		resultOfB(ctx, "settings-own");
		sendApp(ctx, L1, "settings", "set:dnd:off");
		check(waitUntil(ctx, 200, mc -> line(mc, "Do not disturb").endsWith("off")), "A: and off again");

		// Device Manager: A (operator) sets T1's redstone channel from L1 while B, on L2, looks at the same
		// terminal and sends forged changes; each player's session stays their own.
		launch(ctx, "Devices");
		check(waitUntil(ctx, 200, mc -> appText(mc).startsWith("Device Manager") && appText(mc).contains("Terminal")),
				"A: L1's Device Manager lists the terminals");
		UUID t1 = ctx.computeOnClient(mc -> ((dev.nextech.mod.device.DeviceHostBlockEntity) mc.level.getBlockEntity(T1)).clientDeviceId()
				.orElseThrow().uuid());
		sendApp(ctx, L1, "devices", "open:" + t1);
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Redstone channel 0") && !appText(mc).contains("Read only")),
				"A: T1's page, changeable for A (operator)");
		clickBox(ctx);
		for (int i = 0; i < 3; i++) {
			ctx.getInput().pressKey(GLFW.GLFW_KEY_BACKSPACE);
		}
		ctx.getInput().typeChars("5");
		pause(ctx, 5);
		click(ctx, "Set channel");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Redstone channel 5")), "A: the typed channel 5 is set (A's view, from the server)");
		check(awaitStatus(ctx, T1, "redstone channel: 5", 100), "A: the server's terminal has channel 5");
		tp(ctx, "PlayerB", -2.5, -3.5);
		resultOfB(ctx, "devices-refused");
		check(awaitStatus(ctx, T1, "redstone channel: 5", 100), "A: B's forged changes did not touch T1");
		check(ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen l && "devices".equals(l.openApp())
				&& appText(mc).contains("Redstone channel 5")), "A: A's Device Manager page is still its own");
		sendApp(ctx, L1, "devices", "term:channel:0"); // the "-"/"+" button's action: back to channel 0 for the rest of the run
		check(awaitStatus(ctx, T1, "redstone channel: 0", 100), "A: and back to channel 0");

		// Redstone Automation: A makes T1 send on channel 0 every 100 ticks (real clicks), then closes the
		// laptop; B sees T2 pulse, and B's forged "off" for A's automation is refused.
		launch(ctx, "Automate");
		check(waitUntil(ctx, 200, mc -> appText(mc).startsWith("Redstone Automation")), "A: the Automate app opens");
		click(ctx, "New");
		check(waitUntil(ctx, 200, mc -> appText(mc).startsWith("New automation")), "A: the new-automation page");
		click(ctx, "Use"); // the nearest terminal to L1: T1
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("To Terminal -4 -60 0")), "A: T1 chosen as the sender");
		clickBox(ctx, 1); // the interval field (channel 0 is already right)
		for (int i = 0; i < 4; i++) {
			ctx.getInput().pressKey(GLFW.GLFW_KEY_BACKSPACE);
		}
		ctx.getInput().typeChars("100");
		pause(ctx, 5);
		click(ctx, "Save");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("every 100 t")), "A: the automation is listed: " + ctx.computeOnClient(NexTechMultiplayerClientTest::appText));
		String id = ctx.computeOnClient(NexTechMultiplayerClientTest::automationId);
		check(!id.isEmpty(), "A: the automation's Delete button carries its id");
		// an event automation too (T1 listens on channel 0 and sends on channel 9, which nothing uses): it must survive the restart
		click(ctx, "New");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Pick the terminal that sends")), "A: the sender list");
		click(ctx, "Use");
		click(ctx, "Signal");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Pick the terminal to watch")), "A: the source list for a signal trigger");
		click(ctx, "Use");
		clickBox(ctx, 0); // the output channel
		ctx.getInput().pressKey(GLFW.GLFW_KEY_BACKSPACE);
		ctx.getInput().typeChars("9");
		pause(ctx, 5);
		click(ctx, "Save");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("on signal ch 0 at Terminal -4 -60 0") && appText(mc).contains("ch 9")),
				"A: the signal automation is listed: " + ctx.computeOnClient(NexTechMultiplayerClientTest::appText));
		// a battery automation (real clicks): the battery, kept as a reserve ("charge only") every 200 ticks
		set(ctx, BAT, "nextech:battery");
		pause(ctx, 10);
		click(ctx, "New");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Pick the terminal that sends")), "A: the new-automation page (battery)");
		click(ctx, "Cancel");
		pause(ctx, 5);
		click(ctx, "Pulse ▸");
		pause(ctx, 10);
		click(ctx, "Cancel");
		pause(ctx, 5);
		click(ctx, "Switch ▸");
		pause(ctx, 10);
		click(ctx, "Cancel");
		pause(ctx, 5);
		click(ctx, "Gen ▸");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Pick the battery to set") && appText(mc).contains("(now normal)")),
				"A: the battery list, with the battery's mode: " + appTextNow(ctx));
		click(ctx, "Use");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains("Set to")), "A: the four battery modes");
		click(ctx, "Charge");
		check(waitUntil(ctx, 200, mc -> appText(mc).contains(": set charge only")), "A: charge only chosen");
		click(ctx, "Save");
		check(waitUntil(ctx, 200, mc -> appText(mc).startsWith("Redstone Automation") && appText(mc).contains(": set charge only")),
				"A: the battery automation is listed: " + appTextNow(ctx));
		resultOfB(ctx, "battery-refused");
		closeScreen(ctx); // the laptop screen is closed: the automation runs on the server
		touch("auto-id", id);
		resultOfB(ctx, "observe-automation");
		closeScreen(ctx);
	}

	private static String appTextNow(ClientGameTestContext ctx) {
		return ctx.computeOnClient(NexTechMultiplayerClientTest::appText);
	}

	/** The id in the first "Del" button's action of the open app view, or "". */
	private static String automationId(Minecraft mc) {
		if (!(mc.screen instanceof LaptopScreen l) || l.appView() == null) {
			return "";
		}
		for (dev.nextech.mod.laptop.AppView.Line line : l.appView().lines()) {
			for (dev.nextech.mod.laptop.AppView.Button b : line.buttons()) {
				if (b.action().startsWith("delete:")) {
					return b.action().substring(7);
				}
			}
		}
		return "";
	}

	/** Counts a block's LIT rising edges in this client for up to {@code ticks} (real time), stopping at {@code want}. */
	private static int countEdges(ClientGameTestContext ctx, BlockPos pos, int want, int ticks) {
		int edges = 0;
		boolean was = ctx.computeOnClient(mc -> lit(mc, pos));
		for (int i = 0; i < ticks && edges < want; i++) {
			pause(ctx, 1);
			boolean now = ctx.computeOnClient(mc -> lit(mc, pos));
			if (now && !was) {
				edges++;
			}
			was = now;
		}
		return edges;
	}

	/** Sends an app action as the app's buttons do (the client test clicks them; here the target comes from the block). */
	private static void sendApp(ClientGameTestContext ctx, BlockPos laptop, String app, String action) {
		ctx.runOnClient(mc -> net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
				new dev.nextech.mod.sync.LaptopAppActionPayload(laptop, app, action, java.util.Map.of())));
		pause(ctx, 10);
	}

	private static String appText(Minecraft mc) {
		if (!(mc.screen instanceof LaptopScreen l) || l.appView() == null) {
			return "";
		}
		StringBuilder out = new StringBuilder(l.appView().title()).append('\n');
		for (dev.nextech.mod.laptop.AppView.Line line : l.appView().lines()) {
			line.spans().forEach(sp -> out.append(sp.text()));
			out.append('\n');
		}
		return out.toString();
	}

	private static String line(Minecraft mc, String start) {
		for (String l : appText(mc).split("\n")) {
			if (l.startsWith(start)) {
				return l;
			}
		}
		return "";
	}

	/**
	 * B uses L2 from where A teleported it. B's window is unfocused: it may show the pause menu and
	 * apply the teleport late, so wait for the position, close any screen and retry the use.
	 */
	private static void openLaptop(ClientGameTestContext ctx) {
		waitUntil(ctx, 200, mc -> mc.player != null && mc.player.position().distanceToSqr(-2.5, Y, -3.5) < 0.01);
		for (int attempt = 0; attempt < 3; attempt++) {
			closeScreen(ctx);
			slot(ctx, 8);
			lookAt(ctx, -3.5, Y + 0.1, -5.5);
			use(ctx);
			if (waitUntil(ctx, 60, mc -> mc.screen instanceof LaptopScreen)) {
				return;
			}
		}
	}

	/**
	 * Sends the action of the focused app view's button with this label, as clicking it does (for a button
	 * scrolled out of the window: the server page grows with requests, grants and control points).
	 */
	private void pressAction(ClientGameTestContext ctx, BlockPos laptop, String label) {
		String action = ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen l && l.appView() != null ? l.appView().lines().stream()
				.flatMap(line -> line.buttons().stream()).filter(b -> b.label().equals(label) && b.enabled()).findFirst()
				.map(dev.nextech.mod.laptop.AppView.Button::action).orElse("") : "");
		check(!action.isEmpty(), role + ": an enabled \"" + label + "\" button");
		if (!action.isEmpty()) {
			sendApp(ctx, laptop, "devices", action);
		}
	}

	/** A uses its own laptop L3 (beside its server). */
	private void openL3(ClientGameTestContext ctx) {
		tp(ctx, "@s", -5.5, -13.5);
		closeScreen(ctx);
		slot(ctx, 8);
		lookAt(ctx, -5.5, Y + 0.1, -10.5);
		use(ctx);
		check(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen), "A: A's laptop opens");
	}

	/** B uses its own laptop L4 from where A teleported it (retried as {@link #openLaptop} does). */
	private static boolean openL4(ClientGameTestContext ctx) {
		waitUntil(ctx, 200, mc -> mc.player != null && mc.player.position().distanceToSqr(-2.5, Y, -3.5) < 0.01);
		for (int attempt = 0; attempt < 3; attempt++) {
			closeScreen(ctx);
			slot(ctx, 8);
			lookAt(ctx, -0.5, Y + 0.1, -5.5);
			use(ctx);
			if (waitUntil(ctx, 60, mc -> mc.screen instanceof LaptopScreen)) {
				return true;
			}
		}
		return false;
	}

	/** Closes whatever screen is open (the laptop's, or the pause menu of an unfocused window). */
	/** Leaves a screen; a laptop's windows are closed first (it keeps them otherwise, and each phase starts on an empty desktop). */
	private static void closeScreen(ClientGameTestContext ctx) {
		if (ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen)) {
			ctx.runOnClient(mc -> ((LaptopScreen) mc.screen).windows().closeAll());
			pause(ctx, 5);
		}
		ctx.runOnClient(mc -> mc.setScreen(null));
		pause(ctx, 5);
	}

	/** Clicks the first visible button with this label on the open screen. */
	private static boolean visible(net.minecraft.client.Minecraft mc, String label) {
		if (mc.screen == null) {
			return false;
		}
		for (net.minecraft.client.gui.components.events.GuiEventListener child : mc.screen.children()) {
			if (child instanceof net.minecraft.client.gui.components.Button b && b.visible && b.getMessage().getString().equals(label)) {
				return true;
			}
		}
		return false;
	}

	/** Clicks the visible multi-line text area (the Files editor). */
	private void clickEditor(ClientGameTestContext ctx) {
		double[] at = ctx.computeOnClient(mc -> {
			double scale = mc.getWindow().getGuiScale();
			for (net.minecraft.client.gui.components.events.GuiEventListener child : mc.screen.children()) {
				if (child instanceof net.minecraft.client.gui.components.MultiLineEditBox b && b.visible) {
					return new double[] {(b.getX() + 20) * scale, (b.getY() + 8) * scale};
				}
			}
			return null;
		});
		check(at != null, role + ": a visible editor");
		if (at != null) {
			ctx.getInput().setCursorPos(at[0], at[1]);
			ctx.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		}
		pause(ctx, 3);
	}

	/** Opens a conversation from the Messages list by clicking its row's Open button (real input). */
	private void openChatRow(ClientGameTestContext ctx, String key) {
		waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().chats().stream().anyMatch(c -> c.key().equals(key)));
		int index = ctx.computeOnClient(mc -> {
			if (!(mc.screen instanceof LaptopScreen s)) {
				return -1;
			}
			for (int i = 0; i < s.data().chats().size(); i++) {
				if (s.data().chats().get(i).key().equals(key)) {
					return i;
				}
			}
			return -1;
		});
		double[] at = ctx.computeOnClient(mc -> {
			double scale = mc.getWindow().getGuiScale();
			int seen = 0;
			for (net.minecraft.client.gui.components.events.GuiEventListener child : mc.screen.children()) {
				if (child instanceof net.minecraft.client.gui.components.Button b && b.visible && b.getMessage().getString().equals("Open")
						&& !LaptopScreen.isShellWidget(child)) {
					if (seen++ == index) {
						return new double[] {(b.getX() + b.getWidth() / 2.0) * scale, (b.getY() + b.getHeight() / 2.0) * scale};
					}
				}
			}
			return null;
		});
		check(at != null, role + ": the conversation " + key + " is listed with Open");
		if (at != null) {
			ctx.getInput().setCursorPos(at[0], at[1]);
			ctx.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		}
		pause(ctx, 25);
	}

	private void click(ClientGameTestContext ctx, String label) {
		double[] at = ctx.computeOnClient(mc -> {
			if (mc.screen == null) {
				return null;
			}
			double scale = mc.getWindow().getGuiScale();
			for (net.minecraft.client.gui.components.events.GuiEventListener child : mc.screen.children()) {
				if (child instanceof net.minecraft.client.gui.components.Button b && b.visible && b.getMessage().getString().equals(label)
						&& !dev.nextech.client.LaptopScreen.isShellWidget(child)) {
					return new double[] {(b.getX() + b.getWidth() / 2.0) * scale, (b.getY() + b.getHeight() / 2.0) * scale};
				}
			}
			return null;
		});
		check(at != null, role + ": a visible \"" + label + "\" button");
		if (at != null) {
			ctx.getInput().setCursorPos(at[0], at[1]);
			ctx.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		}
		pause(ctx, 10);
	}

	/** Clicks the first visible text box on the open screen. */
	private void clickBox(ClientGameTestContext ctx) {
		clickBox(ctx, 0);
	}

	/** Clicks the n-th visible text box on the open screen. */
	private void clickBox(ClientGameTestContext ctx, int n) {
		double[] at = ctx.computeOnClient(mc -> {
			if (mc.screen == null) {
				return null;
			}
			double scale = mc.getWindow().getGuiScale();
			int[] seen = new int[1];
			for (net.minecraft.client.gui.components.events.GuiEventListener child : mc.screen.children()) {
				if (child instanceof net.minecraft.client.gui.components.EditBox b && b.visible && seen[0]++ == n) {
					return new double[] {(b.getX() + b.getWidth() / 2.0) * scale, (b.getY() + b.getHeight() / 2.0) * scale};
				}
			}
			return null;
		});
		check(at != null, role + ": a visible text box");
		if (at != null) {
			ctx.getInput().setCursorPos(at[0], at[1]);
			ctx.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		}
		pause(ctx, 5);
	}

	/** Pings from T1 with A's empty hand; returns position -> address of every reply. */
	private Map<String, String> ping(ClientGameTestContext ctx) {
		tp(ctx, "@s", -3.5, -3.5);
		slot(ctx, 8);
		int mark = CHAT.size();
		lookAt(ctx, -3.5, Y + 0.5, 0.0);
		use(ctx);
		pause(ctx, 60);
		Map<String, String> replies = new TreeMap<>();
		for (String line : CHAT.subList(mark, CHAT.size())) {
			Matcher m = REPLY.matcher(line);
			if (m.find()) {
				replies.put(m.group(2), m.group(1));
			}
		}
		log("ping replies " + replies);
		return replies;
	}

	private String status(ClientGameTestContext ctx, BlockPos pos) {
		int mark = CHAT.size();
		cmd(ctx, "nextech net status " + pos.getX() + " " + pos.getY() + " " + pos.getZ());
		pause(ctx, 20);
		return String.join(" | ", CHAT.subList(mark, CHAT.size()));
	}

	private boolean statusContains(ClientGameTestContext ctx, BlockPos pos, String text) {
		return status(ctx, pos).contains(text);
	}

	private boolean awaitStatus(ClientGameTestContext ctx, BlockPos pos, String text, int ticks) {
		for (int waited = 0; waited < ticks; waited += 40) {
			if (statusContains(ctx, pos, text)) {
				return true;
			}
			pause(ctx, 20);
		}
		return statusContains(ctx, pos, text);
	}

	/** A begins a machine in the menu, puts its first piece in and fastens it; B sees A at work, and that it ends. */
	private void assembly(ClientGameTestContext ctx) {
		cmd(ctx, "fill 8 " + Y + " -12 10 " + (Y + 1) + " -11 nextech:machine_frame");
		cmd(ctx, "item replace entity @s hotbar.8 with air");
		tp(ctx, "PlayerB", 6.5, -15.5);
		tp(ctx, "@s", 9.5, -14.5);
		slot(ctx, 8);
		lookAt(ctx, 9.5, Y + 0.6, -12);
		use(ctx);
		check(waitUntil(ctx, 60, mc -> mc.screen instanceof dev.nextech.client.BuildMenuScreen), "A: a frame opens the menu");
		MachineKitClientTest.card(ctx, "Diesel Generator");
		ctx.clickScreenButton("Build it here");
		check(waitUntil(ctx, 60, mc -> mc.screen == null && blockAt(mc, new BlockPos(8, Y, -12)).getBlock() instanceof dev.nextech.mod.api.machine.MachineKitBlock), "A: the frames become a generator to be built");
		give(ctx, "@s", 8, "nextech:iron_plate 6");
		cmd(ctx, "give @s nextech:bolts 4");
		pause(ctx, 5);
		use(ctx);
		check(waitUntil(ctx, 100, mc -> dev.nextech.client.HandWork.machine() != null), "A: the block is in and is to be fastened");
		ctx.getInput().holdKey(options -> options.keyUse);
		int n = request(ctx, "observe-work");
		awaitFile(ctx, "ack-" + n, 1200);
		check(waitUntil(ctx, 300, mc -> dev.nextech.client.HandWork.machine() == null && !mc.player.hasAttached(Assembly.WORK)), "A: holding the key fastens it");
		ctx.getInput().releaseKey(options -> options.keyUse);
		checkResult(ctx, n);
		cmd(ctx, "fill 8 " + Y + " -12 10 " + (Y + 1) + " -11 air");
		cmd(ctx, "kill @e[type=item]");
		cmd(ctx, "clear @s nextech:iron_plate");
		cmd(ctx, "clear @s nextech:bolts");
		tp(ctx, "PlayerB", 2.5, -5.5);
		tp(ctx, "@s", -1.5, -3.5);
	}

	private static Assembly.Work workOfA(Minecraft mc) {
		return mc.level.players().stream().filter(p -> p.getGameProfile().name().equals("PlayerA")).findFirst().map(p -> p.getAttached(Assembly.WORK)).orElse(null);
	}

	private int request(ClientGameTestContext ctx, String action) {
		int n = ++requests;
		touch("req-" + n, action);
		return n;
	}

	private void resultOfB(ClientGameTestContext ctx, String action) {
		checkResult(ctx, request(ctx, action));
	}

	private void checkResult(ClientGameTestContext ctx, int n) {
		awaitFile(ctx, "done-" + n, 6000);
		for (String line : read("done-" + n).split("\n")) {
			if (!line.isBlank()) {
				check(line.startsWith("PASS"), line.replaceFirst("^(PASS|FAIL) ", ""));
			}
		}
	}

	// ====================================================================== player B (ordinary player)

	private void runB(ClientGameTestContext ctx) {
		awaitFile(ctx, "A-joined", 6000);
		connect(ctx);
		touch("B-joined", "");
		for (int n = 1; ; n++) {
			awaitFile(ctx, "req-" + n, 12000);
			String action = read("req-" + n).trim();
			log("B request " + n + ": " + action);
			List<String> results = new ArrayList<>();
			switch (action) {
				case "analyze-glass" -> {
					slot(ctx, 1);
					int mark = CHAT.size();
					lookAt(ctx, -1.5, Y + 0.5, 0.0);
					use(ctx);
					results.add(result(awaitChat(ctx, mark, "cable: linked", 60) != null,
							"B: B's analyzer shows the cable A laid inside the glass as linked"));
				}
				case "observe-lit" -> {
					touch("ack-" + n, "");
					results.add(result(waitUntil(ctx, 200, mc -> lit(mc, T2)),
							"B: T2 lights up in B's client after A's redstone pulse into T1"));
					screenshot(ctx, "mp-b-signal-" + n);
				}
				case "observe-work" -> {
					lookAt(ctx, 9.3, Y + 1.2, -14);
					results.add(result(waitUntil(ctx, 100, mc -> workOfA(mc) instanceof Assembly.Work w && w.kind() == Fastening.BOLTS), "B: B sees A tighten bolts"));
					screenshot(ctx, "mp-b-a-at-work");
					touch("ack-" + n, "");
					results.add(result(waitUntil(ctx, 300, mc -> workOfA(mc) == null), "B: B sees that A is done"));
				}
				case "remove-cell" -> {
					slot(ctx, 0);
					int mark = CHAT.size();
					ctx.getInput().holdShift();
					pause(ctx, 3);
					lookAt(ctx, 1.5, Y, 0.5);
					use(ctx);
					ctx.getInput().releaseShift();
					results.add(result(awaitChat(ctx, mark, "Cable removed", 60) != null,
							"B: B takes A's cable out with a real sneak-use (action bar)"));
				}
				case "paper-ap" -> {
					slot(ctx, 2);
					int mark = CHAT.size();
					lookAt(ctx, 0.5, Y + 0.5, 4.0);
					use(ctx);
					results.add(result(awaitChat(ctx, mark, "Only the owner or an operator", 60) != null,
							"B: a renamed paper from B (not owner, not operator) on A's access point is refused"));
				}
				case "op-command" -> {
					int mark = CHAT.size();
					cmd(ctx, "nextech net status 0 " + Y + " 3");
					String reply = awaitChat(ctx, mark, "(?i)unknown or incomplete command|unknown command", 60);
					results.add(result(reply != null, "B: /nextech is not available to B (not an operator): " + reply));
				}
				case "reconnect" -> {
					disconnect(ctx);
					pause(ctx, 60);
					connect(ctx);
					results.add(result(ctx.computeOnClient(mc -> mc.player != null && blockAt(mc, T2).is(NetworkContent.TERMINAL)),
							"B: B reconnects and sees the network blocks again"));
				}
				case "await-restart" -> {
					boolean dropped = waitUntil(ctx, 2400, mc -> mc.level == null);
					awaitFile(ctx, "server-up-2", 6000);
					connect(ctx);
					results.add(result(dropped && ctx.computeOnClient(mc -> mc.player != null), "B: B rejoins after the server restart"));
				}
				case "settings-own" -> {
					openLaptop(ctx);
					launch(ctx, "Settings");
					results.add(result(waitUntil(ctx, 200, mc -> line(mc, "Do not disturb").endsWith("off")),
							"B: B's Do not disturb is off while A's is on (preferences are per player): " + ctx.computeOnClient(mc -> line(mc, "Do not disturb"))));
					closeScreen(ctx);
					pause(ctx, 10);
				}
				case "laptop-on" -> {
					openLaptop(ctx);
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().on()),
							"B: using L2 switches it on and opens its screen in B's client"));
					results.add(result(waitUntil(ctx, 200, mc -> blockAt(mc, L2).getValue(LaptopBlock.ON)), "B: B's client shows L2's lid open"));
					closeScreen(ctx);
					pause(ctx, 10);
				}
				case "group-member" -> {
					String key = read("group-key").trim();
					openLaptop(ctx);
					launch(ctx, "Messages");
					results.add(result(waitUntil(ctx, 300, mc -> mc.screen instanceof LaptopScreen s && s.data().chats().stream().anyMatch(c -> c.key().equals(key)
							&& c.members() == 2)), "B: L2 is in A's group (two laptops)"));
					openChatRow(ctx, key);
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().group().stream().anyMatch(g -> !g.mine()
							&& g.name().equals("Lab crew"))), "B: B is a member, not the owner"));
					UUID l1 = ctx.computeOnClient(mc -> ((dev.nextech.mod.device.DeviceHostBlockEntity) mc.level.getBlockEntity(L1)).clientDeviceId()
							.orElseThrow().uuid());
					ctx.runOnClient(mc -> {
						net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.nextech.mod.sync.LaptopActionPayload(
								L2, dev.nextech.mod.sync.LaptopActionPayload.Action.GROUP_RENAME, java.util.Optional.empty(), 0, key + "\nB's crew"));
					});
					pause(ctx, 10);
					ctx.runOnClient(mc -> net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.nextech.mod.sync.LaptopActionPayload(
							L2, dev.nextech.mod.sync.LaptopActionPayload.Action.GROUP_REMOVE, java.util.Optional.of(l1), 0, key)));
					pause(ctx, 20);
					results.add(result(ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s && s.data().group().stream().anyMatch(g ->
							g.name().equals("Lab crew") && g.members().size() == 2)), "B: a member's forged rename and removal are refused"));
					clickBox(ctx);
					ctx.getInput().typeChars(FROM_B);
					pause(ctx, 5);
					click(ctx, "Send");
					results.add(result(waitUntil(ctx, 300, mc -> mc.screen instanceof LaptopScreen s && s.data().lines().stream().anyMatch(l -> l.outgoing()
							&& l.text().equals(FROM_B) && !l.deliveries().isEmpty()
							&& l.deliveries().getFirst().status() == dev.nextech.core.messaging.MessageStatus.DELIVERED.ordinal())),
							"B: B's group message is delivered to A's laptop"));
					closeScreen(ctx);
					pause(ctx, 10);
				}
				case "file-receive" -> {
					openLaptop(ctx);
					launch(ctx, "Files");
					results.add(result(waitUntil(ctx, 300, mc -> mc.screen instanceof LaptopScreen s && s.data().files().list().stream()
							.filter(f -> f.name().equals(MP_FILE)).count() == 1), "B: L2 has A's file, once"));
					results.add(result(ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s && s.data().files().transfers().stream()
							.anyMatch(t -> !t.outgoing() && t.name().equals(MP_FILE))), "B: L2 recorded it as received"));
					String id = read("file-id").trim();
					String transfer = read("transfer-id").trim();
					results.add(result(ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s && s.data().files().list().stream()
							.noneMatch(f -> f.id().equals(id))), "B: L2's copy has its own id"));
					String copy = ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s ? s.data().files().list().stream()
							.filter(f -> f.name().equals(MP_FILE)).findFirst().map(f -> f.id()).orElse("") : "");
					ctx.runOnClient(mc -> net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.nextech.mod.sync.LaptopActionPayload(
							L2, dev.nextech.mod.sync.LaptopActionPayload.Action.FILE_OPEN, java.util.Optional.empty(), 0, copy)));
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().files().text().equals(MP_TEXT)),
							"B: B opens it on L2: A's text"));
					ctx.runOnClient(mc -> net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.nextech.mod.sync.LaptopActionPayload(
							L2, dev.nextech.mod.sync.LaptopActionPayload.Action.FILE_OPEN, java.util.Optional.empty(), 0, id)));
					// the copy stays in view until the answer, which the server may leave to the screen's next refresh
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().files().open().isEmpty()),
							"B: L1's file id opens nothing on L2 (no remote file access)"));
					ctx.runOnClient(mc -> {
						net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.nextech.mod.sync.LaptopActionPayload(
								L2, dev.nextech.mod.sync.LaptopActionPayload.Action.FILE_SEND, java.util.Optional.of(UUID.randomUUID()), 0, copy + "\nx"));
					});
					pause(ctx, 10);
					ctx.runOnClient(mc -> net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.nextech.mod.sync.LaptopActionPayload(
							L2, dev.nextech.mod.sync.LaptopActionPayload.Action.TRANSFER_CANCEL, java.util.Optional.empty(), 0, transfer)));
					pause(ctx, 20);
					results.add(result(ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s && s.data().files().transfers().stream()
							.noneMatch(t -> t.outgoing())), "B: a made-up destination is refused: L2 sends nothing"));
					screenshot(ctx, "mp-b-files");
					closeScreen(ctx);
					pause(ctx, 10);
				}
				case "services-request" -> {
					String srv = read("srv-id").trim();
					openLaptop(ctx);
					launch(ctx, "Services");
					results.add(result(waitUntil(ctx, 400, mc -> appText(mc).contains("Server " + srv.substring(0, 8))), "B: L2's Services lists A's server"));
					sendApp(ctx, L2, "services", "open:" + srv);
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("Access no access")), "B: L2 has no access to A's server"));
					sendApp(ctx, L2, "services", "status"); // forged: the Status button is greyed out
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().startsWith("This laptop has no access")), "B: a forged Status request without access is refused"));
					pause(ctx, 15);
					click(ctx, "Request access");
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("request pending")), "B: L2's access request is pending"));
					launch(ctx, "Devices");
					sendApp(ctx, L2, "devices", "open:" + srv);
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("not in this laptop's list")), "B: A's server is not in B's Devices app (no remote administration)"));
					closeScreen(ctx);
				}
				case "services-view" -> {
					String srv = read("srv-id").trim();
					openLaptop(ctx);
					launch(ctx, "Services");
					sendApp(ctx, L2, "services", "open:" + srv);
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("view (allowed)")), "B: once allowed, L2 may view"));
					pause(ctx, 15);
					click(ctx, "Status");
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("Updated ") && appText(mc).contains("Production ")),
							"B: L2 reads the server's status"));
					screenshot(ctx, "mp-b-services-status");
					closeScreen(ctx);
				}
				case "services-control-refused" -> {
					String srv = read("srv-id").trim();
					openLaptop(ctx);
					launch(ctx, "Services");
					sendApp(ctx, L2, "services", "open:" + srv);
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("control (allowed)")), "B: L2 has CONTROL access now"));
					pause(ctx, 15);
					click(ctx, "Status");
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("Updated ") && appText(mc).contains("Production ")),
							"B: B may still read the status through L2 (its ordinary use)"));
					click(ctx, "Back");
					pause(ctx, 15);
					click(ctx, "Controls");
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("Only this laptop's owner or an operator can use controls through it.")
							&& appText(mc).contains("Switch Power Switch")), "B: the controls are shown, but B may not use them through L2"));
					String forged = ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen l && l.appView() != null ? l.appView().lines().stream()
							.flatMap(line -> line.buttons().stream()).filter(b -> b.action().startsWith("do:") && b.action().endsWith(":on")).findFirst()
							.map(b -> (b.enabled() ? "enabled " : "") + b.action()).orElse("") : "");
					results.add(result(forged.startsWith("do:"), "B: its On button is disabled for B (" + (forged.isEmpty() ? "none" : "found") + ")"));
					if (forged.startsWith("do:")) {
						sendApp(ctx, L2, "services", forged.replaceFirst("^enabled ", "")); // forged: what the greyed-out button would send
						results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
								&& l.appView().feedback().startsWith("Only this laptop's owner or an operator")), "B: a forged control from B is refused by the laptop"));
					}
					screenshot(ctx, "mp-b-services-controls-refused");
					closeScreen(ctx);
				}
				case "place-l4" -> {
					waitUntil(ctx, 200, mc -> mc.player != null && mc.player.position().distanceToSqr(-2.5, Y, -3.5) < 0.01);
					closeScreen(ctx);
					slot(ctx, 3);
					lookAt(ctx, -0.5, Y, -5.5);
					use(ctx);
					results.add(result(waitUntil(ctx, 200, mc -> blockAt(mc, L4).getBlock() instanceof LaptopBlock), "B: B places its own laptop by hand"));
					slot(ctx, 8);
				}
				case "flow-find-save-request" -> {
					String srv = read("srv-id").trim();
					results.add(result(openL4(ctx), "B: B's laptop opens (and switches on)"));
					launch(ctx, "Services");
					results.add(result(waitUntil(ctx, 600, mc -> appText(mc).contains("Server " + srv.substring(0, 8))), "B: L4 discovers A's server"));
					sendApp(ctx, L4, "services", "open:" + srv);
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("Access no access")), "B: no access yet"));
					click(ctx, "Save");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Saved yes")), "B: B saves the server (a bookmark: still no access)"));
					pause(ctx, 15);
					click(ctx, "Request access");
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("request pending")), "B: L4's request is pending"));
					closeScreen(ctx);
				}
				case "flow-status-report" -> {
					String srv = read("srv-id").trim();
					openL4(ctx);
					launch(ctx, "Services");
					sendApp(ctx, L4, "services", "open:" + srv);
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("view (allowed)") && appText(mc).contains("Controls: not available")),
							"B: L4 may view, controls not available"));
					pause(ctx, 15);
					click(ctx, "Status");
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("Updated ") && appText(mc).contains("Production ")), "B: L4 reads the status"));
					click(ctx, "Report");
					pause(ctx, 10);
					click(ctx, "Save");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().startsWith("Saved to Files as")), "B: the report is saved"));
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.data().files().list().stream()
							.anyMatch(f -> f.name().endsWith(" status"))), "B: in L4's own Files"));
					closeScreen(ctx);
				}
				case "flow-control" -> {
					String srv = read("srv-id").trim();
					openL4(ctx);
					launch(ctx, "Services");
					sendApp(ctx, L4, "services", "open:" + srv);
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("control (allowed)")), "B: L4 has CONTROL"));
					pause(ctx, 15);
					click(ctx, "Controls");
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("Switch Power Switch") && !appText(mc).contains("Only this laptop's owner")),
							"B: L4 lists the exposed switch, usable by its owner"));
					pause(ctx, 15);
					click(ctx, "On");
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("Done: switch turned on")), "B: B turns A's switch on through the server"));
					screenshot(ctx, "mp-b-services-control-done");
					closeScreen(ctx);
				}
				case "flow-downgraded" -> {
					String srv = read("srv-id").trim();
					openL4(ctx);
					launch(ctx, "Services");
					sendApp(ctx, L4, "services", "open:" + srv);
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("view (allowed)") && appText(mc).contains("Controls: not available")),
							"B: after the downgrade L4 shows view access and no controls"));
					sendApp(ctx, L4, "services", "controls");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().startsWith("This laptop has no control access")), "B: the Controls view is refused"));
					closeScreen(ctx);
				}
				case "flow-removed" -> {
					String srv = read("srv-id").trim();
					openL4(ctx);
					launch(ctx, "Services");
					sendApp(ctx, L4, "services", "open:" + srv);
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("control (allowed)")), "B: CONTROL again"));
					pause(ctx, 15);
					click(ctx, "Controls");
					results.add(result(waitUntil(ctx, 300, mc -> appText(mc).contains("The owner exposes no controls on this server.")),
							"B: the removed switch is not offered any more"));
					closeScreen(ctx);
				}
				case "flow-revoked" -> {
					String srv = read("srv-id").trim();
					openL4(ctx);
					launch(ctx, "Services");
					sendApp(ctx, L4, "services", "open:" + srv);
					results.add(result(waitUntil(ctx, 400, mc -> appText(mc).contains("access revoked")), "B: L4 shows access revoked"));
					sendApp(ctx, L4, "services", "status");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().startsWith("This laptop has no access")), "B: and its next request is refused"));
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Saved yes")), "B: the bookmark is still there, giving nothing"));
					closeScreen(ctx);
				}
				case "services-revoked" -> {
					String srv = read("srv-id").trim();
					openLaptop(ctx);
					launch(ctx, "Services");
					sendApp(ctx, L2, "services", "open:" + srv);
					results.add(result(waitUntil(ctx, 400, mc -> appText(mc).contains("access revoked")), "B: after the revoke L2 shows access revoked"));
					sendApp(ctx, L2, "services", "status");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().startsWith("This laptop has no access")), "B: and Status is refused"));
					closeScreen(ctx);
				}
				case "far-files" -> {
					waitUntil(ctx, 200, mc -> mc.player != null && mc.player.position().distanceToSqr(30.5, mc.player.getY(), 30.5) < 1);
					String id = read("file-id").trim();
					String transfer = read("transfer-id").trim();
					ctx.runOnClient(mc -> {
						net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.nextech.mod.sync.LaptopActionPayload(
								L1, dev.nextech.mod.sync.LaptopActionPayload.Action.FILE_DELETE, java.util.Optional.empty(), 0, id));
						net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.nextech.mod.sync.LaptopActionPayload(
								L1, dev.nextech.mod.sync.LaptopActionPayload.Action.TRANSFER_CANCEL, java.util.Optional.empty(), 0, transfer));
						net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.nextech.mod.sync.LaptopActionPayload(
								L1, dev.nextech.mod.sync.LaptopActionPayload.Action.FILE_OPEN, java.util.Optional.empty(), 0, id));
					});
					pause(ctx, 20);
					results.add(result(true, "B: sent a forged delete, cancel and open for L1's file from 40 blocks away"));
				}
				case "group-receive" -> {
					String key = read("group-key").trim();
					openLaptop(ctx);
					launch(ctx, "Messages");
					openChatRow(ctx, key);
					results.add(result(waitUntil(ctx, 600, mc -> mc.screen instanceof LaptopScreen s && s.data().lines().stream()
							.filter(l -> l.text().equals(GROUP_MAIL)).count() == 1), "B: A's queued group message arrives once L2 is on, exactly once"));
					screenshot(ctx, "mp-b-group");
					closeScreen(ctx);
					pause(ctx, 10);
				}
				case "group-once" -> {
					String key = read("group-key").trim();
					openLaptop(ctx);
					launch(ctx, "Messages");
					openChatRow(ctx, key);
					results.add(result(waitUntil(ctx, 300, mc -> mc.screen instanceof LaptopScreen s && s.data().lines().stream()
							.filter(l -> l.text().equals(GROUP_MAIL)).count() == 1 && s.data().lines().stream().filter(l -> l.text().equals(FROM_B)).count() == 1),
							"B: after the restart L2's group holds each message once"));
					closeScreen(ctx);
					pause(ctx, 10);
				}
				case "laptop-off" -> {
					waitUntil(ctx, 200, mc -> mc.player != null && mc.player.position().distanceToSqr(-2.5, Y, -3.5) < 0.01);
					closeScreen(ctx);
					slot(ctx, 8);
					lookAt(ctx, -3.5, Y + 0.1, -5.5);
					ctx.getInput().holdShift();
					pause(ctx, 3);
					use(ctx);
					ctx.getInput().releaseShift();
					results.add(result(waitUntil(ctx, 200, mc -> !blockAt(mc, L2).getValue(LaptopBlock.ON)), "B: B switches L2 off (sneak-use)"));
				}
				case "far-queue" -> {
					waitUntil(ctx, 200, mc -> mc.player != null && mc.player.position().distanceToSqr(30.5, mc.player.getY(), 30.5) < 1);
					String key = ctx.computeOnClient(mc -> ((dev.nextech.mod.device.DeviceHostBlockEntity) mc.level.getBlockEntity(L2)).clientDeviceId()
							.map(id -> "dev:" + id.uuid()).orElse("?"));
					ctx.runOnClient(mc -> {
						net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.nextech.mod.sync.LaptopActionPayload(
								L1, dev.nextech.mod.sync.LaptopActionPayload.Action.DELETE_CHAT, java.util.Optional.empty(), 0, key));
						net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.nextech.mod.sync.LaptopActionPayload(
								L1, dev.nextech.mod.sync.LaptopActionPayload.Action.REMOVE_CONTACT,
								java.util.Optional.of(UUID.fromString(key.substring(4))), 0, ""));
					});
					pause(ctx, 20);
					results.add(result(true, "B: sent forged queue and contact changes for L1 from 40 blocks away"));
				}
				case "laptop-on-receive" -> {
					openLaptop(ctx);
					launch(ctx, "Messages");
					results.add(result(waitUntil(ctx, 600, mc -> mc.screen instanceof LaptopScreen s
							&& s.data().chats().stream().anyMatch(c -> c.last().equals(QUEUED_MAIL))), "B: the queued message arrives at L2 once it is on"));
					click(ctx, "Open"); // the most recent conversation: L1's
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s
							&& s.data().lines().stream().filter(l -> l.text().equals(QUEUED_MAIL)).count() == 1), "B: exactly once"));
					screenshot(ctx, "mp-b-queued-arrived");
					closeScreen(ctx);
					pause(ctx, 10);
				}
				case "contacts-isolated" -> {
					openLaptop(ctx);
					launch(ctx, "Messages");
					click(ctx, "People");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.data().on()) && ctx.computeOnClient(mc ->
							mc.screen instanceof LaptopScreen s && s.data().contacts().isEmpty()), "B: L2 has no contacts: A's contact on L1 is L1's alone"));
					ctx.runOnClient(mc -> net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new dev.nextech.mod.sync.LaptopActionPayload(
							L2, dev.nextech.mod.sync.LaptopActionPayload.Action.ADD_CONTACT, java.util.Optional.of(UUID.randomUUID()), 0, "forged")));
					pause(ctx, 40);
					results.add(result(ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s && s.data().contacts().isEmpty()
							&& s.data().log().stream().anyMatch(l -> l.contains("not reachable"))), "B: a forged contact for a made-up device is refused"));
					results.add(result(ctx.computeOnClient(mc -> mc.screen instanceof LaptopScreen s
							&& (s.data().contacts().toString() + s.data().devices().toString()).matches("(?s)^((?!Player[AB]).)*$")),
							"B: no player name in L2's contact and laptop lists (owners are not disclosed)"));
					closeScreen(ctx);
					pause(ctx, 10);
				}
				case "laptop-inbox" -> {
					openLaptop(ctx);
					// the conversation is L1's device (the network's sender identity), whatever its hostname
					String l1 = ctx.computeOnClient(mc -> ((dev.nextech.mod.device.DeviceHostBlockEntity) mc.level.getBlockEntity(L1)).clientDeviceId()
							.map(id -> "dev:" + id.uuid()).orElse("?"));
					results.add(result(waitUntil(ctx, 300, mc -> mc.screen instanceof LaptopScreen s
							&& s.data().chats().stream().anyMatch(c -> c.key().equals(l1))), "B: the conversation is keyed by L1's device id " + l1));
					launch(ctx, "Messages");
					openChatRow(ctx, l1);
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen s && s.chatSelection().equals(l1)
							&& s.data().lines().stream().filter(x -> x.text().equals(MAIL)).count() == 1
							&& s.data().lines().stream().filter(x -> x.text().equals(QUEUED_MAIL)).count() <= 1),
							"B: L2's screen in B's client shows the message A typed on L1 (" + MAIL + "), once (and the queued one at most once)"));
					screenshot(ctx, "mp-b-laptop-inbox-" + n);
					closeScreen(ctx);
					pause(ctx, 10);
				}
 				case "config-refused" -> {
					openLaptop(ctx);
					launch(ctx, "Config");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Router")), "B: L2's Network Config lists the router"));
					click(ctx, "Open");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Read only")), "B: for B the router is read only"));
					boolean greyed = ctx.computeOnClient(mc -> mc.screen.children().stream()
							.filter(w -> w instanceof net.minecraft.client.gui.components.Button b && b.visible && b.getMessage().getString().equals("Auto"))
							.noneMatch(w -> ((net.minecraft.client.gui.components.Button) w).active));
					results.add(result(greyed, "B: its change buttons are greyed out"));
					// A forged request, as a modified client could send it: the server must refuse it.
					ctx.runOnClient(mc -> net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
							new dev.nextech.mod.sync.LaptopAppActionPayload(L2, "netconfig", "face:0:auto", java.util.Map.of())));
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().startsWith("Only the owner or an operator")),
							"B: a forged change from B's client is refused by the server"));
					results.add(result(ctx.computeOnClient(mc -> line(mc, "down").contains("transit")), "B: and the router keeps A's setting"));
					closeScreen(ctx);
				}
 				case "devices-refused" -> {
					openLaptop(ctx);
					launch(ctx, "Devices");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).startsWith("Device Manager")), "B: L2's Device Manager opens"));
					UUID t1 = ctx.computeOnClient(mc -> ((dev.nextech.mod.device.DeviceHostBlockEntity) mc.level.getBlockEntity(T1)).clientDeviceId()
							.orElseThrow().uuid());
					sendApp(ctx, L2, "devices", "open:" + UUID.randomUUID());
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("not in this laptop's list")), "B: a forged device id is refused"));
					sendApp(ctx, L2, "devices", "open:" + t1);
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Redstone channel 5") && appText(mc).contains("Read only")),
							"B: T1 is read only for B and shows A's channel 5"));
					sendApp(ctx, L2, "devices", "term:channel:9"); // forged: B's buttons are greyed out
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().startsWith("Only the owner or an operator")), "B: a forged channel change is refused"));
					sendApp(ctx, L2, "devices", "lap:rename");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("does not have that setting")), "B: a setting the terminal does not have is refused"));
					closeScreen(ctx);
				}
 				case "observe-automation", "observe-automation-again" -> {
					closeScreen(ctx);
					int edges = countEdges(ctx, T2, 2, 500);
					results.add(result(edges >= 2, "B: T2 pulses from A's automation while A's laptop is closed"
							+ (action.endsWith("again") ? " (after A's disconnect and the server restart)" : "") + ": " + edges + " pulses"));
					if (!action.endsWith("again")) {
						// forged: B tries to turn A's automation off from L2 (B is neither its owner nor an operator)
						openLaptop(ctx);
						launch(ctx, "Automate");
						results.add(result(waitUntil(ctx, 200, mc -> appText(mc).startsWith("Redstone Automation") && !appText(mc).contains("every 100 t")),
								"B: B does not see A's automation"));
						sendApp(ctx, L2, "automation", "off:" + read("auto-id").trim());
						results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
								&& l.appView().feedback().startsWith("Only its owner or an operator")), "B: a forged \"off\" for A's automation is refused"));
						closeScreen(ctx);
						results.add(result(countEdges(ctx, T2, 1, 300) >= 1, "B: and it still runs"));
					}
				}
				case "battery-refused" -> {
					// B (not an operator) and a battery without owner: B may neither target it nor change it
					openLaptop(ctx);
					launch(ctx, "Automate");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).startsWith("Redstone Automation") && !appText(mc).contains("set charge only")),
							"B: B does not see A's battery automation"));
					UUID bat = ctx.computeOnClient(mc -> ((dev.nextech.mod.device.DeviceHostBlockEntity) mc.level.getBlockEntity(BAT)).clientDeviceId()
							.orElseThrow().uuid());
					click(ctx, "New");
					pause(ctx, 10);
					sendApp(ctx, L2, "automation", "action:BATTERY");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Pick the battery to set") && appText(mc).contains("None near")),
							"B: no battery B may configure is offered"));
					sendApp(ctx, L2, "automation", "target:" + bat);
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("not one you may use")), "B: a forged battery target is refused"));
					// the redstone-mode action: none of the (unowned) switches and generators is offered to B, nor accepted
					UUID gen = ctx.computeOnClient(mc -> ((dev.nextech.mod.device.DeviceHostBlockEntity) mc.level.getBlockEntity(T1.below())).clientDeviceId()
							.orElseThrow().uuid());
					sendApp(ctx, L2, "automation", "action:REDSTONE");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Pick the switch, generator or machine") && appText(mc).contains("None near")),
							"B: no switch or generator B may configure is offered"));
					sendApp(ctx, L2, "automation", "target:" + gen);
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("not one you may use")), "B: a forged generator target for a redstone mode is refused"));
					sendApp(ctx, L2, "automation", "rmode:TOGGLE");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().equals("Unknown redstone mode")), "B: an unknown redstone mode is refused"));
					// the message action: A's laptop is not B's to alert
					UUID l1 = ctx.computeOnClient(mc -> ((dev.nextech.mod.device.DeviceHostBlockEntity) mc.level.getBlockEntity(L1)).clientDeviceId()
							.orElseThrow().uuid());
					sendApp(ctx, L2, "automation", "action:MESSAGE");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Pick the laptop to alert") && !appText(mc).contains("Laptop -6 ")),
							"B: the laptop picker does not offer A's laptop"));
					sendApp(ctx, L2, "automation", "target:" + l1);
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("not one you may use")), "B: a forged laptop target for an alert is refused"));
					// switch and breaker triggers: nothing of A's (or unowned) is offered to B, a forged source and filter are refused
					sendApp(ctx, L2, "automation", "mode:ON_SWITCH");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Pick the power switch to watch") && appText(mc).contains("None near")),
							"B: no power switch B may watch is offered"));
					sendApp(ctx, L2, "automation", "mode:ON_BREAKER");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Pick the circuit breaker to watch") && appText(mc).contains("None near")),
							"B: no circuit breaker B may watch is offered"));
					sendApp(ctx, L2, "automation", "source:" + gen);
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("not one you may use")), "B: a forged breaker source (a generator) is refused"));
					sendApp(ctx, L2, "automation", "change:FLICKER");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().equals("Unknown change")), "B: an unknown trip/reset filter is refused"));
					sendApp(ctx, L2, "automation", "mode:ON_PRESENCE");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Pick the presence sensor to watch") && appText(mc).contains("None near")),
							"B: no presence sensor B may watch is offered"));
					sendApp(ctx, L2, "automation", "source:" + gen);
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("not one you may use")), "B: a forged presence source (a generator) is refused"));
					sendApp(ctx, L2, "automation", "delay:99999");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().startsWith("A delay is 0 to 72000 ticks")), "B: a forged delay above the limit is refused"));
					sendApp(ctx, L2, "automation", "delay:-5");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().startsWith("A delay is 0 to 72000 ticks")), "B: a negative delay is refused"));
					sendApp(ctx, L2, "automation", "ctype:RAINING");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().equals("Unknown condition")), "B: an unknown condition type is refused"));
					sendApp(ctx, L2, "automation", "ctype:SWITCH");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Pick the device to check") && appText(mc).contains("None near")),
							"B: no switch B may read is offered for a condition"));
					sendApp(ctx, L2, "automation", "csource:" + gen);
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("not one you may use")), "B: a forged condition source (a generator) is refused"));
					sendApp(ctx, L2, "automation", "ctype:GENERATOR");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Pick the device to check") && appText(mc).contains("None near")),
							"B: no generator B may read is offered for a fuel condition"));
					sendApp(ctx, L2, "automation", "csource:" + gen);
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("not one you may use")), "B: a forged fuel condition source is refused"));
					sendApp(ctx, L2, "automation", "ctype:TIME");
					sendApp(ctx, L2, "automation", "csource:" + gen);
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("not one you may use")), "B: a device for a time condition is refused"));
					// the second ("and if") slot: the same rules
					sendApp(ctx, L2, "automation", "cslot:2");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Editing And if")), "B: the \"and if\" slot opens"));
					sendApp(ctx, L2, "automation", "ctype:BATTERY");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Pick the device to check") && appText(mc).contains("None near")),
							"B: no battery B may read is offered for the \"and if\" condition"));
					sendApp(ctx, L2, "automation", "csource:" + bat);
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("not one you may use")), "B: an unowned battery forged as the \"and if\" source is refused"));
					sendApp(ctx, L2, "automation", "ctype:SWITCH"); // clears the feedback
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null && l.appView().feedback().isEmpty()
							&& appText(mc).contains("Pick the device to check")), "B: a switch for the \"and if\" condition: none offered"));
					sendApp(ctx, L2, "automation", "csource:" + gen);
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("not one you may use")), "B: a forged \"and if\" source of the wrong type is refused"));
					launch(ctx, "Devices");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).startsWith("Device Manager")), "B: L2's Device Manager"));
					sendApp(ctx, L2, "devices", "open:" + bat);
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Mode normal") || appText(mc).contains("Mode charge only")),
							"B: the battery's page, read only"));
					sendApp(ctx, L2, "devices", "bat:DISABLED");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().startsWith("Only the owner or an operator")), "B: a forged battery mode change is refused"));
					sendApp(ctx, L2, "devices", "open:" + gen);
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).contains("Redstone ignored")), "B: T1's generator page, redstone ignored"));
					sendApp(ctx, L2, "devices", "rs:ON_WHEN_POWERED");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().startsWith("Only the owner or an operator")), "B: a forged redstone mode change is refused"));
					sendApp(ctx, L2, "devices", "brk:reset");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("does not have that setting")), "B: a forged breaker reset on a generator is refused"));
					sendApp(ctx, L2, "devices", "brk:set");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("does not have that setting")), "B: forged breaker settings on a generator are refused"));
					sendApp(ctx, L2, "devices", "ps:radius");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("does not have that setting")), "B: a forged sensor radius on a generator is refused"));
					closeScreen(ctx);
				}
				case "energy-view" -> {
					openLaptop(ctx);
					launch(ctx, "Energy");
					results.add(result(waitUntil(ctx, 200, mc -> appText(mc).startsWith("Energy") && appText(mc).contains("Production")),
							"B: L2's Energy overview, while A looks at its list"));
					sendApp(ctx, L2, "energy", "grid:" + UUID.randomUUID() + "|devices");
					results.add(result(waitUntil(ctx, 200, mc -> mc.screen instanceof LaptopScreen l && l.appView() != null
							&& l.appView().feedback().contains("not in this laptop's list")), "B: a forged grid id is refused"));
					closeScreen(ctx);
				}
				case "router-dark" -> results.add(result(waitUntil(ctx, 200, mc -> !blockAt(mc, new BlockPos(-5, Y, -8)).getValue(NetworkBlock.POWERED)),
						"B: B's client shows the unpowered router dark too"));
				case "exit" -> {
					disconnect(ctx);
					touch("done-" + n, "");
					return;
				}
				default -> results.add(result(false, "B: unknown request " + action));
			}
			touch("done-" + n, String.join("\n", results));
		}
	}

	private String result(boolean ok, String text) {
		check(ok, text);
		return (ok ? "PASS " : "FAIL ") + text;
	}

	// ====================================================================== helpers

	private void connect(ClientGameTestContext ctx) {
		ctx.runOnClient(mc -> ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(ADDRESS),
				new ServerData("NexTech MP test", ADDRESS, ServerData.Type.OTHER), false, null));
		boolean joined = waitUntil(ctx, 2400, mc -> mc.player != null && mc.level != null);
		if (!joined) {
			throw new AssertionError(role + " could not join " + ADDRESS);
		}
		pause(ctx, 60);
		log("joined");
	}

	private void disconnect(ClientGameTestContext ctx) {
		ctx.runOnClient(mc -> {
			if (mc.level != null) {
				mc.disconnectFromWorld(Component.literal("leaving"));
			}
			mc.setScreen(new TitleScreen());
		});
		waitUntil(ctx, 400, mc -> mc.level == null);
		pause(ctx, 10);
		log("left");
	}

	/**
	 * Waits about {@code ticks} real game ticks. Client ticks in a client test run faster than real
	 * time, and the server runs at its own pace, so every wait also sleeps.
	 */
	private static void pause(ClientGameTestContext ctx, int ticks) {
		for (int i = 0; i < ticks; i++) {
			ctx.waitTick();
			try {
				Thread.sleep(50);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(e);
			}
		}
	}

	private static void cmd(ClientGameTestContext ctx, String command) {
		ctx.runOnClient(mc -> mc.player.connection.sendCommand(command));
		pause(ctx, 4);
	}

	private static void give(ClientGameTestContext ctx, String who, int slot, String item) {
		cmd(ctx, "item replace entity " + who + " hotbar." + slot + " with " + item);
	}

	private static void set(ClientGameTestContext ctx, BlockPos pos, String block) {
		cmd(ctx, "setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " " + block);
	}

	/** A generator with a full fuel store (operator command). */
	private static void generator(ClientGameTestContext ctx, BlockPos pos) {
		set(ctx, pos, "nextech:generator");
		cmd(ctx, "nextech energy fuel " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " 2560000");
	}

	private static void cable(ClientGameTestContext ctx, int x, int y, int z) {
		cmd(ctx, "nextech cable place " + x + " " + y + " " + z);
	}

	private static void tp(ClientGameTestContext ctx, String who, double x, double z) {
		cmd(ctx, "tp " + who + " " + x + " " + Y + " " + z);
		if (who.equals("@s")) {
			waitUntil(ctx, 200, mc -> mc.player != null && mc.player.position().distanceToSqr(x, Y, z) < 0.01);
		}
		pause(ctx, 20);
	}

	private static void slot(ClientGameTestContext ctx, int slot) {
		ctx.getInput().pressKey(options -> options.keyHotbarSlots[slot]);
		pause(ctx, 3);
	}

	private static void lookAt(ClientGameTestContext ctx, double x, double y, double z) {
		ctx.runOnClient(mc -> {
			Vec3 eye = mc.player.getEyePosition();
			double dx = x - eye.x;
			double dy = y - eye.y;
			double dz = z - eye.z;
			float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
			float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
			mc.player.setYRot(yaw);
			mc.player.setXRot(pitch);
			mc.player.yRotO = yaw;
			mc.player.xRotO = pitch;
		});
		pause(ctx, 3);
	}

	private static void use(ClientGameTestContext ctx) {
		ctx.getInput().pressKey(options -> options.keyUse);
		pause(ctx, 5);
	}

	private static BlockState blockAt(ClientGameTestContext ctx, BlockPos pos) {
		return ctx.computeOnClient(mc -> blockAt(mc, pos));
	}

	private static BlockState blockAt(Minecraft mc, BlockPos pos) {
		return mc.level.getBlockState(pos);
	}

	private static boolean lit(Minecraft mc, BlockPos pos) {
		if (mc.level == null) {
			return false;
		}
		BlockState state = mc.level.getBlockState(pos);
		return state.hasProperty(TerminalBlock.LIT) && state.getValue(TerminalBlock.LIT);
	}

	private static boolean waitUntil(ClientGameTestContext ctx, int ticks, java.util.function.Predicate<Minecraft> condition) {
		for (int i = 0; i < ticks; i++) {
			if (ctx.computeOnClient(condition::test)) {
				return true;
			}
			pause(ctx, 1);
		}
		return ctx.computeOnClient(condition::test);
	}

	private static String awaitChat(ClientGameTestContext ctx, int from, String regex, int ticks) {
		Pattern pattern = Pattern.compile(regex);
		for (int i = 0; i <= ticks; i++) {
			for (String line : CHAT.subList(Math.min(from, CHAT.size()), CHAT.size())) {
				if (pattern.matcher(line).find()) {
					return line;
				}
			}
			pause(ctx, 1);
		}
		return null;
	}

	private void screenshot(ClientGameTestContext ctx, String name) {
		ctx.takeScreenshot(name);
	}

	private void check(boolean ok, String text) {
		log((ok ? "MP-CHECK PASS " : "MP-CHECK FAIL ") + text);
		if (!ok) {
			failures.add(text);
		}
	}

	private void log(String text) {
		System.out.println("[MP " + role + "] " + text);
	}

	private void touch(String name, String content) {
		try {
			Path tmp = sync.resolve(name + ".tmp");
			Files.writeString(tmp, content, StandardCharsets.UTF_8);
			Files.move(tmp, sync.resolve(name), java.nio.file.StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private String read(String name) {
		try {
			return Files.readString(sync.resolve(name), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private void awaitFile(ClientGameTestContext ctx, String name, int ticks) {
		for (int i = 0; i < ticks; i++) {
			if (Files.exists(sync.resolve(name))) {
				return;
			}
			pause(ctx, 1);
		}
		throw new AssertionError(role + " waited too long for " + name);
	}

	/** Opens (or brings to the front) a laptop application through the desktop's launcher, with real clicks. */
	private void launch(ClientGameTestContext ctx, String title) {
		clickShell(ctx, "start", "Apps");
		clickShell(ctx, "launcher", title);
	}

	/** Clicks one of the laptop desktop's own buttons (see LaptopScreen#shellButton) with real input. */
	private void clickShell(ClientGameTestContext ctx, String kind, String label) {
		double[] at = ctx.computeOnClient(mc -> {
			if (!(mc.screen instanceof dev.nextech.client.LaptopScreen l)) {
				return null;
			}
			double scale = mc.getWindow().getGuiScale();
			return l.shellButton(kind, label)
					.map(b -> new double[] {(b.getX() + b.getWidth() / 2.0) * scale, (b.getY() + b.getHeight() / 2.0) * scale}).orElse(null);
		});
		check(at != null, "the desktop " + kind + " button \"" + label + "\" is shown");
		if (at != null) {
			ctx.getInput().setCursorPos(at[0], at[1]);
			ctx.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT);
		}
		pause(ctx, 10);
	}

}
