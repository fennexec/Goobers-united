package dev.nextech.gametest;

import dev.nextech.api.NexTechApi;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.gametest.TestFeatureContent.DoorBlockEntity;
import dev.nextech.gametest.TestFeatureContent.DoorsApp;
import dev.nextech.mod.api.ItemCharging;
import dev.nextech.mod.content.machine.ChargingPadBlockEntity;
import dev.nextech.mod.content.machine.MachineContent;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.laptop.SettingsApp;
import dev.nextech.mod.laptop.notify.NotificationLog;
import dev.nextech.mod.sync.LaptopActions;
import dev.nextech.mod.sync.LaptopAppActionPayload;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Laptop apps and chargeable items of another mod (M14 step 2), through the ways a player uses them. */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class AddonAppGameTests {
	private static final BlockPos DOOR = new BlockPos(1, 1, 1);
	private static final BlockPos LAP = new BlockPos(3, 1, 3);
	private static final String APP = DoorsApp.ID.toString();

	private static void check(GameTestHelper helper, boolean ok, String what) {
		if (!ok) {
			throw helper.assertionException(Component.literal(what));
		}
	}

	private static ServerPlayer player(GameTestHelper helper) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		Vec3 at = Vec3.atCenterOf(helper.absolutePos(LAP.above()));
		player.snapTo(at.x, at.y, at.z, 0, 0);
		return player;
	}

	private static LaptopBlockEntity laptop(GameTestHelper helper) {
		return helper.getBlockEntity(LAP, LaptopBlockEntity.class);
	}

	private static void send(GameTestHelper helper, ServerPlayer player, String action, Map<String, String> fields) {
		LaptopActions.handleApp(player, new LaptopAppActionPayload(helper.absolutePos(LAP), APP, action, fields));
	}

	private static String shown(ServerPlayer player) {
		return LaptopActions.session(player).map(AddonAppGameTests::page).orElse("no window");
	}

	private static String page(AppSession session) {
		AppView view = app().view(session);
		StringBuilder out = new StringBuilder();
		for (AppView.Line line : view.lines()) {
			line.spans().forEach(s -> out.append(s.text()));
			line.buttons().forEach(b -> out.append(" [").append(b.label()).append(b.enabled() ? "" : "-").append(']'));
			out.append('\n');
		}
		return out.append(view.feedback()).toString();
	}

	private static LaptopApp app() {
		return LaptopApps.find(APP).orElseThrow();
	}

	/** Its window, buttons, field, permissions, notification and Settings line; a stale or forged press does nothing. */
	@GameTest(maxTicks = 300)
	public void anAppOfAnotherModWorks(GameTestHelper helper) {
		ServerPlayer owner = player(helper);
		ServerPlayer stranger = player(helper);
		helper.setBlock(DOOR, TestFeatureContent.DOOR);
		helper.setBlock(LAP, NetworkContent.LAPTOP);
		helper.getBlockEntity(DOOR, DeviceHostBlockEntity.class).setPendingOwner(owner.getUUID());
		laptop(helper).setPendingOwner(owner.getUUID());
		DeviceId[] id = new DeviceId[2];
		helper.startSequence()
				.thenWaitUntil(() -> {
					id[0] = helper.getBlockEntity(DOOR, DoorBlockEntity.class).deviceId().orElseThrow(() -> helper.assertionException(Component.literal("door")));
					id[1] = laptop(helper).deviceId().orElseThrow(() -> helper.assertionException(Component.literal("laptop")));
				})
				.thenExecute(() -> {
					check(helper, !NexTechApi.get().notifyLaptop(id[1], DoorsApp.ID, "t", "x", false), "a laptop that is off shows nothing");
					laptop(helper).setCharge(LaptopBlockEntity.CAPACITY);
					check(helper, laptop(helper).isOn() || laptop(helper).switchOn(), "laptop on");
					send(helper, owner, LaptopAppActionPayload.OPEN, Map.of());
					send(helper, stranger, LaptopAppActionPayload.OPEN, Map.of());
					check(helper, shown(owner).startsWith("Your doors\nDoor ") && shown(owner).contains("[Show]"), "first page: " + shown(owner));
				})
				.thenIdle(6)
				.thenExecute(() -> {
					send(helper, owner, "x:show:" + id[0], Map.of());
					send(helper, stranger, "x:show:" + id[0], Map.of());
					check(helper, shown(owner).contains("Lock closed [Unlock] [Lock-]"), "owner: " + shown(owner));
					check(helper, shown(stranger).contains("Lock closed [Unlock-] [Lock-]"), "stranger: " + shown(stranger));
				})
				.thenIdle(6)
				.thenExecute(() -> {
					send(helper, stranger, "x:open", Map.of());
					check(helper, helper.getBlockEntity(DOOR, DoorBlockEntity.class).lock.equals("closed") && shown(stranger).endsWith("not possible any more"),
							"a forged press: " + shown(stranger));
					send(helper, owner, "x:open", Map.of());
					check(helper, helper.getBlockEntity(DOOR, DoorBlockEntity.class).lock.equals("open") && shown(owner).endsWith("lock open"), "opened: " + shown(owner));
				})
				.thenIdle(6)
				.thenExecute(() -> {
					send(helper, owner, "x:close", Map.of()); // its own "close", not the window's
					check(helper, helper.getBlockEntity(DOOR, DoorBlockEntity.class).lock.equals("closed") && shown(owner).contains("Lock closed"), "locked: " + shown(owner));
				})
				.thenIdle(6)
				.thenExecute(() -> {
					send(helper, owner, "x:tell", Map.of("note", "\u00a7cmuch too long", "other", "x"));
					check(helper, DoorsApp.sent.equals("cmuch to") && shown(owner).endsWith("Sent"), "the field: " + DoorsApp.sent + "/" + shown(owner));
					NotificationLog.Entry note = laptop(helper).notifications().view(owner.getUUID()).getFirst();
					check(helper, note.notification().app().equals(APP) && note.notification().body().equals("cmuch to"), "notified: " + note);
					check(helper, !NexTechApi.get().notifyLaptop(id[1], DoorsApp.ID, "t", "x", false), "not twice at once");
					check(helper, !NexTechApi.get().notifyLaptop(id[1], NamespacedId.of("nextech-gametest", "nobody"), "t", "x", false), "an unknown app");
					check(helper, !NexTechApi.get().notifyLaptop(id[0], DoorsApp.ID, "t", "x", false), "a door is no laptop");
					LaptopApp settings = LaptopApps.find(SettingsApp.ID).orElseThrow();
					AppSession s = new AppSession(owner, laptop(helper), SettingsApp.ID);
					boolean line = false;
					for (AppView.Button tab : settings.view(s).lines().stream().flatMap(l -> l.buttons().stream()).toList()) {
						settings.act(s, tab.action(), Map.of());
						line |= settings.view(s).lines().stream().flatMap(l -> l.spans().stream()).anyMatch(x -> x.text().startsWith("doors left open"));
					}
					check(helper, line, "its line in Settings");
				})
				.thenIdle(20)
				.thenExecute(() -> {
					check(helper, NexTechApi.get().notifyLaptop(id[1], DoorsApp.ID, "t", "x", false), "a second later");
					DoorsApp.faulty = true;
					String page = shown(owner);
					app().act(LaptopActions.session(owner).orElseThrow(), "x:back", Map.of());
					DoorsApp.faulty = false;
					check(helper, page.contains("This app failed"), "a faulty app: " + page);
					check(helper, shown(owner).contains("Lock closed"), "and it recovers: " + shown(owner));
				})
				.thenSucceed();
	}

	/** The pad fills an item of another mod from its component; one whose charger fails is not taken. */
	@GameTest(maxTicks = 300)
	public void thePadChargesItemsOfAnotherMod(GameTestHelper helper) {
		ServerPlayer player = player(helper);
		TestPower.powered(helper, LAP, MachineContent.CHARGING_PAD, LAP.east());
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(TestFeatureContent.CELL, 3));
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, pad(helper).deviceId().isPresent(), "bound"))
				.thenExecute(() -> {
					check(helper, !pad(helper).canPlaceItem(0, new ItemStack(TestFeatureContent.FAULTY)), "a faulty charger is refused, nothing breaks");
					helper.useBlock(LAP, player);
					check(helper, player.getMainHandItem().getCount() == 2 && pad(helper).getItem(0).getCount() == 1, "one of three on it");
				})
				.thenWaitUntil(() -> check(helper, pad(helper).percent() == 100, "charging: " + pad(helper).status()))
				.thenIdle(25)
				.thenExecute(() -> {
					ItemStack cell = pad(helper).removeItem(0, 1);
					check(helper, cell.getOrDefault(TestFeatureContent.ENERGY, 0L) == 2000, "full, not more: " + cell.get(TestFeatureContent.ENERGY));
					ItemStack part = new ItemStack(TestFeatureContent.CELL);
					part.set(TestFeatureContent.ENERGY, 1900L);
					check(helper, ItemCharging.charge(helper.getLevel(), part, 500, (UUID) null) == 100 && part.get(TestFeatureContent.ENERGY) == 2000, "takes its room");
					part.set(TestFeatureContent.ENERGY, 9000L);
					check(helper, ItemCharging.read(helper.getLevel(), part).stored() == 2000 && List.of(0L).contains(ItemCharging.charge(helper.getLevel(), part, 5, null)),
							"more than it holds counts as full");
				})
				.thenSucceed();
	}

	private static ChargingPadBlockEntity pad(GameTestHelper helper) {
		return helper.getBlockEntity(LAP, ChargingPadBlockEntity.class);
	}
}
