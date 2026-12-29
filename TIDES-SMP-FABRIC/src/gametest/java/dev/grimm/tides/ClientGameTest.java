package dev.grimm.tides;

import dev.grimm.tides.ability.LoadoutService;
import dev.grimm.tides.client.menu.EquipmentScreen;
import dev.grimm.tides.client.vfx.VfxManager;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.patron.AbilitySlot;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;

import java.util.Arrays;
import java.util.Properties;

/**
 * A real client connected to a real dedicated server: the abilities key, the screen, the synchronised
 * loadout, the HUD and one ability of each patron with its particles. Screenshots are written for a
 * person to look at.
 */
@SuppressWarnings("UnstableApiUsage")
public class ClientGameTest implements FabricClientGameTest {

	private static final String[] PATRONS = {"arbiter", "bulwark", "drifter", "mirage", "marauder", "farsight", "hermit",
			"wraith"};

	@Override
	public void runTest(ClientGameTestContext context) {
		try (var server = context.worldBuilder().createServer(new Properties())) {
			joined(context, server);
		}
	}

	private static void joined(ClientGameTestContext context, TestDedicatedServerContext server) {
		try (var connection = server.connect()) {
			connection.getClientWorld().waitForChunksRender();
			server.runCommand("gamemode survival @a");
			server.runCommand("time set midnight");
			server.runCommand("gamerule doDaylightCycle false");
			server.runCommand("effect give @a minecraft:night_vision infinite 0 true");

			// Nothing is learned at first: the HUD and the menu are empty, and an ability key does nothing.
			context.waitTicks(20);
			context.takeScreenshot("nothing-learned");
			context.getInput().pressKey(options -> key(options.keyMappings, "key.tides.utility"));
			context.waitTicks(10);
			if (context.computeOnClient(client -> LoadoutService.equipped(client.player, AbilitySlot.UTILITY)) != null) {
				throw new AssertionError("An ability is chosen before anything was learned");
			}

			// Learning and choosing a whole patron reaches the client through attachment synchronisation.
			server.runCommand("tides class @p bulwark");
			context.waitFor(client -> LoadoutService.equipped(client.player, AbilitySlot.ACTIVE) != null, 200);
			context.waitTicks(10);
			context.takeScreenshot("hud-bulwark");

			server.runCommand("give @p tides:attuned_soul");
			// The key sends a request; the server opens the menu.
			context.getInput().pressKey(options -> key(options.keyMappings, "key.tides.equipment"));
			context.waitForScreen(EquipmentScreen.class);
			context.waitTicks(30);
			context.takeScreenshot("menu-bulwark");
			hover(context, EquipmentMenu.LOADOUT_X + 4, EquipmentMenu.LOADOUT_Y + 4);
			context.takeScreenshot("menu-hover-chosen");
			// An item in the inventory below shows its own tooltip.
			hover(context, EquipmentMenu.INVENTORY_X + 8, EquipmentMenu.INVENTORY_Y + 58 + 8);
			context.takeScreenshot("menu-hover-item");
			context.setScreen(() -> null);
			context.waitTicks(5);

			server.runCommand("execute at @p rotated 0 0 run summon minecraft:zombie ^-3 ^ ^4 {NoAI:1b,Silent:1b,PersistenceRequired:1b}");
			context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
			for (String patron : PATRONS) {
				server.runCommand("tides forget @p all");
				server.runCommand("tides class @p " + patron);
				context.waitFor(client -> LoadoutService.equipped(client.player, AbilitySlot.PASSIVE) != null
						&& LoadoutService.equipped(client.player, AbilitySlot.PASSIVE).patron().id().getPath().equals(patron), 200);
				for (String slot : new String[] {"key.tides.utility", "key.tides.active"}) {
					server.runCommand("tides cooldown @p");
					server.runCommand("tides resonance fill @p");
					context.getInput().pressKey(options -> key(options.keyMappings, slot));
					for (int shot = 1; shot <= 3; shot++) {
						context.waitTicks(shot == 1 ? 6 : 10);
						context.takeScreenshot(patron + "-" + slot.substring("key.tides.".length()) + "-" + shot);
					}
					context.waitTicks(30);
				}
			}
			context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
			context.waitTicks(120);
			// A heavy blow shakes the camera, not the player (checked on the camera, so the mixin is known to apply).
			float[] worst = {0};
			context.runOnClient(client -> dev.grimm.tides.client.vfx.CameraShake.kick(2.0F, client.player.position()));
			for (int tick = 0; tick < 8; tick++) {
				context.waitTick();
				float off = context.computeOnClient(client -> Math.abs(client.gameRenderer.getMainCamera().getYRot()
						- client.player.getViewYRot(1.0F)));
				worst[0] = Math.max(worst[0], off);
			}
			if (worst[0] < 0.05F) {
				throw new AssertionError("The camera did not shake: largest turn " + worst[0] + " degrees");
			}
			context.waitTicks(80);
			if (context.computeOnClient(client -> VfxManager.active()) != 0) {
				throw new AssertionError("Effects linger after the abilities have ended");
			}
		}
	}

	private static void hover(ClientGameTestContext context, int x, int y) {
		double[] window = context.computeOnClient(client -> {
			double scale = client.getWindow().getGuiScale();
			double left = (client.getWindow().getGuiScaledWidth() - EquipmentMenu.WIDTH) / 2;
			double top = (client.getWindow().getGuiScaledHeight() - EquipmentMenu.HEIGHT) / 2;
			return new double[] {(left + x) * scale, (top + y) * scale};
		});
		context.getInput().setCursorPos(window[0], window[1]);
		context.waitTicks(10);
	}

	private static KeyMapping key(KeyMapping[] mappings, String name) {
		return Arrays.stream(mappings).filter(mapping -> mapping.getName().equals(name)).findFirst().orElseThrow();
	}
}
