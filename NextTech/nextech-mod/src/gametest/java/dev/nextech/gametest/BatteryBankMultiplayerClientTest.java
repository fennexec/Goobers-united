package dev.nextech.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The real players of scripts/bank-multiplayer-test.sh (docs/BATTERY_BANKS.md §12 F4–F7): PlayerA (operator) and
 * PlayerB (ordinary player) join the dedicated server and press "use" when the script asks, so every battery
 * they own is placed through the real client, network and placement path. Runs only in that scenario (the
 * sync folder holds {@code scenario-bank}); everything else is checked on the server by the script.
 *
 * <p>Protocol: the script writes {@code click-<role>-<n>} (n = 1, 2, …) after aiming the player; the client
 * presses "use" and answers {@code clicked-<role>-<n>}. {@code done} ends the client.
 */
public final class BatteryBankMultiplayerClientTest implements FabricClientGameTest {
	private static final String ADDRESS = "localhost:25599";

	@Override
	public void runTest(ClientGameTestContext ctx) {
		String role = System.getProperty("nextech.mp.role");
		if (role == null) {
			return;
		}
		Path sync = Path.of(System.getProperty("nextech.mp.sync"));
		if (!Files.exists(sync.resolve("scenario-bank"))) {
			return; // the general multiplayer test (NexTechMultiplayerClientTest)
		}
		ctx.runOnClient(mc -> {
			mc.options.pauseOnLostFocus = false;
			mc.options.enableVsync().set(false); // a hidden window with vsync gets hardly any frames (Wayland), and ticks wait for frames
			mc.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
		});
		ctx.runOnClient(mc -> ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(ADDRESS),
				new ServerData("NexTech bank MP test", ADDRESS, ServerData.Type.OTHER), false, null));
		boolean joined = false;
		for (int i = 0; i < 2400 && !joined; i++) {
			joined = ctx.computeOnClient(mc -> mc.player != null && mc.level != null);
			ctx.waitTicks(1);
		}
		if (!joined) {
			throw new AssertionError(role + " could not join " + ADDRESS);
		}
		ctx.waitTicks(40);
		touch(sync, "joined-" + role);
		System.out.println("[MP-BANK " + role + "] joined");
		int n = 1;
		for (int t = 0; t < 20 * 60 * 15 && !Files.exists(sync.resolve("done")); t++) {
			if (Files.exists(sync.resolve("click-" + role + "-" + n))) {
				ctx.waitTicks(4); // the teleport and the held item have arrived
				ctx.getInput().pressKey(options -> options.keyUse);
				ctx.waitTicks(6);
				System.out.println("[MP-BANK " + role + "] clicked " + n);
				touch(sync, "clicked-" + role + "-" + n);
				n++;
			}
			ctx.waitTicks(1);
		}
		ctx.runOnClient(mc -> {
			if (mc.level != null) {
				mc.disconnectFromWorld(Component.literal("leaving"));
			}
			mc.setScreen(new TitleScreen());
		});
		ctx.waitTicks(20);
	}

	private static void touch(Path sync, String name) {
		try {
			Path tmp = sync.resolve(name + ".tmp");
			Files.writeString(tmp, "", StandardCharsets.UTF_8);
			Files.move(tmp, sync.resolve(name), java.nio.file.StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

}
