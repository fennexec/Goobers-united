package dev.grimm.tides;

import dev.grimm.tides.client.menu.EquipmentScreen;
import dev.grimm.tides.client.vfx.VfxManager;
import dev.grimm.tides.content.TidesComponents;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.equipment.TidesEquipment;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.patron.TotemItem;
import dev.grimm.tides.patron.TotemStage;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;

import java.util.Arrays;
import java.util.Properties;

/**
 * A real client connected to a real dedicated server: the equipment key, the screen, attachment
 * synchronisation and the Totem above the head. Screenshots are written for a person to look at.
 */
@SuppressWarnings("UnstableApiUsage")
public class ClientGameTest implements FabricClientGameTest {

	@Override
	public void runTest(ClientGameTestContext context) {
		try (var server = context.worldBuilder().createServer(new Properties())) {
			joined(context, server);
		}
	}

	private static void joined(ClientGameTestContext context, TestDedicatedServerContext server) {
		try (var connection = server.connect()) {
			connection.waitForChunksRender();

			// Fate hands out a Totem shortly after the first join. Take it away again for the rest.
			context.waitFor(client -> !EquipmentService.equipment(client.player).totem().isEmpty(), 200);
			for (int i = 1; i <= 3; i++) {
				context.waitTicks(8);
				context.takeScreenshot("first-join-totem-" + i);
			}
			server.runOnServer(minecraft -> EquipmentService.set(minecraft.getPlayerList().getPlayers().getFirst(),
					TidesEquipment.EMPTY));

			// Upgrade through the items, as a player would.
			for (Item item : new Item[] {TidesContent.DRIFTER_TOTEM, TidesContent.SEED_OF_LIFE,
					TidesContent.DEMON_HEART}) {
				server.runOnServer(minecraft -> {
					var player = minecraft.getPlayerList().getPlayers().getFirst();
					player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
					item.use(player.level(), player, InteractionHand.MAIN_HAND);
				});
			}
			context.waitFor(client -> {
				ItemStack totem = EquipmentService.equipment(client.player).totem();
				return totem.getItem() == TidesContent.DRIFTER_TOTEM
						&& TotemItem.stageOf(totem) == TotemStage.ACTIVE;
			});

			context.runOnClient(client -> {
				client.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
				client.player.setXRot(0);
			});
			context.waitTicks(40);
			context.takeScreenshot("totem-above-head");
			context.waitTicks(15);
			context.takeScreenshot("totem-rotated");
			context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));

			// The key sends a request; the server opens the menu.
			context.getInput().pressKey(options -> key(options.keyMappings, "key.tides.equipment"));
			context.waitForScreen(EquipmentScreen.class);
			// Long enough for the join notifications to leave the screen.
			context.waitTicks(200);
			context.takeScreenshot("equipment-screen");
			context.setScreen(() -> null);
			context.waitTicks(5);

			// An ability key with no designed ability is refused by the server without side effects.
			context.getInput().pressKey(options -> key(options.keyMappings, "key.tides.utility"));
			context.waitTicks(10);
			context.takeScreenshot("ability-message");

			showMenu(context, server);
			showAvatar(context, server);
			showEffects(context, server);
			showShrine(context, server);
			showResonance(context, server);
			showClasses(context, server);
			showHudModes(context, server);
			showCocktail(context, server);
			showGoldenStrike(context, server);
			showGale(context, server);
			showCourse(context, server);
		}
	}

	/**
	 * Every patron's attack on a zombie, and its other sequences on the player, started by the
	 * operator command and photographed at several moments for a person to judge.
	 */
	private static void showEffects(ClientGameTestContext context, TestDedicatedServerContext server) {
		server.runCommand("time set midnight");
		server.runCommand("gamerule advance_time false");
		server.runCommand("effect give @a minecraft:night_vision infinite 0 true");
		server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 0 12");
		server.runCommand("execute at @p rotated 0 0 run summon minecraft:zombie ^-3 ^ ^4 {NoAI:1b,Silent:1b,PersistenceRequired:1b}");
		context.waitTicks(20);
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		context.waitTicks(10);
		// Every patron moment, photographed early, midway and late.
		String[][] moments = {
				{"arbiter", "utility", "active", "parry", "release", "strike", "equip", "ascend", "avatar"},
				{"bulwark", "utility", "active", "slam", "equip", "ascend", "avatar"},
				{"drifter", "utility", "active", "wind", "equip", "ascend", "avatar"},
				{"mirage", "utility", "active", "dodge", "strike", "equip", "ascend", "avatar"},
				{"marauder", "utility", "active", "equip", "ascend", "avatar"},
				{"farsight", "utility", "active", "equip", "ascend", "avatar"},
				{"hermit", "utility", "active", "equip", "ascend", "avatar"},
				{"wraith", "utility", "active", "equip", "ascend", "avatar"}};
		for (String[] patron : moments) {
			for (int i = 1; i < patron.length; i++) {
				int[] waits = patron[i].equals("avatar") ? new int[] {24, 22, 22}
						: patron[i].matches("parry|strike|active|slam|dodge") ? new int[] {3, 4, 6} : new int[] {8, 8, 9};
				play(context, server, patron[0] + "/" + patron[i], "@s", waits, patron[0] + "-" + patron[i]);
			}
		}
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
		context.waitTicks(10);
		for (String effect : new String[] {"common/degrade", "common/soul_rises", "common/witness",
				"common/domain_established", "common/charged", "common/mending"}) {
			play(context, server, effect, "@s", new int[] {14, 16}, effect.replace('/', '-'));
		}
		context.runOnClient(client -> {
			client.options.setCameraType(CameraType.FIRST_PERSON);
		});
	}

	/** The shrine empty, charging with its Totem, and established, plus the ability HUD beside it. */
	private static void showShrine(ClientGameTestContext context, TestDedicatedServerContext server) {
		server.runCommand("kill @e[type=zombie]");
		server.runCommand("time set noon");
		server.runCommand("execute as @p at @s run tp @s ~ ~ ~ 0 -5");
		server.runOnServer(minecraft -> {
			var player = minecraft.getPlayerList().getPlayers().getFirst();
			var base = player.blockPosition().south(4);
			player.level().setBlockAndUpdate(base.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
			for (int part = 0; part < 3; part++) {
				player.level().setBlockAndUpdate(base.above(part), dev.grimm.tides.content.TidesBlocks.TOTEM_SHRINE
						.defaultBlockState().setValue(dev.grimm.tides.block.ShrineBlock.PART, part));
			}
		});
		context.waitTicks(30);
		context.takeScreenshot("shrine-empty");
		server.runOnServer(minecraft -> {
			var player = minecraft.getPlayerList().getPlayers().getFirst();
			ItemStack totem = new ItemStack(TidesContent.ARBITER_TOTEM);
			totem.set(TidesComponents.TOTEM_STAGE, TotemStage.ACTIVE);
			dev.grimm.tides.domain.DomainService.place(player, player.blockPosition().south(4),
					dev.grimm.tides.block.ShrineBlock.STRUCTURE_ID, totem);
		});
		context.waitTicks(40);
		context.takeScreenshot("shrine-charging");
		server.runOnServer(minecraft -> {
			for (int i = 0; i < dev.grimm.tides.domain.DomainService.chargeTicks(); i++) {
				dev.grimm.tides.domain.DomainService.tick(minecraft);
			}
		});
		context.waitTicks(60);
		context.takeScreenshot("shrine-established");
	}

	/** The Resonance bar half full and full, wounds, and the Primed mark. */
	private static void showResonance(ClientGameTestContext context, TestDedicatedServerContext server) {
		server.runOnServer(minecraft -> {
			var player = minecraft.getPlayerList().getPlayers().getFirst();
			ItemStack totem = new ItemStack(TidesContent.DRIFTER_TOTEM);
			totem.set(TidesComponents.TOTEM_STAGE, TotemStage.ACTIVE);
			EquipmentService.set(player, new TidesEquipment(totem, ItemStack.EMPTY, java.util.Map.of()));
			player.setAttached(dev.grimm.tides.equipment.TidesAttachments.RESONANCE, 55);
			dev.grimm.tides.patron.Wounds.set(player, 2);
		});
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		context.waitTicks(20);
		context.takeScreenshot("hud-resonance-partial");
		server.runOnServer(minecraft -> {
			var player = minecraft.getPlayerList().getPlayers().getFirst();
			player.setAttached(dev.grimm.tides.equipment.TidesAttachments.RESONANCE, 100);
			dev.grimm.tides.ability.AbilityService.activate(player, dev.grimm.tides.patron.AbilitySlot.UTILITY);
		});
		context.waitTicks(6);
		context.takeScreenshot("hud-resonance-charged-primed");
		server.runOnServer(minecraft -> dev.grimm.tides.patron.Wounds.set(minecraft.getPlayerList().getPlayers().getFirst(), 0));
	}

	/** The Nightfarer classes' HUD: skill on cooldown, ultimate half and fully charged. */
	private static void showClasses(ClientGameTestContext context, TestDedicatedServerContext server) {
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		for (var entry : java.util.List.of(TidesContent.ARBITER_TOTEM, TidesContent.BULWARK_TOTEM,
				TidesContent.DRIFTER_TOTEM, TidesContent.MIRAGE_TOTEM, TidesContent.MARAUDER_TOTEM,
				TidesContent.FARSIGHT_TOTEM, TidesContent.HERMIT_TOTEM, TidesContent.WRAITH_TOTEM)) {
			String name = entry.patron().id().getPath();
			server.runOnServer(minecraft -> {
				var player = minecraft.getPlayerList().getPlayers().getFirst();
				ItemStack totem = new ItemStack(entry);
				totem.set(TidesComponents.TOTEM_STAGE, TotemStage.UTILITY);
				EquipmentService.set(player, new TidesEquipment(totem, ItemStack.EMPTY, java.util.Map.of()));
				player.setAttached(dev.grimm.tides.equipment.TidesAttachments.RESONANCE, 60);
				dev.grimm.tides.patron.Wounds.set(player, 0);
				var skill = ((dev.grimm.tides.patron.TotemItem) entry).ability(dev.grimm.tides.patron.AbilitySlot.UTILITY);
				if (skill != null) {
					dev.grimm.tides.ability.AbilityService.startCooldown(player, skill.id(), 20 * 9);
				}
			});
			context.waitTicks(20);
			context.takeScreenshot("hud-class-" + name + "-charging");
			server.runOnServer(minecraft -> minecraft.getPlayerList().getPlayers().getFirst()
					.setAttached(dev.grimm.tides.equipment.TidesAttachments.RESONANCE, 100));
			context.waitTicks(8);
			context.takeScreenshot("hud-class-" + name + "-ready");
		}
	}

	/** The four ways the ability display can look, for a Hermit holding two residues. */
	private static void showHudModes(ClientGameTestContext context, TestDedicatedServerContext server) {
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		server.runOnServer(minecraft -> {
			var player = minecraft.getPlayerList().getPlayers().getFirst();
			ItemStack totem = new ItemStack(TidesContent.HERMIT_TOTEM);
			totem.set(TidesComponents.TOTEM_STAGE, TotemStage.UTILITY);
			EquipmentService.set(player, new TidesEquipment(totem, ItemStack.EMPTY, java.util.Map.of()));
			player.setAttached(dev.grimm.tides.equipment.TidesAttachments.RESONANCE, 70);
			player.setAttached(dev.grimm.tides.ability.AbilityState.RESIDUES, 2);
		});
		context.waitTicks(15);
		context.takeScreenshot("hud-mode-1-crosshair");
		context.runOnClient(client -> dev.grimm.tides.client.ability.AbilityHud.toggleChargePlace());
		context.waitTicks(4);
		context.takeScreenshot("hud-mode-2-slot");
		context.runOnClient(client -> {
			dev.grimm.tides.client.ability.AbilityHud.toggleChargePlace();
			dev.grimm.tides.client.ability.AbilityHud.toggleChargesOnly();
		});
		context.waitTicks(4);
		context.takeScreenshot("hud-mode-3-charges-only");
		context.runOnClient(client -> {
			dev.grimm.tides.client.ability.AbilityHud.toggleChargesOnly();
			dev.grimm.tides.client.ability.AbilityHud.toggleHidden();
		});
		context.waitTicks(4);
		context.takeScreenshot("hud-mode-4-hidden");
		context.runOnClient(client -> dev.grimm.tides.client.ability.AbilityHud.toggleHidden());
		server.runOnServer(minecraft -> minecraft.getPlayerList().getPlayers().getFirst()
				.setAttached(dev.grimm.tides.ability.AbilityState.RESIDUES, 0));
	}

	/** The Hermit's Cocktail, cast at a creature some way off: the ring should appear there. */
	private static void showCocktail(ClientGameTestContext context, TestDedicatedServerContext server) {
		server.runCommand("kill @e[type=!player]");
		server.runCommand("tp @p 100 -60 300 0 8");
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		context.waitTicks(20);
		server.runOnServer(minecraft -> {
			var player = minecraft.getPlayerList().getPlayers().getFirst();
			ItemStack totem = new ItemStack(TidesContent.HERMIT_TOTEM);
			EquipmentService.set(player, new TidesEquipment(totem, ItemStack.EMPTY, java.util.Map.of()));
			player.setAttached(dev.grimm.tides.equipment.TidesAttachments.COOLDOWNS, java.util.Map.of());
			var level = player.level();
			var zombie = net.minecraft.world.entity.EntityTypes.ZOMBIE.create(level,
					net.minecraft.world.entity.EntitySpawnReason.COMMAND);
			zombie.setNoAi(true);
			zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(net.minecraft.world.item.Items.STONE_BUTTON));
			zombie.snapTo(100.5, player.getY(), 308.5, 180, 0);
			level.addFreshEntity(zombie);
			player.setAttached(dev.grimm.tides.ability.AbilityState.RESIDUES, 3);
			dev.grimm.tides.ability.AbilityService.activate(player, dev.grimm.tides.patron.AbilitySlot.UTILITY);
		});
		context.waitTicks(6);
		context.takeScreenshot("hermit-cocktail-ring");
		server.runCommand("kill @e[type=!player]");
	}

	/** The Arbiter's strike with all five charges, drawn in gold. */
	private static void showGoldenStrike(ClientGameTestContext context, TestDedicatedServerContext server) {
		server.runCommand("kill @e[type=!player]");
		server.runCommand("tp @p 100 -60 300 0 20");
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		context.waitTicks(20);
		server.runOnServer(minecraft -> {
			var player = minecraft.getPlayerList().getPlayers().getFirst();
			ItemStack totem = new ItemStack(TidesContent.ARBITER_TOTEM);
			EquipmentService.set(player, new TidesEquipment(totem, ItemStack.EMPTY, java.util.Map.of()));
			var level = player.level();
			var zombie = net.minecraft.world.entity.EntityTypes.ZOMBIE.create(level,
					net.minecraft.world.entity.EntitySpawnReason.COMMAND);
			zombie.setNoAi(true);
			zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(net.minecraft.world.item.Items.STONE_BUTTON));
			zombie.snapTo(100.5, player.getY(), 302.5, 0, 0);
			level.addFreshEntity(zombie);
			player.setAttached(dev.grimm.tides.ability.AbilityState.PARRIES,
					dev.grimm.tides.config.TidesConfig.get().classes.parryMax);
			zombie.hurtServer(level, level.damageSources().playerAttack(player), 2);
		});
		context.waitTicks(2);
		context.takeScreenshot("arbiter-golden-strike");
		server.runCommand("kill @e[type=!player]");
	}

	/** Bulwark's gale, seen from a little way back: the sphere around the Bulwark. */
	private static void showGale(ClientGameTestContext context, TestDedicatedServerContext server) {
		server.runCommand("kill @e[type=!player]");
		server.runCommand("tp @p 100 -60 296 0 14");
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		context.waitTicks(20);
		server.runOnServer(minecraft -> {
			var player = minecraft.getPlayerList().getPlayers().getFirst();
			ItemStack totem = new ItemStack(TidesContent.BULWARK_TOTEM);
			EquipmentService.set(player, new TidesEquipment(totem, ItemStack.EMPTY, java.util.Map.of()));
			player.setAttached(dev.grimm.tides.equipment.TidesAttachments.COOLDOWNS, java.util.Map.of());
			var level = player.level();
			for (int i = 0; i < 4; i++) {
				var zombie = net.minecraft.world.entity.EntityTypes.ZOMBIE.create(level,
						net.minecraft.world.entity.EntitySpawnReason.COMMAND);
				zombie.setNoAi(true);
				zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(net.minecraft.world.item.Items.STONE_BUTTON));
				zombie.snapTo(100.5 + (i % 2) * 4 - 2, player.getY(), 296.5 + (i / 2) * 3 - 0.5, 0, 0);
				level.addFreshEntity(zombie);
			}
			dev.grimm.tides.ability.AbilityService.activate(player, dev.grimm.tides.patron.AbilitySlot.UTILITY);
		});
		context.waitTicks(14);
		context.takeScreenshot("bulwark-gale-a");
		context.waitTicks(20);
		context.takeScreenshot("bulwark-gale-b");
		server.runCommand("kill @e[type=!player]");
	}

	/** The hand-testing course: built where the player stands, then every station photographed. */
	private static void showCourse(ClientGameTestContext context, TestDedicatedServerContext server) {
		server.runCommand("kill @e[type=!player]");
		server.runCommand("time set noon");
		server.runCommand("gamerule advance_time false");
		server.runCommand("tp @p 100 -60 100");
		context.waitTicks(40);
		server.runCommand("execute as @p run totem course");
		context.waitTicks(40);
		for (int station = 0; station < 12; station++) {
			int x = 100 + station * 13 + 6;
			// The signs, from the road.
			server.runCommand("tp @p " + x + " -60 98 0 12");
			context.waitTicks(25);
			context.takeScreenshot("course-" + (station < 9 ? "0" : "") + (station + 1) + "-signs");
			// The station behind them, from above and behind.
			server.runCommand("gamemode spectator @p");
			server.runCommand("tp @p " + (x - 1) + " -52 122 180 36");
			context.waitTicks(25);
			context.takeScreenshot("course-" + (station < 9 ? "0" : "") + (station + 1) + "-area");
			server.runCommand("gamemode survival @p");
		}
		server.runCommand("tp @p 100 -60 100");
	}

	private static void play(ClientGameTestContext context, TestDedicatedServerContext server, String effect,
			String target, int[] waits, String name) {
		server.runCommand("execute as @p at @s run tidesfx play tides:" + effect + " " + target);
		context.waitFor(client -> VfxManager.active() >= 1);
		for (int i = 0; i < waits.length; i++) {
			context.waitTicks(waits[i]);
			context.takeScreenshot(name + "-" + (i + 1));
		}
		// Every effect removes itself, leaving nothing behind.
		context.waitFor(client -> VfxManager.active() == 0, 200);
	}

	/** The Totem menu for every patron and stage, updating live while it is open. */
	private static void showMenu(ClientGameTestContext context, TestDedicatedServerContext server) {
		server.runOnServer(minecraft -> {
			var player = minecraft.getPlayerList().getPlayers().getFirst();
			EquipmentService.set(player, TidesEquipment.EMPTY);
			player.getInventory().clearContent();
			player.getInventory().setItem(0, new ItemStack(TidesContent.STOLEN_HEART, 3));
			player.getInventory().setItem(1, new ItemStack(TidesContent.SEED_OF_LIFE));
			player.closeContainer();
			EquipmentMenu.open(player);
		});
		context.waitForScreen(EquipmentScreen.class);
		context.waitTicks(30);
		context.takeScreenshot("menu-0-empty");
		Item[] totems = {TidesContent.ARBITER_TOTEM, TidesContent.BULWARK_TOTEM, TidesContent.DRIFTER_TOTEM,
				TidesContent.MIRAGE_TOTEM, TidesContent.MARAUDER_TOTEM, TidesContent.FARSIGHT_TOTEM,
				TidesContent.HERMIT_TOTEM, TidesContent.WRAITH_TOTEM};
		for (Item item : totems) {
			String patron = ((TotemItem) item).patron().id().getPath();
			for (int stage = 1; stage <= 4; stage++) {
				int wanted = stage;
				server.runOnServer(minecraft -> {
					var player = minecraft.getPlayerList().getPlayers().getFirst();
					ItemStack totem = new ItemStack(item);
					totem.set(TidesComponents.TOTEM_STAGE, TotemStage.values()[Math.min(wanted, 3) - 1]);
					EquipmentService.set(player, new TidesEquipment(totem,
							wanted == 4 ? new ItemStack(TidesContent.SOUL_OF_THE_END) : ItemStack.EMPTY,
							java.util.Map.of()));
				});
				context.waitTicks(30);
				context.takeScreenshot("menu-" + patron + "-" + stage);
			}
		}
		// Hovering an empty socket and a stage mark explains them.
		server.runOnServer(minecraft -> EquipmentService.set(minecraft.getPlayerList().getPlayers().getFirst(),
				TidesEquipment.EMPTY));
		context.waitTicks(20);
		hover(context, EquipmentMenu.UPGRADE_X + 8, EquipmentMenu.UPGRADE_Y + 8);
		context.takeScreenshot("menu-tooltip-socket");
		hover(context, EquipmentMenu.TOTEM_X + 8 + 51, 119);
		context.takeScreenshot("menu-tooltip-stage");
		// Every stage explains itself, over its socket: here locked, then awakened.
		for (TotemStage stage : new TotemStage[] {TotemStage.PASSIVE, TotemStage.ACTIVE}) {
			for (Item item : totems) {
				server.runOnServer(minecraft -> {
					ItemStack totem = new ItemStack(item);
					totem.set(TidesComponents.TOTEM_STAGE, stage);
					EquipmentService.set(minecraft.getPlayerList().getPlayers().getFirst(),
							new TidesEquipment(totem, ItemStack.EMPTY, java.util.Map.of()));
				});
				context.waitTicks(10);
				String patron = ((TotemItem) item).patron().id().getPath();
				int[][] sockets = {{EquipmentMenu.TOTEM_X, EquipmentMenu.TOTEM_Y},
						{EquipmentMenu.UPGRADE_X, EquipmentMenu.UPGRADE_Y},
						{EquipmentMenu.UPGRADE_X, EquipmentMenu.UPGRADE_Y + EquipmentMenu.UPGRADE_SPACING},
						{EquipmentMenu.SOUL_X, EquipmentMenu.SOUL_Y}};
				for (int i = 0; i < sockets.length; i++) {
					hover(context, sockets[i][0] + 8, sockets[i][1] + 8);
					context.takeScreenshot("guide-" + patron + "-" + (i + 1) + "-" + stage.ordinal());
				}
			}
		}
		context.setScreen(() -> null);
		// Leave an Active Totem behind for the Avatar step, once the menu step's effects are over.
		server.runOnServer(minecraft -> {
			ItemStack totem = new ItemStack(TidesContent.DRIFTER_TOTEM);
			totem.set(TidesComponents.TOTEM_STAGE, TotemStage.ACTIVE);
			EquipmentService.set(minecraft.getPlayerList().getPlayers().getFirst(),
					new TidesEquipment(totem, ItemStack.EMPTY, java.util.Map.of()));
		});
		context.waitFor(client -> VfxManager.active() == 0, 400);
	}

	/** Move the cursor to a point of the open menu. */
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

	/** The real Avatar state: the transformation plays and the aura lasts until the Soul is removed. */
	private static void showAvatar(ClientGameTestContext context, TestDedicatedServerContext server) {
		server.runOnServer(minecraft -> {
			var player = minecraft.getPlayerList().getPlayers().getFirst();
			player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(TidesContent.SOUL_OF_THE_END));
			TidesContent.SOUL_OF_THE_END.use(player.level(), player, InteractionHand.MAIN_HAND);
		});
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
		context.waitTicks(45);
		context.takeScreenshot("real-avatar-transform");
		// Long after the transformation has ended nothing surrounds the player; only the Totem glows.
		context.waitTicks(140);
		context.takeScreenshot("real-avatar-glow-1");
		context.waitTicks(17);
		context.takeScreenshot("real-avatar-glow-2");
		if (context.computeOnClient(client -> VfxManager.active()) != 0) {
			throw new AssertionError("Effects linger around an Avatar");
		}
		server.runOnServer(minecraft -> {
			var player = minecraft.getPlayerList().getPlayers().getFirst();
			EquipmentService.set(player, EquipmentService.equipment(player).withSoul(ItemStack.EMPTY));
		});
		context.waitTicks(30);
		context.takeScreenshot("real-avatar-removed");
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
	}

	private static KeyMapping key(KeyMapping[] mappings, String name) {
		return Arrays.stream(mappings).filter(mapping -> mapping.getName().equals(name)).findFirst().orElseThrow();
	}
}
