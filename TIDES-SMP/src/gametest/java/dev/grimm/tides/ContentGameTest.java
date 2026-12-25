package dev.grimm.tides;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.ally.AllyService;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.content.TidesRegistries;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.mythic.MythicLedger;
import dev.grimm.tides.mythic.Mythics;
import dev.grimm.tides.patron.AbilitySlot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ShulkerBoxSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import java.util.List;

/** Content added by another module, ally-aware abilities, Frames and Mythic storage rules. */
public class ContentGameTest {

	@GameTest
	public void addedContentWorksWithAbilitiesAndAllies(GameTestHelper context) {
		check(context, TidesRegistries.PATRONS.size() == 9, "Expected eight patrons plus the test patron");
		ServerPlayer caster = TestPlayers.join(context);
		ServerPlayer ally = TestPlayers.join(context);
		ServerPlayer other = TestPlayers.join(context);
		var zombie = context.spawn(EntityTypes.ZOMBIE, new BlockPos(1, 2, 1));
		AllyService allies = AllyService.get(context.getLevel().getServer());
		allies.sendRequest(caster.getUUID(), ally.getUUID());
		allies.acceptRequest(ally.getUUID(), caster.getUUID());

		ExpansionContent.UTILITY.calls.clear();
		check(context, AbilityService.activate(caster, AbilitySlot.UTILITY) == AbilityService.Result.NO_TOTEM,
				"Ability without a Totem");
		TestPlayers.use(caster, new ItemStack(ExpansionContent.testTotem));
		check(context, AbilityService.activate(caster, AbilitySlot.UTILITY) == AbilityService.Result.LOCKED,
				"Utility before the Seed");

		ExpansionContent.PASSIVE.calls.clear();
		AbilityService.tickPassive(caster);
		check(context, ExpansionContent.PASSIVE.calls.size() == 1, "Passive did not run");

		TestPlayers.use(caster, new ItemStack(TidesContent.SEED_OF_LIFE));
		check(context, AbilityService.activate(caster, AbilitySlot.ACTIVE) == AbilityService.Result.LOCKED,
				"Active before the Demon Heart");
		check(context, AbilityService.activate(caster, AbilitySlot.UTILITY) == AbilityService.Result.SUCCESS,
				"Utility failed");
		check(context, AbilityService.activate(caster, AbilitySlot.UTILITY) == AbilityService.Result.ON_COOLDOWN,
				"No cooldown");
		check(context, AbilityService.cooldownRemaining(caster, ExpansionContent.UTILITY.id()) == 100,
				"Wrong cooldown");

		var harmed = ExpansionContent.UTILITY.harmed;
		var helped = ExpansionContent.UTILITY.helped;
		check(context, harmed.contains(zombie) && harmed.contains(other), "Missed a hostile target");
		check(context, !harmed.contains(ally) && !harmed.contains(caster), "Harmed an ally or self");
		check(context, helped.contains(ally) && helped.contains(caster), "Did not help an ally");
		check(context, !helped.contains(other) && !helped.contains(zombie), "Helped a non-ally");

		TestPlayers.use(caster, new ItemStack(TidesContent.DEMON_HEART));
		TestPlayers.use(caster, new ItemStack(TidesContent.SOUL_OF_THE_END));
		ExpansionContent.ACTIVE.calls.clear();
		check(context, AbilityService.activate(caster, AbilitySlot.ACTIVE) == AbilityService.Result.SUCCESS,
				"Active failed");
		check(context, ExpansionContent.ACTIVE.calls.getFirst().avatar(), "Ability not told about Avatar");

		// Removing the Totem ends the passive.
		ExpansionContent.PASSIVE.lost.clear();
		AbilityService.tickPassive(caster);
		EquipmentService.setTotem(caster, new ItemStack(ExpansionContent.secondTotem));
		AbilityService.tickPassive(caster);
		check(context, ExpansionContent.PASSIVE.lost.contains(caster.getUUID()), "Passive not ended");
		check(context, AbilityService.activate(caster, AbilitySlot.UTILITY) != AbilityService.Result.SUCCESS,
				"A new Totem inherited another's stage");

		EquipmentService.setTotem(caster, new ItemStack(ExpansionContent.secondTotem));
		TestPlayers.use(caster, new ItemStack(TidesContent.SEED_OF_LIFE));
		check(context, AbilityService.activate(caster, AbilitySlot.UTILITY) == AbilityService.Result.NO_ABILITY,
				"A Totem without abilities ran one");

		zombie.discard();
		allies.removeAlly(caster.getUUID(), ally.getUUID());
		TestPlayers.remove(context, caster, ally, other);
		context.succeed();
	}

	@GameTest
	public void frameSlotsHoldOnlyFrames(GameTestHelper context) {
		ServerPlayer player = TestPlayers.join(context);
		EquipmentMenu.open(player);
		var menu = player.containerMenu;
		// Slots: Totem, Soul, two progression slots, then the test Frame slot.
		for (var item : new net.minecraft.world.item.Item[] {Items.DIAMOND, Items.HEART_OF_THE_SEA,
				TidesContent.SOUL_OF_THE_END}) {
			menu.setCarried(new ItemStack(item));
			menu.clicked(4, 0, ContainerInput.PICKUP, player);
			check(context, EquipmentService.equipment(player).frame(ExpansionContent.FRAME).isEmpty(),
					"A Frame slot took " + item);
		}
		menu.setCarried(new ItemStack(ExpansionContent.testFrame));
		menu.clicked(4, 0, ContainerInput.PICKUP, player);
		check(context, EquipmentService.equipment(player).frame(ExpansionContent.FRAME).getItem()
				== ExpansionContent.testFrame, "The Frame slot did not take a Frame");
		menu.setCarried(ItemStack.EMPTY);
		menu.clicked(4, 0, ContainerInput.QUICK_MOVE, player);
		check(context, EquipmentService.equipment(player).frames().isEmpty(), "Could not empty the Frame slot");
		player.closeContainer();

		ItemStack frame = new ItemStack(ExpansionContent.testFrame);
		check(context, Mythics.isMythic(frame) && !BundleContents.canItemBeInBundle(frame),
				"A Frame is not treated as a Mythic");

		var server = context.getLevel().getServer();
		MythicLedger ledger = server.getDataStorage().computeIfAbsent(MythicLedger.TYPE);
		var first = MythicLedger.claim(server, ExpansionContent.testFrame);
		var second = MythicLedger.claim(server, ExpansionContent.testFrame);
		// The test world is kept between runs, so the first claim may be from an earlier one.
		check(context, second.isEmpty() && ledger != null && (first.isEmpty() || first.get().getCount() == 1),
				"A Frame was handed out twice");
		TestPlayers.remove(context, player);
		context.succeed();
	}

	@GameTest
	public void mythicsStayOutOfEnderChestsAndShulkerBoxes(GameTestHelper context) {
		ServerPlayer player = TestPlayers.join(context);
		ItemStack mythic = new ItemStack(Items.HEART_OF_THE_SEA);
		ItemStack ordinary = new ItemStack(Items.DIAMOND);

		Slot ender = new Slot(player.getEnderChestInventory(), 0, 0, 0, Slot.Section.CONTAINER);
		Slot shulker = new ShulkerBoxSlot(new SimpleContainer(1), 0, 0, 0);
		Slot chest = new Slot(new SimpleContainer(1), 0, 0, 0, Slot.Section.CONTAINER);
		check(context, !ender.mayPlace(mythic) && ender.mayPlace(ordinary), "Ender chest rule");
		check(context, !shulker.mayPlace(mythic) && shulker.mayPlace(ordinary), "Shulker box rule");
		check(context, chest.mayPlace(mythic), "Ordinary chests must still work");

		// Shift-clicking in a real Ender Chest menu.
		player.getEnderChestInventory().clearContent();
		player.getInventory().setItem(9, mythic.copy());
		var menu = net.minecraft.world.inventory.ChestMenu.threeRows(1, player.getInventory(),
				player.getEnderChestInventory());
		menu.quickMoveStack(player, 27);
		check(context, player.getEnderChestInventory().isEmpty(), "Shift-click put a Mythic in the Ender Chest");

		context.setBlock(new BlockPos(0, 2, 0), Blocks.SHULKER_BOX);
		var box = context.getBlockEntity(new BlockPos(0, 2, 0), ShulkerBoxBlockEntity.class);
		check(context, !box.canPlaceItemThroughFace(0, mythic, Direction.UP), "A hopper could insert a Mythic");
		check(context, box.canPlaceItemThroughFace(0, ordinary, Direction.UP), "A hopper cannot insert items");

		check(context, !BundleContents.canItemBeInBundle(mythic), "A bundle took a Mythic");
		ItemStack filled = new ItemStack(Items.SHULKER_BOX);
		filled.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(mythic)));
		check(context, !ender.mayPlace(filled), "A filled shulker box smuggled a Mythic");

		TestPlayers.remove(context, player);
		context.succeed();
	}

	@GameTest
	public void standInSoundsExist(GameTestHelper context) throws java.io.IOException {
		try (var stream = ContentGameTest.class.getResourceAsStream("/assets/tides/sounds.json")) {
			var sounds = com.google.gson.JsonParser.parseReader(
					new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
			for (var entry : sounds.entrySet()) {
				for (var sound : entry.getValue().getAsJsonObject().getAsJsonArray("sounds")) {
					if (sound.isJsonObject() && sound.getAsJsonObject().get("type").getAsString().equals("event")) {
						String name = sound.getAsJsonObject().get("name").getAsString();
						check(context, net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT
								.containsKey(net.minecraft.resources.Identifier.parse(name)),
								entry.getKey() + " refers to a sound that does not exist: " + name);
					}
				}
			}
		}
		context.succeed();
	}

	private static void check(GameTestHelper context, boolean condition, String message) {
		context.assertTrue(condition, Component.literal(message));
	}
}
