package dev.nextech.gametest;

import dev.nextech.mod.content.machine.ChargingPadBlockEntity;
import dev.nextech.mod.content.machine.ProcessorBlockEntity;
import dev.nextech.mod.content.machine.ProcessorMenu;
import dev.nextech.mod.content.network.NetworkContent;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import org.lwjgl.glfw.GLFW;

/** Electric furnace, crusher and charging pad: how they look, their screen, the pad with real clicks. {@code NEXTECH_CLIENT_ONLY=machines}. */
public final class MachineClientTest implements FabricClientGameTest {
	private static final int Y = -60;
	private static final BlockPos FURNACE = new BlockPos(-2, Y, 3);
	private static final BlockPos CRUSHER = new BlockPos(0, Y, 3);
	private static final BlockPos PAD = new BlockPos(2, Y, 3);

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null
				|| System.getenv("NEXTECH_CLIENT_ONLY") != null && !"machines".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamerule doDaylightCycle false");
			server.runCommand("time set noon");
			server.runCommand("fill -12 " + (Y - 2) + " -12 12 " + (Y - 1) + " 12 minecraft:smooth_stone");
			server.runCommand("fill -12 " + Y + " -12 12 " + (Y + 6) + " 12 minecraft:air");
			server.runCommand("gamemode survival @a");
			String[] names = {"electric_furnace", "crusher", "charging_pad"};
			for (int i = 0; i < 3; i++) {
				int x = -2 + i * 2;
				server.runCommand("setblock " + x + " " + Y + " 4 nextech:generator");
				server.runCommand("setblock " + x + " " + Y + " 3 nextech:" + names[i] + "[facing=north]");
				server.runCommand("nextech energy fuel " + x + " " + Y + " 4 2560000");
				String[] turned = {"south", "east", "west"};
				for (int k = 0; k < 3; k++) {
					server.runCommand("setblock " + (x) + " " + Y + " " + (-4 - k * 2) + " nextech:" + names[i] + "[facing=" + turned[k] + "]");
				}
			}
			context.waitTicks(20);
			server.runCommand("item replace block -2 " + Y + " 3 container.0 with minecraft:raw_iron 40");
			server.runCommand("item replace block 0 " + Y + " 3 container.0 with minecraft:raw_copper 40");
			server.runCommand("item replace entity @p hotbar.0 with nextech:laptop");
			server.runCommand("item replace entity @p hotbar.1 with minecraft:air");
			server.runCommand("item replace entity @p hotbar.2 with nextech:electric_furnace");
			server.runCommand("item replace entity @p hotbar.3 with nextech:crusher");
			server.runCommand("item replace entity @p hotbar.4 with nextech:charging_pad");
			server.runCommand("item replace entity @p hotbar.5 with nextech:iron_dust 3");
			server.runCommand("item replace entity @p hotbar.6 with nextech:gold_dust 3");
			server.runCommand("item replace entity @p hotbar.7 with nextech:copper_dust 3");
			context.getInput().pressKey(options -> options.keyHotbarSlots[0]);
			look(context, server, "2.5 " + Y + " 1.4 0 34");
			world.getClientWorld().waitForChunksRender();
			context.getInput().pressKey(options -> options.keyUse); // the new laptop onto the pad
			context.waitTicks(30);
			check(server.computeOnServer(s -> ((ChargingPadBlockEntity) s.overworld().getBlockEntity(PAD)).percent()) > 0, "it charges");
			context.getInput().pressKey(options -> options.keyHotbarSlots[1]);
			look(context, server, "0.5 " + Y + " 0.4 0 25");
			context.takeScreenshot("nextech-machines-1-working");
			look(context, server, "-1.5 " + Y + " 1.6 0 35");
			context.takeScreenshot("nextech-machines-2-furnace");
			look(context, server, "0.5 " + Y + " 1.6 0 35");
			context.takeScreenshot("nextech-machines-3-crusher");
			context.waitTicks(6);
			context.takeScreenshot("nextech-machines-3-crusher-later");
			look(context, server, "2.5 " + (Y + 1) + " 2.2 0 60");
			context.takeScreenshot("nextech-machines-4-pad");
			look(context, server, "0.5 " + (Y + 1) + " -2.0 180 38");
			context.takeScreenshot("nextech-machines-5-backs");
			look(context, server, "0.5 " + (Y + 3) + " 1.6 0 60");
			context.takeScreenshot("nextech-machines-6-above");

			for (int i = 0; i < 2; i++) {
				look(context, server, (-1.5 + i * 2) + " " + Y + " 1.6 0 35");
				context.getInput().pressKey(options -> options.keyUse);
				context.waitTicks(10);
				check(context.computeOnClient(c -> c.screen instanceof AbstractContainerScreen<?> s && s.getMenu() instanceof ProcessorMenu), "its screen opens");
				context.takeScreenshot("nextech-machines-7-screen-" + i);
				click(context, 30, 83); // off
				context.waitTicks(8);
				BlockPos at = i == 0 ? FURNACE : CRUSHER;
				check(!server.computeOnServer(s -> ((ProcessorBlockEntity) s.overworld().getBlockEntity(at)).isEnabled()), "switched off");
				context.takeScreenshot("nextech-machines-7-screen-" + i + "-off");
				click(context, 30, 83);
				context.waitTicks(5);
				context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
				context.waitTicks(5);
			}
			// the laptop back, charged a little, usable at once
			look(context, server, "2.5 " + Y + " 1.4 0 34");
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(10);
			check(server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getMainHandItem().has(NetworkContent.CARRIED_LAPTOP)), "a laptop of its own now");
			context.takeScreenshot("nextech-machines-8-taken");
			context.getInput().pressKey(options -> options.keyInventory);
			context.waitTicks(5);
			context.takeScreenshot("nextech-machines-9-items");
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(5);
			server.runCommand("time set midnight");
			look(context, server, "0.5 " + Y + " 0.4 0 25");
			context.takeScreenshot("nextech-machines-night");
		}
	}

	private static void click(ClientGameTestContext context, int x, int y) {
		double[] at = context.computeOnClient(c -> {
			double scale = c.getWindow().getGuiScale();
			return new double[] {((c.getWindow().getGuiScaledWidth() - 176) / 2 + x) * scale, ((c.getWindow().getGuiScaledHeight() - 186) / 2 + y) * scale};
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(2);
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
	}

	private static void look(ClientGameTestContext context, TestServerContext server, String where) {
		server.runCommand("tp @p " + where);
		context.waitTicks(12);
	}

	private static void check(boolean ok, String what) {
		if (!ok) {
			throw new AssertionError(what);
		}
	}
}
