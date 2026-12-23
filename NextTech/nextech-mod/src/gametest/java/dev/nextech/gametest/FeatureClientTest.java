package dev.nextech.gametest;

import dev.nextech.client.LaptopScreen;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.core.BlockPos;
import org.lwjgl.glfw.GLFW;

/** How a device of another mod looks in the laptop: its Devices page and the automation editor. {@code NEXTECH_CLIENT_ONLY=features}. */
public final class FeatureClientTest implements FabricClientGameTest {
	private static final int Y = -60;

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getProperty("nextech.mp.role") != null
				|| System.getenv("NEXTECH_CLIENT_ONLY") != null && !"features".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) {
			return;
		}
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			TestServerContext server = world.getServer();
			server.runCommand("setblock 3 " + Y + " 0 nextech:laptop[facing=north]");
			server.runCommand("setblock 1 " + Y + " 0 nextech-gametest:smart_door");
			server.runCommand("tp @p 3.5 " + Y + " -1.5 0 33");
			server.runOnServer(s -> {
				for (int x : new int[] {1, 3}) {
					((DeviceHostBlockEntity) s.overworld().getBlockEntity(new BlockPos(x, Y, 0))).setPendingOwner(s.getPlayerList().getPlayers().getFirst().getUUID());
				}
			});
			context.waitTicks(60);
			server.runOnServer(s -> {
				LaptopBlockEntity l = (LaptopBlockEntity) s.overworld().getBlockEntity(new BlockPos(3, Y, 0));
				l.setCharge(LaptopBlockEntity.CAPACITY);
				if (!l.isOn() && !l.switchOn()) {
					throw new AssertionError("the laptop starts");
				}
			});
			world.getClientWorld().waitForChunksRender();
			context.waitTicks(20);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(10);
			launch(context, "Devices");
			context.takeScreenshot("nextech-features-1-list");
			click(context, last(context, "Open"));
			context.waitTicks(15);
			press(context, "Long");
			context.takeScreenshot("nextech-features-2-device");
			click(context, context.computeOnClient(c -> ((LaptopScreen) c.screen).shellButton("start", "Apps").orElseThrow()));
			click(context, context.computeOnClient(c -> ((LaptopScreen) c.screen).shellButton("launcher", "Automate").orElseThrow()));
			context.waitTicks(20);
			press(context, "New");
			press(context, "Cancel");
			press(context, "Device");
			press(context, "Use");
			context.takeScreenshot("nextech-features-3-trigger-state");
			for (String b : new String[] {"Pulse ▸", "Switch ▸", "Gen ▸", "Battery ▸", "Redstone ▸", "Message ▸", "Breaker ▸", "Bank ▸", "Machine ▸"}) {
				press(context, b);
				press(context, "Cancel");
			}
			press(context, "Pick");
			press(context, "Cancel");
			context.takeScreenshot("nextech-features-4-choose");
			click(context, last(context, "Pick"));
			context.waitTicks(20);
			press(context, "Use");
			context.takeScreenshot("nextech-features-5-action");
			press(context, "Condition");
			press(context, "Device");
			press(context, "Use");
			context.takeScreenshot("nextech-features-6-condition");
			press(context, "Done");
			press(context, "Next ▸");
			context.takeScreenshot("nextech-features-7-level");
			press(context, "Save");
			context.takeScreenshot("nextech-features-8-saved");
			click(context, context.computeOnClient(c -> ((LaptopScreen) c.screen).shellButton("start", "Apps").orElseThrow()));
			context.takeScreenshot("nextech-features-9-launcher");
			click(context, context.computeOnClient(c -> c.screen.children().stream().filter(x -> x instanceof AbstractWidget b
					&& b.getMessage().getString().equals("Show desktop")).map(x -> (AbstractWidget) x).findFirst().orElseThrow()));
			context.waitTicks(5);
			context.takeScreenshot("nextech-features-a-desktop");
			launch(context, "Doors");
			press(context, "Show");
			press(context, "Unlock");
			press(context, "Tell me");
			context.takeScreenshot("nextech-features-b-app");
			for (int i = 1; i <= 6; i++) {
				launch(context, "Long name " + i);
			}
			context.takeScreenshot("nextech-features-c-many-open");
			context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			context.waitTicks(5);
			context.runOnClient(c -> {
				net.minecraft.world.item.CreativeModeTab tab = net.minecraft.core.registries.BuiltInRegistries.CREATIVE_MODE_TAB.getValue(dev.nextech.mod.api.NexTechTab.KEY);
				tab.buildContents(new net.minecraft.world.item.CreativeModeTab.ItemDisplayParameters(c.player.connection.enabledFeatures(), false, c.level.registryAccess()));
				if (tab.getDisplayItems().stream().noneMatch(x -> x.is(TestFeatureContent.CELL)) || tab.getDisplayItems().size() < 20) {
					throw new AssertionError("the creative tab: " + tab.getDisplayItems());
				}
			});
			server.runOnServer(s -> {
				dev.nextech.mod.cable.CableService cables = dev.nextech.mod.NexTechRuntime.network().orElseThrow().cables().orElseThrow().service(s.overworld());
				for (int x = 0; x < 7; x++) {
					dev.nextech.core.network.cable.CableLayer layer = x < 3 ? dev.nextech.core.network.cable.CableLayer.ENERGY_COPPER
							: dev.nextech.mod.cable.CableTypes.layer(TestFeatureContent.THIN.id().toString());
					if (!cables.placeEnergy(new dev.nextech.core.network.cable.CablePos(x, Y - 1, 3), layer).done()) {
						throw new AssertionError("a cable at " + x);
					}
				}
				net.minecraft.world.item.ItemStack tool = new net.minecraft.world.item.ItemStack(dev.nextech.mod.content.NexTechContent.CABLE_TOOL);
				tool.set(dev.nextech.mod.content.NexTechContent.CABLE_LAYER, TestFeatureContent.THIN.id().toString());
				s.getPlayerList().getPlayers().getFirst().setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, tool);
			});
			server.runCommand("tp @p 3.5 " + (Y + 2) + " 8.5 180 40");
			context.waitTicks(30);
			context.takeScreenshot("nextech-features-d-cable");
		}
	}

	private static AbstractWidget last(ClientGameTestContext context, String label) {
		return context.computeOnClient(c -> c.screen.children().stream().filter(x -> x instanceof AbstractWidget b && b.visible && b.active
				&& !LaptopScreen.isShellWidget(b) && b.getMessage().getString().equals(label)).map(x -> (AbstractWidget) x).reduce((a, b) -> b)
				.orElseThrow(() -> new AssertionError("no button " + label)));
	}

	private static void press(ClientGameTestContext context, String label) {
		click(context, context.computeOnClient(c -> c.screen.children().stream().filter(x -> x instanceof AbstractWidget b && b.visible && b.active
				&& !LaptopScreen.isShellWidget(b) && b.getMessage().getString().equals(label)).map(x -> (AbstractWidget) x).findFirst()
				.orElseThrow(() -> new AssertionError("no button " + label + " among " + c.screen.children().stream().filter(x -> x instanceof AbstractWidget b
						&& !LaptopScreen.isShellWidget(b)).map(x -> ((AbstractWidget) x).getMessage().getString()).toList()))));
		context.waitTicks(15);
	}

	private static void launch(ClientGameTestContext context, String title) {
		click(context, context.computeOnClient(c -> ((LaptopScreen) c.screen).shellButton("start", "Apps").orElseThrow()));
		click(context, context.computeOnClient(c -> ((LaptopScreen) c.screen).shellButton("launcher", title).orElseThrow()));
		context.waitTicks(20);
	}

	private static void click(ClientGameTestContext context, AbstractWidget b) {
		double scale = context.computeOnClient(c -> (double) c.getWindow().getGuiScale());
		context.getInput().setCursorPos((b.getX() + b.getWidth() / 2.0) * scale, (b.getY() + b.getHeight() / 2.0) * scale);
		context.waitTick();
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
	}
}
