package dev.nextech.gametest;

import dev.nextech.api.NexTechApi;
import dev.nextech.api.device.DeviceId;
import dev.nextech.core.service.ControlCapability;
import dev.nextech.core.service.ControlPoint;
import dev.nextech.core.service.ServiceWire;
import dev.nextech.gametest.TestFeatureContent.DoorBlockEntity;
import dev.nextech.mod.automation.Automation;
import dev.nextech.mod.automation.Automations;
import dev.nextech.mod.automation.FeatureRef;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.ServerBlockEntity;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.DeviceManagerApp;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.laptop.RedstoneAutomationApp;
import dev.nextech.mod.service.ServerControls;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** A device of another mod with features (M14): the Devices app, automations and server controls know it by its declaration alone. */
@SuppressWarnings("removal")
public final class FeatureGameTests {
	private static final BlockPos A = new BlockPos(1, 1, 1);
	private static final BlockPos B = new BlockPos(4, 1, 1);
	private static final BlockPos LAP = new BlockPos(1, 1, 5);
	private static final BlockPos SRV = new BlockPos(5, 1, 5);

	private static void check(GameTestHelper helper, boolean ok, String what) {
		if (!ok) {
			throw helper.assertionException(Component.literal(what));
		}
	}

	private static DoorBlockEntity door(GameTestHelper helper, BlockPos at) {
		return helper.getBlockEntity(at, DoorBlockEntity.class);
	}

	private static DeviceId id(GameTestHelper helper, BlockPos at) {
		Optional<DeviceId> id = helper.getBlockEntity(at, DeviceHostBlockEntity.class).deviceId();
		check(helper, id.isPresent(), "bound at " + at);
		return id.get();
	}

	private static void owned(GameTestHelper helper, BlockPos pos, Block block, UUID owner) {
		helper.setBlock(pos, block);
		helper.getBlockEntity(pos, DeviceHostBlockEntity.class).setPendingOwner(owner);
	}

	private static ServerPlayer player(GameTestHelper helper) {
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		Vec3 at = Vec3.atCenterOf(helper.absolutePos(LAP.above()));
		player.snapTo(at.x, at.y, at.z, 0, 0);
		return player;
	}

	private static void place(GameTestHelper helper, UUID owner) {
		owned(helper, A, TestFeatureContent.DOOR, owner);
		owned(helper, B, TestFeatureContent.DOOR, owner);
		owned(helper, LAP, NetworkContent.LAPTOP, owner);
	}

	private static void ready(GameTestHelper helper) {
		id(helper, A);
		id(helper, B);
		id(helper, LAP);
		LaptopBlockEntity laptop = helper.getBlockEntity(LAP, LaptopBlockEntity.class);
		laptop.setCharge(LaptopBlockEntity.CAPACITY);
		check(helper, laptop.isOn() || laptop.switchOn(), "laptop on");
	}

	private static String text(AppView view) {
		StringBuilder out = new StringBuilder(view.title()).append('\n');
		for (AppView.Line line : view.lines()) {
			line.spans().forEach(s -> out.append(s.text()));
			line.buttons().forEach(b -> out.append(" [").append(b.label()).append(b.enabled() ? "" : "-").append(']'));
			out.append('\n');
		}
		return out.append(view.fields().stream().map(AppView.Field::label).toList()).append(view.formButtons().stream()
				.map(b -> b.label() + (b.enabled() ? "" : "-")).toList()).toString();
	}

	private static AppSession session(GameTestHelper helper, ServerPlayer player, String app) {
		return new AppSession(player, helper.getBlockEntity(LAP, LaptopBlockEntity.class), app);
	}

	/** Presses buttons of the shown page, by action: each must be there and enabled, as for a player. */
	private static void press(GameTestHelper helper, LaptopApp app, AppSession s, String... actions) {
		for (String action : actions) {
			AppView view = app.view(s);
			boolean there = view.lines().stream().flatMap(l -> l.buttons().stream()).anyMatch(b -> b.action().equals(action) && b.enabled())
					|| view.formButtons().stream().anyMatch(b -> b.action().equals(action) && b.enabled());
			check(helper, there, action + " is not on the page:\n" + text(view));
			Map<String, String> fields = new HashMap<>();
			view.fields().forEach(f -> fields.put(f.id(), f.value()));
			app.act(s, action, fields);
			check(helper, s.feedbackOk(), action + ": " + s.feedback());
		}
	}

	private static Automation newest(ServerPlayer owner) {
		return Automations.get().orElseThrow().of(owner.getUUID()).getLast();
	}

	private static Automation now(Automation a) {
		return Automations.get().orElseThrow().find(a.id()).orElseThrow();
	}

	/** The Devices app shows and sets them for the owner only; a server exposes and operates them; faults stay the device's. */
	@GameTest(maxTicks = 300)
	public void theDevicesAppAndAServerKnowThem(GameTestHelper helper) {
		ServerPlayer owner = player(helper);
		ServerPlayer stranger = player(helper);
		place(helper, owner.getUUID());
		owned(helper, SRV, NetworkContent.SERVER, owner.getUUID());
		LaptopApp dm = LaptopApps.find(DeviceManagerApp.ID).orElseThrow();
		helper.startSequence()
				.thenWaitUntil(() -> {
					ready(helper);
					id(helper, SRV);
				})
				.thenExecute(() -> {
					DoorBlockEntity door = door(helper, A);
					String open = "open:" + id(helper, A).uuid();
					AppSession mine = session(helper, owner, DeviceManagerApp.ID);
					dm.act(mine, open, Map.of());
					String page = text(dm.view(mine));
					check(helper, page.contains("Lock closed [Open] [Closed-]") && page.contains("Tank 50%") && page.contains("Ring  [Short] [Long]")
							&& page.contains("Light red\n") && !page.contains("Pressed") && !page.contains("no settings"), "page:\n" + page);
					press(helper, dm, mine, "feat:lock:open", "feat:ring:long");
					check(helper, door.lock.equals("open") && door.rings.equals(List.of("long")) && mine.feedback().equals("Rang long"), "set: " + mine.feedback());
					for (String bad : List.of("feat:lock:ajar", "feat:light:red", "feat:nope:x", "feat:", "feat:lock")) {
						dm.act(mine, bad, Map.of());
						check(helper, !mine.feedbackOk(), bad + " refused");
					}
					door.jammed = true;
					dm.act(mine, "feat:lock:closed", Map.of());
					check(helper, !mine.feedbackOk() && mine.feedback().equals("It is jammed"), "its own reason: " + mine.feedback());
					door.jammed = false;
					AppSession theirs = session(helper, stranger, DeviceManagerApp.ID);
					dm.act(theirs, open, Map.of());
					dm.act(theirs, "feat:lock:closed", Map.of());
					check(helper, !theirs.feedbackOk() && door.lock.equals("open"), "a stranger may not: " + theirs.feedback());

					// a server: expose with the real buttons, list over the wire, operate
					ServerBlockEntity server = helper.getBlockEntity(SRV, ServerBlockEntity.class);
					UUID target = id(helper, A).uuid();
					AppSession admin = session(helper, owner, DeviceManagerApp.ID);
					dm.act(admin, "open:" + id(helper, SRV).uuid(), Map.of());
					press(helper, dm, admin, "srv:exposing", "srv:expose:" + target + ":f:lock", "srv:expose:" + target + ":f:ring");
					check(helper, ServerControls.exposable(server, target, ControlCapability.feature("tank", List.of())).isEmpty(), "a level is no control");
					String wire = ServiceWire.controls(new UUID(1, 1), ServerControls.list(server));
					List<ServiceWire.ControlState> got = ServiceWire.parseControls(ServiceWire.parseReply(wire).orElseThrow().body()).orElseThrow();
					check(helper, got.size() == 2 && got.getFirst().capability().label().equals("Lock") && got.getFirst().state().equals("open")
							&& got.getFirst().capability().options().equals(List.of("open", "closed")), "listed: " + got);
					ControlPoint lock = server.state().controls().getFirst();
					ServerControls.Result r = ServerControls.execute(server, lock, "closed");
					check(helper, r.code() == ServiceWire.Code.OK && door.lock.equals("closed"), "operated: " + r);
					check(helper, ServerControls.execute(server, lock, "ajar").code() == ServiceWire.Code.UNSUPPORTED, "no such value");
					ControlPoint gone = new ControlPoint(UUID.randomUUID(), target, ControlCapability.feature("gone", List.of()), "x");
					check(helper, ServerControls.execute(server, gone, "on").code() == ServiceWire.Code.TARGET_INVALID, "a feature its type no longer has");

					// a faulty device: unknown and refused, nothing else breaks
					door.faulty = true;
					page = text(dm.view(mine));
					check(helper, page.contains("Lock unknown now") && page.contains("Tank 50%"), "faulty:\n" + page);
					r = ServerControls.execute(server, lock, "open");
					check(helper, r.code() == ServiceWire.Code.TARGET_UNAVAILABLE, "faulty: " + r);
				})
				.thenSucceed();
	}

	/** Automations made with the editor's own buttons: event, level and state triggers, the action, a condition, no self-trigger. */
	@GameTest(maxTicks = 700)
	public void automationsUseThem(GameTestHelper helper) {
		ServerPlayer owner = player(helper);
		place(helper, owner.getUUID());
		LaptopApp app = LaptopApps.find(RedstoneAutomationApp.ID).orElseThrow();
		Automation[] made = new Automation[3];
		helper.startSequence()
				.thenWaitUntil(() -> ready(helper))
				.thenExecute(() -> {
					String a = id(helper, A).uuid().toString();
					String b = id(helper, B).uuid().toString();
					// pressed on A -> open B, if A's lock is closed
					AppSession s = session(helper, owner, RedstoneAutomationApp.ID);
					press(helper, app, s, "new", "pick:NONE", "mode:ON_FEATURE", "source:" + a);
					for (int i = 0; i < 30 && !text(app.view(s)).contains("[Device ▸]"); i++) {
						s.clearFeedback();
						AppView v = app.view(s);
						String next = v.lines().stream().flatMap(l -> l.buttons().stream()).map(AppView.Button::action).filter(x -> x.startsWith("action:")).findFirst()
								.orElse("pick:NONE");
						press(helper, app, s, next);
					}
					press(helper, app, s, "pick:TARGET", "target:" + b);
					while (!text(app.view(s)).contains("pressed happens")) {
						press(helper, app, s, "tfeat:next");
					}
					press(helper, app, s, "aval:closed", "aval:open", "cond:open", "ctype:FEATURE", "csource:" + a, "cval:closed");
					String page = text(app.view(s));
					check(helper, page.contains("lock is closed (now closed)"), "condition:\n" + page);
					press(helper, app, s, "cond:done");
					page = text(app.view(s));
					check(helper, page.contains("Set lock: open (now closed)") && page.endsWith("[][Save]"), "editor:\n" + page);
					press(helper, app, s, "save");
					made[0] = newest(owner);
					check(helper, made[0].condition().orElseThrow().feature().equals(Optional.of(new FeatureRef("lock", "closed"))), "stored: " + made[0]);
					// A's tank falls to 25 -> ring B; B's lock changes -> ring A
					press(helper, app, s, "edit:" + made[0].id());
					page = text(app.view(s));
					check(helper, page.contains("pressed happens") && page.contains("Set lock: open"), "edited again:\n" + page);
					press(helper, app, s, "back");
					Automations engine = Automations.get().orElseThrow();
					made[1] = rule(owner, Automation.Trigger.feature(id(helper, A), new FeatureRef("tank", ""), 25, Automation.Direction.FALLING), id(helper, B), "long");
					made[2] = rule(owner, Automation.Trigger.feature(id(helper, B), new FeatureRef("lock", ""), 50, Automation.Direction.FALLING), id(helper, A), "short");
					engine.put(made[1]);
					engine.put(made[2]);
				})
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, now(made[1]).runs() == 0 && now(made[2]).runs() == 0, "the first look starts nothing");
					String list = text(app.view(session(helper, owner, RedstoneAutomationApp.ID)));
					check(helper, list.contains(": tank falls to 25%") && list.contains(": lock changes") && list.contains("lock: open (now closed)"), "list:\n" + list);
					check(helper, !NexTechApi.get().announce(id(helper, A), "lock") && !NexTechApi.get().announce(id(helper, A), "nope"), "only events are announced");
					check(helper, NexTechApi.get().announce(id(helper, A), "pressed"), "announced");
				})
				.thenWaitUntil(() -> check(helper, door(helper, B).lock.equals("open"), "opened by the event: " + now(made[0]).last()))
				.thenIdle(10)
				.thenExecute(() -> {
					check(helper, now(made[2]).runs() == 0, "an automation's own change starts no other");
					door(helper, B).lock = "closed"; // by hand
					door(helper, A).tank = 25;
				})
				.thenWaitUntil(() -> check(helper, door(helper, A).rings.equals(List.of("short")) && door(helper, B).rings.equals(List.of("long")),
						"both rang: " + door(helper, A).rings + door(helper, B).rings))
				.thenExecute(() -> {
					door(helper, A).tank = 24;
					door(helper, A).lock = "open"; // the condition no longer holds
				})
				.thenIdle(25)
				.thenExecute(() -> {
					check(helper, now(made[1]).runs() == 1, "below stays below: once");
					NexTechApi.get().announce(id(helper, A), "pressed");
				})
				.thenWaitUntil(() -> check(helper, now(made[0]).last().equals("skipped: condition not met (lock open)"), "not met: " + now(made[0]).last()))
				.thenExecute(() -> {
					check(helper, door(helper, B).lock.equals("closed"), "nothing set");
					// a feature the type no longer has: kept, skipped, said
					Automation old = rule(owner, Automation.Trigger.feature(id(helper, A), new FeatureRef("gone", ""), 50, Automation.Direction.FALLING), id(helper, B), "long");
					Automations.get().orElseThrow().put(old);
					check(helper, text(app.view(session(helper, owner, RedstoneAutomationApp.ID))).contains("gone (not there now)"), "said in the list");
					door(helper, B).faulty = true; // a watched device that throws stops nothing
				})
				.thenIdle(5)
				.thenExecute(() -> Automations.get().orElseThrow().of(owner.getUUID()).forEach(x -> Automations.get().orElseThrow().delete(x.id())))
				.thenSucceed();
	}

	private static Automation rule(ServerPlayer owner, Automation.Trigger trigger, DeviceId target, String ring) {
		return new Automation(UUID.randomUUID(), owner.getUUID(), "test", target, 0, Automation.Mode.ON_FEATURE, 0, 10, true, Automation.State.SCHEDULED,
				-1, 0, -1, "", Optional.of(trigger), Optional.of(Automation.Action.feature(new FeatureRef("ring", ring))));
	}
}
