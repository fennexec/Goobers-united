package dev.nextech.gametest;

import dev.nextech.client.LaptopScreen;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.laptop.AppView;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.core.BlockPos;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The battery-bank pages on a real laptop screen (docs/BATTERY_BANKS.md §9, phase 6): a bank rule made and the
 * whole bank set with real clicks, checked on the server; screenshots of the pages.
 */
public final class BankLaptopClientTest implements FabricClientGameTest {
	private static final int Y = -60;
	private static final BlockPos LAPTOP = new BlockPos(1, Y, 0);
	private static final List<BlockPos> BANK = List.of(new BlockPos(3, Y, 0), new BlockPos(4, Y, 0), new BlockPos(5, Y, 0), new BlockPos(3, Y + 1, 0));

	private static void check(boolean ok, String message) {
		if (!ok) {
			throw new AssertionError(message);
		}
	}

	@Override
	public void runTest(ClientGameTestContext ctx) {
		if (System.getProperty("nextech.mp.role") != null || System.getenv("NEXTECH_CLIENT_ONLY") != null) {
			return;
		}
		try (TestSingleplayerContext world = ctx.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("gamerule doDaylightCycle false");
			server.runCommand("setblock 2 " + Y + " 0 nextech:generator");
			server.runOnServer(s -> {
				UUID me = s.getPlayerList().getPlayers().getFirst().getUUID();
				s.overworld().setBlockAndUpdate(LAPTOP, NetworkContent.LAPTOP.defaultBlockState());
				((DeviceHostBlockEntity) s.overworld().getBlockEntity(LAPTOP)).setPendingOwner(me);
				for (BlockPos p : BANK) {
					s.overworld().setBlockAndUpdate(p, EnergyContent.BATTERY.defaultBlockState());
					((DeviceHostBlockEntity) s.overworld().getBlockEntity(p)).setPendingOwner(me);
				}
			});
			ctx.waitTicks(10);
			server.runCommand("nextech energy fuel 2 " + Y + " 0 2560000");
			server.runCommand("clear @p");
			server.runCommand("tp @p 1.5 " + Y + " 2.5 180 37.5");
			ctx.waitTicks(60); // the laptop's own battery charges from the generator beside it
			ctx.getInput().pressKey(o -> o.keyUse);
			boolean open = until(ctx, mc -> mc.screen instanceof LaptopScreen);
			if (!open) {
				ctx.takeScreenshot("nextech-bank-not-open");
			}
			check(open, "the laptop does not open; looking at " + ctx.computeOnClient(mc -> String.valueOf(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult h
					? h.getBlockPos() + " " + mc.level.getBlockState(h.getBlockPos()) : mc.hitResult)));
			ctx.waitTicks(20);

			launch(ctx, "Energy");
			click(ctx, "List");
			check(until(ctx, mc -> text(mc).contains("Battery bank ")), "Energy list: " + now(ctx));
			ctx.takeScreenshot("nextech-bank-energy-list");
			click(ctx, "Info"); // the bank's row is the first with a button, or the generator's: both are fine to look at
			ctx.takeScreenshot("nextech-bank-energy-page");

			launch(ctx, "Devices");
			check(until(ctx, mc -> text(mc).contains("bank of 4")), "Devices list: " + now(ctx));
			ctx.takeScreenshot("nextech-bank-devices");
			press(ctx, l -> l.spans().stream().anyMatch(x -> x.text().contains("bank of 4")), "Open");
			check(until(ctx, mc -> text(mc).contains("Set whole bank: normal")), "the battery's page: " + now(ctx));
			ctx.takeScreenshot("nextech-bank-device-page");
			press(ctx, l -> l.spans().getFirst().text().startsWith("Set whole bank"), "Charge");
			check(until(ctx, mc -> text(mc).contains("Set whole bank: charge only")), "after the click: " + now(ctx));
			check(server.computeOnServer(s -> BANK.stream().allMatch(p -> ((BatteryBlockEntity) s.overworld().getBlockEntity(p)).mode() == StorageMode.INPUT_ONLY)),
					"the server did not set every cell");
			ctx.takeScreenshot("nextech-bank-device-set");

			launch(ctx, "Automate");
			click(ctx, "New");
			for (String kind : List.of("Pulse ▸", "Switch ▸", "Gen ▸", "Battery ▸", "Redstone ▸", "Message ▸", "Breaker ▸")) {
				if (ctx.computeOnClient(mc -> text(mc).contains("\nPick "))) {
					click(ctx, "Cancel"); // the new action works on other devices: its list is open
				}
				click(ctx, kind);
			}
			if (ctx.computeOnClient(mc -> text(mc).contains("\nPick "))) {
				check(ctx.computeOnClient(mc -> text(mc).contains("Pick a cell of the battery bank")), "the bank list: " + now(ctx));
				ctx.takeScreenshot("nextech-bank-rule-pick");
				click(ctx, "Use");
			}
			click(ctx, "Off");
			check(until(ctx, mc -> text(mc).contains("(bank of 4, now charge only)") && text(mc).contains("Set whole bank to")), "the edit page: " + now(ctx));
			ctx.takeScreenshot("nextech-bank-rule-edit");
			click(ctx, "Save");
			check(until(ctx, mc -> text(mc).contains("set whole bank off")), "the list: " + now(ctx));
			ctx.takeScreenshot("nextech-bank-rule-list");
			check(server.computeOnServer(s -> Automations.get().orElseThrow().of(s.getPlayerList().getPlayers().getFirst().getUUID()).getFirst().act()
					.equals(Automation.Action.bank(StorageMode.DISABLED))), "the server did not store the bank rule");
			check(server.computeOnServer(s -> NexTechRuntime.energy().orElseThrow().verify().isEmpty()), "energy invariants");
		}
	}

	private static boolean until(ClientGameTestContext ctx, Predicate<Minecraft> condition) {
		for (int i = 0; i < 100; i++) {
			if (ctx.computeOnClient(condition::test)) {
				return true;
			}
			ctx.waitTicks(1);
		}
		return false;
	}

	private static String text(Minecraft mc) {
		if (!(mc.screen instanceof LaptopScreen l) || l.appView() == null) {
			return "";
		}
		StringBuilder out = new StringBuilder(l.appView().title()).append('\n');
		for (AppView.Line line : l.appView().lines()) {
			line.spans().forEach(s -> out.append(s.text()));
			out.append('\n');
		}
		return out.toString();
	}

	private static String now(ClientGameTestContext ctx) {
		return ctx.computeOnClient(BankLaptopClientTest::text);
	}

	private static void at(ClientGameTestContext ctx, double[] p, String what) {
		check(p != null, what + " is not on the screen: " + now(ctx));
		ctx.getInput().setCursorPos(p[0], p[1]);
		ctx.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		ctx.waitTicks(10);
	}

	private static double[] centre(Minecraft mc, net.minecraft.client.gui.components.AbstractWidget b) {
		double scale = mc.getWindow().getGuiScale();
		return new double[] {(b.getX() + b.getWidth() / 2.0) * scale, (b.getY() + b.getHeight() / 2.0) * scale};
	}

	private static void launch(ClientGameTestContext ctx, String app) {
		for (String[] step : new String[][] {{"start", "Apps"}, {"launcher", app}}) {
			at(ctx, ctx.computeOnClient(mc -> ((LaptopScreen) mc.screen).shellButton(step[0], step[1]).map(b -> centre(mc, b)).orElse(null)), step[1]);
		}
	}

	/** Clicks the first visible button with a label. */
	private static void click(ClientGameTestContext ctx, String label) {
		click(ctx, label, 0);
	}

	private static void click(ClientGameTestContext ctx, String label, int skip) {
		at(ctx, ctx.computeOnClient(mc -> {
			int seen = 0;
			for (GuiEventListener c : mc.screen.children()) {
				if (c instanceof Button b && b.visible && b.getMessage().getString().equals(label) && !LaptopScreen.isShellWidget(c) && seen++ == skip) {
					return centre(mc, b);
				}
			}
			return null;
		}), "button " + label);
	}

	/** Clicks the button with a label on the first line that matches, counting equal labels on the lines before it. */
	private static void press(ClientGameTestContext ctx, Predicate<AppView.Line> line, String label) {
		int before = ctx.computeOnClient(mc -> {
			int n = 0;
			for (AppView.Line l : ((LaptopScreen) mc.screen).appView().lines()) {
				if (line.test(l)) {
					return n;
				}
				n += (int) l.buttons().stream().filter(b -> b.label().equals(label)).count();
			}
			return 0;
		});
		click(ctx, label, before);
	}
}
