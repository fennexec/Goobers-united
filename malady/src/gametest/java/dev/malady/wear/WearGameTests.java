package dev.malady.wear;

import com.mojang.serialization.JsonOps;
import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.food.MaladyItems;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import dev.malady.treatment.Treating;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** Things that are worn besides armor. In this package to look at what is saved. */
public final class WearGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	@SuppressWarnings("removal")
	private static ServerPlayer player(GameTestHelper helper, double z) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		player.setNoGravity(true);
		Vec3 at = helper.absoluteVec(new Vec3(2.5, 2, z));
		player.snapTo(at.x, at.y, at.z);
		return player;
	}

	private static void remove(ServerPlayer player) {
		player.level().getServer().getPlayerList().remove(player);
	}

	private static Slot slot(ServerPlayer player, WearSlot slot) {
		return player.inventoryMenu.slots.stream().filter(each -> each instanceof WearMenu.Place place && place.slot() == slot).findFirst().orElseThrow();
	}

	private static void use(ServerPlayer player) {
		player.gameMode.useItem(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
	}

	/** Two hours, a warning, nothing any more, and as new after some seconds on a charging pad. */
	@GameTest
	public void aWatchHasToBeCharged(GameTestHelper helper) {
		ServerPlayer player = player(helper, 2.5);
		Wearing.set(player, WearSlots.LEFT_WRIST, new ItemStack(MaladyItems.SMART_WATCH));
		check(helper, SmartWatch.percent(SmartWatch.of(player)) == 100 && Wearing.measured(player), "full at first");
		int minutes = 0;
		while (Wearing.measured(player) && minutes < 1000) {
			SmartWatch.minute(player);
			minutes++;
		}
		ItemStack empty = SmartWatch.of(player).copy();
		check(helper, minutes == 120 && SmartWatch.percent(empty) == 0 && Wearing.wears(player, Wearing.MEASURES_VITALS), "empty after " + minutes + " minutes");
		SmartWatch.minute(player);
		var charge = dev.nextech.mod.api.ItemCharging.read(helper.getLevel(), empty);
		check(helper, charge != null && charge.stored() == 0 && charge.capacity() == SmartWatch.CAPACITY, "the pad takes it: " + charge);
		dev.nextech.mod.api.ItemCharging.charge(helper.getLevel(), empty, 48_000, null);
		check(helper, SmartWatch.percent(empty) == 50 && empty.getBarWidth() == 7, "half full");
		Wearing.set(player, WearSlots.LEFT_WRIST, empty);
		check(helper, Wearing.measured(player), "and measures again");
		check(helper, SmartWatch.works(new ItemStack(MaladyItems.SURGICAL_MASK)), "what has no battery needs none");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void thingsArePutOnFromTheHand(GameTestHelper helper) {
		ServerPlayer player = player(helper, 2.5);
		ItemStack named = new ItemStack(MaladyItems.SMART_WATCH);
		named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("first"));
		player.setItemInHand(InteractionHand.MAIN_HAND, named);
		use(player);
		check(helper, player.getMainHandItem().isEmpty() && Wearing.get(player, WearSlots.LEFT_WRIST).is(MaladyItems.SMART_WATCH), "on the left wrist");
		check(helper, Wearing.wears(player, Wearing.MEASURES_VITALS) && !Wearing.wears(player, Wearing.COVERS_BREATH), "and measures");
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(MaladyItems.SMART_WATCH));
		use(player);
		check(helper, Wearing.get(player, WearSlots.RIGHT_WRIST).is(MaladyItems.SMART_WATCH), "a second one on the right");
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(MaladyItems.SMART_WATCH));
		use(player);
		check(helper, player.getMainHandItem().getHoverName().getString().equals("first"), "a third one for the first, not " + player.getMainHandItem());
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(MaladyItems.SURGICAL_MASK, 5));
		use(player);
		check(helper, player.getMainHandItem().getCount() == 4 && Wearing.get(player, WearSlots.FACE).getCount() == 1, "one mask of five");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void theInventoryHasSlotsForThem(GameTestHelper helper) {
		ServerPlayer player = player(helper, 2.5);
		var menu = player.inventoryMenu;
		check(helper, menu.slots.size() == 46 + WearSlots.REGISTRY.size(), "slots: " + menu.slots.size());
		int[] changes = {0};
		Wearing.CHANGED.register((who, slot, before, after) -> changes[0] += who == player ? 1 : 0);
		player.getInventory().setItem(0, new ItemStack(MaladyItems.SMART_WATCH));
		player.getInventory().setItem(1, new ItemStack(Items.STONE, 3));
		menu.clicked(36, 0, ClickType.QUICK_MOVE, player);
		check(helper, player.getInventory().getItem(0).isEmpty() && slot(player, WearSlots.LEFT_WRIST).hasItem() && Wearing.wears(player, Wearing.MEASURES_VITALS), "shift and click puts on");
		check(helper, changes[0] == 1, "told once, not " + changes[0]);
		menu.clicked(37, 0, ClickType.PICKUP, player);
		menu.clicked(slot(player, WearSlots.FACE).index, 0, ClickType.PICKUP, player);
		check(helper, menu.getCarried().getCount() == 3 && !slot(player, WearSlots.FACE).hasItem(), "a stone is no mask");
		menu.clicked(37, 0, ClickType.PICKUP, player);
		menu.clicked(slot(player, WearSlots.LEFT_WRIST).index, 0, ClickType.PICKUP, player);
		check(helper, menu.getCarried().is(MaladyItems.SMART_WATCH) && Wearing.all(player).isEmpty(), "taken off");
		menu.clicked(slot(player, WearSlots.RIGHT_WRIST).index, 0, ClickType.PICKUP, player);
		check(helper, menu.getCarried().isEmpty() && Wearing.get(player, WearSlots.RIGHT_WRIST).is(MaladyItems.SMART_WATCH), "on the other wrist");
		menu.clicked(slot(player, WearSlots.RIGHT_WRIST).index, 0, ClickType.QUICK_MOVE, player);
		check(helper, Wearing.all(player).isEmpty() && player.getInventory().contains(stack -> stack.is(MaladyItems.SMART_WATCH)), "shift and click takes off");
		Wearing.set(player, WearSlots.FACE, new ItemStack(MaladyItems.SURGICAL_MASK));
		check(helper, slot(player, WearSlots.FACE).getItem().is(MaladyItems.SURGICAL_MASK), "the menu sees what a mod puts on");

		player.setGameMode(GameType.CREATIVE);
		player.connection.handleSetCreativeModeSlot(new ServerboundSetCreativeModeSlotPacket(slot(player, WearSlots.LEFT_WRIST).index, new ItemStack(MaladyItems.SMART_WATCH)));
		check(helper, Wearing.get(player, WearSlots.LEFT_WRIST).is(MaladyItems.SMART_WATCH), "in creative too");
		remove(player);
		helper.succeed();
	}

	@GameTest
	public void wornThingsAreSavedAndDropped(GameTestHelper helper) {
		ServerPlayer player = player(helper, 2.5);
		Wearing.set(player, WearSlots.LEFT_WRIST, new ItemStack(MaladyItems.SMART_WATCH));
		Wearing.set(player, WearSlots.UNDERWEAR, new ItemStack(TestClothes.SHIRT));
		var ops = helper.getLevel().registryAccess().createSerializationContext(JsonOps.INSTANCE);
		var json = Worn.CODEC.encodeStart(ops, Wearing.worn(player)).getOrThrow().getAsJsonObject();
		check(helper, json.has("malady:left_wrist") && json.has("malady:underwear"), "saved as " + json);
		var gone = json.getAsJsonObject("malady:left_wrist").deepCopy();
		gone.addProperty("id", "gone:item");
		json.add("malady:head", gone);
		json.add("gone:tail", json.get("malady:left_wrist"));
		Worn again = Worn.CODEC.parse(ops, json).getOrThrow();
		check(helper, again.get(WearSlots.LEFT_WRIST).is(MaladyItems.SMART_WATCH) && again.get(WearSlots.UNDERWEAR).is(TestClothes.SHIRT) && again.get(WearSlots.HEAD).isEmpty(),
				"all but the unknown item: " + again);
		check(helper, again.items().size() == 3, "a slot that is gone keeps its item");
		Wearing.dropAll(player);
		check(helper, Wearing.all(player).isEmpty(), "nothing left");
		var dropped = helper.getLevel().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(3));
		check(helper, dropped.stream().anyMatch(item -> item.getItem().is(MaladyItems.SMART_WATCH)) && dropped.stream().anyMatch(item -> item.getItem().is(TestClothes.SHIRT)), "dropped " + dropped);
		dropped.forEach(ItemEntity::discard);
		remove(player);
		helper.succeed();
	}

	/** Dying for real, through the game's own way. */
	@GameTest(maxTicks = 40)
	public void deathTakesThemOff(GameTestHelper helper) {
		ServerPlayer player = player(helper, 2.5);
		Wearing.set(player, WearSlots.FACE, new ItemStack(MaladyItems.SURGICAL_MASK));
		player.die(helper.getLevel().damageSources().genericKill());
		check(helper, Wearing.all(player).isEmpty(), "still wears " + Wearing.all(player));
		var dropped = helper.getLevel().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(3));
		check(helper, dropped.stream().filter(item -> item.getItem().is(MaladyItems.SURGICAL_MASK)).count() == 1, "dropped once: " + dropped);
		dropped.forEach(ItemEntity::discard);
		remove(player);
		helper.succeed();
	}

	/** Who lies unconscious gets the watch from someone else. Who stands does not. */
	@GameTest
	public void aHelperPutsAWatchOnTheUnconscious(GameTestHelper helper) {
		ServerPlayer medic = player(helper, 2.5);
		ServerPlayer patient = player(helper, 4);
		medic.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(MaladyItems.SMART_WATCH));
		var result = UseEntityCallback.EVENT.invoker().interact(medic, helper.getLevel(), InteractionHand.MAIN_HAND, patient, null);
		check(helper, result == InteractionResult.PASS && Wearing.all(patient).isEmpty(), "not on someone who is awake");
		patient.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
		Bodies.update(patient, body -> body.with(BodyStat.VITALITY, 5));
		patient.hurtServer(helper.getLevel(), helper.getLevel().damageSources().generic(), 4);
		check(helper, Trauma.collapsed(patient), "lies there");
		UseEntityCallback.EVENT.invoker().interact(medic, helper.getLevel(), InteractionHand.MAIN_HAND, patient, null);
		check(helper, Wearing.wears(patient, Wearing.MEASURES_VITALS) && medic.getMainHandItem().isEmpty(), "wears it");
		remove(medic);
		remove(patient);
		helper.succeed();
	}

	@GameTest(maxTicks = 200)
	public void aMaskKeepsBreathOutOfWounds(GameTestHelper helper) {
		ServerPlayer with = player(helper, 2.5);
		ServerPlayer without = player(helper, 5);
		Wearing.set(with, WearSlots.FACE, new ItemStack(MaladyItems.SURGICAL_MASK));
		for (ServerPlayer player : new ServerPlayer[] {with, without}) {
			Injury wound = Injury.fresh(InjuryType.LACERATION, BodyPart.LEFT_LEG, 40);
			Trauma.injure(player, wound.withCare(wound.care().withCleaned(0, -30)));
			player.getInventory().add(new ItemStack(MaladyItems.BANDAGE));
			Treating.start(player, player, 0, Treatment.BANDAGE, true);
		}
		helper.succeedWhen(() -> {
			check(helper, Treating.active(with) == null && Treating.active(without) == null, "still at it");
			float less = Trauma.injuries(without).list().getFirst().care().infection() - Trauma.injuries(with).list().getFirst().care().infection();
			check(helper, less > 4 && less < 8, "less infected by " + less);
			remove(with);
			remove(without);
		});
	}
}
