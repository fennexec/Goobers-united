package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.core.service.AccessLevel;
import dev.nextech.core.service.ControlCapability;
import dev.nextech.core.service.ControlPoint;
import dev.nextech.core.service.ServiceAccess;
import dev.nextech.core.service.ServiceWire;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.PowerSwitchBlockEntity;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopServices;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.ServerBlockEntity;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.DeviceManagerApp;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.laptop.ServicesApp;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * M11.3 control services: the owner exposes only its own devices in the server's scope, each
 * capability once; a laptop with VIEW (granted, or automatic for the owner's laptops) cannot
 * control; with CONTROL it carries out exposed operations through the devices' own operations, and
 * is refused once downgraded, revoked, the point removed, or with a value the capability does not
 * have; only the laptop's owner (or an operator) controls through it; unloaded, removed, replaced or
 * out-of-scope targets are refused; a request delivered twice runs once; a second operation within
 * the laptop's interval is rate limited.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class ControlServiceGameTests {
	private static final BlockPos DESK = new BlockPos(1, 1, 1);
	private static final BlockPos ROUTER = new BlockPos(3, 1, 1);
	private static final BlockPos LAB = new BlockPos(5, 1, 1);
	private static final BlockPos SERVER = new BlockPos(3, 1, 3);
	private static final BlockPos SWITCH = new BlockPos(1, 1, 3);
	private static final BlockPos BATTERY = new BlockPos(5, 1, 3);
	private static final BlockPos GEN = new BlockPos(1, 1, 5);
	private static final BlockPos FOREIGN = new BlockPos(5, 1, 5);
	private static final List<BlockPos> CELLS = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1), new BlockPos(3, 1, 2));

	private static NetworkEngine engine() {
		return NexTechRuntime.network().orElseThrow().engine();
	}

	private static DeviceManager devices() {
		return NexTechRuntime.devices().orElseThrow();
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static LaptopBlockEntity laptop(GameTestHelper helper, BlockPos relative) {
		return helper.getBlockEntity(relative, LaptopBlockEntity.class);
	}

	private static ServerBlockEntity server(GameTestHelper helper) {
		return helper.getBlockEntity(SERVER, ServerBlockEntity.class);
	}

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = helper.getBlockEntity(relative, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent(), "host at " + relative + " not bound yet");
			out.set(id.get());
		};
	}

	private static boolean addressed(DeviceId id) {
		return engine().info(id).map(NetworkDeviceInfo::online).orElse(false) && engine().info(id).flatMap(NetworkDeviceInfo::address).isPresent();
	}

	private static void owned(GameTestHelper helper, BlockPos pos, Block block, UUID owner) {
		helper.setBlock(pos, block);
		helper.getBlockEntity(pos, DeviceHostBlockEntity.class).setPendingOwner(owner);
	}

	private static void cell(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		CableService service = NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(helper.getLevel());
		check(helper, service.place(new CablePos(p.getX(), p.getY(), p.getZ()), null).done(), "cable at " + relative);
	}

	private static void on(GameTestHelper helper, BlockPos... laptops) {
		for (BlockPos p : laptops) {
			laptop(helper, p).setCharge(LaptopBlockEntity.CAPACITY);
			check(helper, laptop(helper, p).switchOn(), "laptop at " + p + " on");
		}
	}

	private static String text(AppView view) {
		StringBuilder out = new StringBuilder(view.title()).append('\n');
		for (AppView.Line line : view.lines()) {
			line.spans().forEach(s -> out.append(s.text()));
			line.buttons().forEach(b -> out.append(" [").append(b.label()).append(b.enabled() ? "" : "-").append(']'));
			out.append('\n');
		}
		if (!view.feedback().isEmpty()) {
			out.append("feedback: ").append(view.feedback());
		}
		return out.toString();
	}

	private static LaptopApp services() {
		return LaptopApps.find(ServicesApp.ID).orElseThrow();
	}

	private static LaptopApp dm() {
		return LaptopApps.find(DeviceManagerApp.ID).orElseThrow();
	}

	private static Runnable shows(GameTestHelper helper, AtomicReference<AppSession> session, String expected) {
		return () -> {
			String t = text(services().view(session.get()));
			check(helper, t.contains(expected), "waiting for \"" + expected + "\" in:\n" + t);
		};
	}

	private static boolean closed(GameTestHelper helper) {
		return helper.getBlockEntity(SWITCH, PowerSwitchBlockEntity.class).switchClosed();
	}

	private static StorageMode mode(GameTestHelper helper) {
		return helper.getBlockEntity(BATTERY, BatteryBlockEntity.class).mode();
	}

	/** The exposed point of a device and capability, by the server's own list. */
	private static UUID point(GameTestHelper helper, AtomicReference<DeviceId> device, ControlCapability cap) {
		return server(helper).state().controls().stream().filter(p -> p.target().equals(device.get().uuid()) && p.capability() == cap).findFirst()
				.orElseThrow().id();
	}

	/** Sends a control request from a laptop through its client (the app's path, without the app's checks) and waits for its outcome. */
	private static Runnable control(GameTestHelper helper, ServerPlayer player, BlockPos from, AtomicReference<DeviceId> srv,
			java.util.function.Supplier<UUID> point, String value, AtomicReference<Optional<LaptopServices.Outcome>> before) {
		return () -> {
			LaptopServices s = laptop(helper, from).services();
			before.set(s.last(srv.get()));
			LaptopServices.SendResult r = s.control(player, srv.get(), point.get(), value, "test " + value);
			check(helper, r == LaptopServices.SendResult.SENT, "control sent: " + r);
		};
	}

	private static Runnable outcome(GameTestHelper helper, BlockPos from, AtomicReference<DeviceId> srv, AtomicReference<Optional<LaptopServices.Outcome>> before,
			ServiceWire.Code code, String reason) {
		return () -> {
			Optional<LaptopServices.Outcome> o = laptop(helper, from).services().last(srv.get());
			check(helper, o.isPresent() && !o.equals(before.get()), "no new outcome yet");
			check(helper, o.get().code().equals(Optional.of(code)) && o.get().reason().contains(reason), "expected " + code + " (" + reason + "): " + o.get());
		};
	}

	private static void away(ServerPlayer... players) {
		for (ServerPlayer p : players) {
			p.setPos(p.getX() + 5000, p.getY(), p.getZ());
		}
	}

	private static void layout(GameTestHelper helper, UUID me, UUID visitor) {
		owned(helper, DESK, NetworkContent.LAPTOP, me);
		TestPower.powered(helper, ROUTER, NetworkContent.ROUTER, ROUTER.below());
		owned(helper, LAB, NetworkContent.LAPTOP, visitor);
		TestPower.generator(helper, SERVER.below());
		owned(helper, SERVER, NetworkContent.SERVER, me);
		owned(helper, SWITCH, EnergyContent.POWER_SWITCH, me);
		owned(helper, BATTERY, EnergyContent.BATTERY, me);
		owned(helper, GEN, EnergyContent.GENERATOR, me);
		owned(helper, FOREIGN, EnergyContent.POWER_SWITCH, UUID.randomUUID());
	}

	// ------------------------------------------------------------------ exposure, grant levels, player rule

	@GameTest(maxTicks = 3000, environment = "nextech-gametest:isolated_controls")
	public void onlyExposedControlsOfTheOwnerRunForControlGrantsAndTheLaptopsOwner(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer visitor = helper.makeMockServerPlayerInLevel();
		ServerPlayer guest = helper.makeMockServerPlayerInLevel(); // uses the visitor's laptop, owns nothing
		UUID me = owner.getUUID();
		AtomicReference<DeviceId> desk = new AtomicReference<>();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> srv = new AtomicReference<>();
		AtomicReference<DeviceId> sw = new AtomicReference<>();
		AtomicReference<DeviceId> bat = new AtomicReference<>();
		AtomicReference<DeviceId> gen = new AtomicReference<>();
		AtomicReference<DeviceId> foreign = new AtomicReference<>();
		AtomicReference<AppSession> admin = new AtomicReference<>();
		AtomicReference<AppSession> theirs = new AtomicReference<>();
		AtomicReference<Optional<LaptopServices.Outcome>> before = new AtomicReference<>();
		AtomicReference<UUID> swPoint = new AtomicReference<>();
		layout(helper, me, visitor.getUUID());
		helper.startSequence()
				.thenWaitUntil(bound(helper, DESK, desk))
				.thenWaitUntil(bound(helper, LAB, lab))
				.thenWaitUntil(bound(helper, SERVER, srv))
				.thenWaitUntil(bound(helper, SWITCH, sw))
				.thenWaitUntil(bound(helper, BATTERY, bat))
				.thenWaitUntil(bound(helper, GEN, gen))
				.thenWaitUntil(bound(helper, FOREIGN, foreign))
				.thenExecute(() -> CELLS.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, addressed(desk.get()) && addressed(lab.get()) && addressed(srv.get()), "addressed"))
				.thenExecute(() -> on(helper, DESK, LAB))
				.thenWaitUntil(() -> check(helper, engine().route(lab.get(), srv.get()).reachable() && engine().route(desk.get(), srv.get()).reachable(), "routes"))
				.thenExecute(() -> {
					// the owner exposes controls in the Devices app: only its own devices of the server's scope, each once
					admin.set(new AppSession(owner, laptop(helper, DESK), DeviceManagerApp.ID));
					dm().act(admin.get(), "open:" + srv.get().uuid(), Map.of());
					dm().act(admin.get(), "srv:exposing", Map.of());
					String page = text(dm().view(admin.get()));
					check(helper, page.contains("Power Switch") && page.contains("Battery") && page.contains("Generator") && page.contains("[Switch]")
							&& page.contains("[Redstone]") && page.contains("[Battery mode]"), "expose view:\n" + page);
					for (String a : List.of("srv:expose:" + sw.get().uuid() + ":switch", "srv:expose:" + bat.get().uuid() + ":battery_mode",
							"srv:expose:" + gen.get().uuid() + ":generator")) {
						dm().act(admin.get(), a, Map.of());
						check(helper, admin.get().feedbackOk(), a + ": " + admin.get().feedback());
					}
					dm().act(admin.get(), "srv:expose:" + sw.get().uuid() + ":switch", Map.of());
					check(helper, !admin.get().feedbackOk(), "a control is exposed once");
					dm().act(admin.get(), "srv:expose:" + foreign.get().uuid() + ":switch", Map.of());
					check(helper, !admin.get().feedbackOk(), "another player's device cannot be exposed");
					dm().act(admin.get(), "srv:expose:" + bat.get().uuid() + ":switch", Map.of());
					check(helper, !admin.get().feedbackOk(), "a capability the device does not have is refused");
					dm().act(admin.get(), "srv:expose:" + UUID.randomUUID() + ":switch", Map.of());
					check(helper, !admin.get().feedbackOk(), "a made-up device is refused");
					dm().act(admin.get(), "srv:expose:" + lab.get().uuid() + ":switch", Map.of());
					check(helper, !admin.get().feedbackOk(), "a laptop is no switch");
					check(helper, server(helper).state().controls().size() == 3, "three exposed: " + server(helper).state().controls());
					swPoint.set(point(helper, sw, ControlCapability.SWITCH));
					AppSession stranger = new AppSession(visitor, laptop(helper, DESK), DeviceManagerApp.ID);
					dm().act(stranger, "open:" + srv.get().uuid(), Map.of());
					dm().act(stranger, "srv:expose:" + gen.get().uuid() + ":redstone", Map.of());
					check(helper, !stranger.feedbackOk() && server(helper).state().controls().size() == 3, "only the owner or an operator exposes");
					dm().act(admin.get(), "srv:done", Map.of());
				})
				// the owner's own laptop has VIEW without a grant, never CONTROL
				.thenExecute(control(helper, owner, DESK, srv, () -> point(helper, sw, ControlCapability.SWITCH), "on", before))
				.thenWaitUntil(outcome(helper, DESK, srv, before, ServiceWire.Code.DENIED, "view access only"))
				.thenExecute(() -> check(helper, !closed(helper), "nothing changed"))
				// the visitor asks; the owner allows VIEW
				.thenExecute(() -> laptop(helper, LAB).services().request(srv.get(), ServiceWire.Operation.ACCESS, 0))
				.thenWaitUntil(() -> check(helper, server(helper).state().access().request(lab.get().uuid()).isPresent(), "request recorded"))
				.thenExecute(() -> {
					dm().act(admin.get(), "srv:allow:" + lab.get().uuid(), Map.of());
					check(helper, server(helper).state().access().level(lab.get().uuid(), false) == AccessLevel.VIEW, "VIEW");
					theirs.set(new AppSession(visitor, laptop(helper, LAB), ServicesApp.ID));
					services().view(theirs.get());
					services().act(theirs.get(), "open:" + srv.get().uuid(), Map.of());
				})
				.thenWaitUntil(shows(helper, theirs, "Access view (allowed)"))
				.thenExecute(() -> {
					String page = text(services().view(theirs.get()));
					check(helper, page.contains("[Controls-]") && page.contains("Controls: not available (this laptop has view access).") && page.contains("[Status]"),
							"view-only page:\n" + page);
					services().act(theirs.get(), "controls", Map.of());
					check(helper, !theirs.get().feedbackOk(), "the Controls view needs control access");
				})
				.thenIdle(12)
				.thenExecute(control(helper, visitor, LAB, srv, () -> point(helper, sw, ControlCapability.SWITCH), "on", before))
				.thenWaitUntil(outcome(helper, LAB, srv, before, ServiceWire.Code.DENIED, "view access only"))
				.thenExecute(() -> {
					check(helper, !closed(helper), "VIEW cannot control");
					dm().act(admin.get(), "srv:control:" + lab.get().uuid(), Map.of());
					check(helper, server(helper).state().access().level(lab.get().uuid(), false) == AccessLevel.CONTROL, "CONTROL now");
				})
				.thenIdle(22)
				.thenExecute(() -> services().act(theirs.get(), "info", Map.of()))
				.thenWaitUntil(shows(helper, theirs, "Access control (allowed)"))
				.thenIdle(12)
				.thenExecute(() -> services().act(theirs.get(), "controls", Map.of()))
				.thenWaitUntil(shows(helper, theirs, "Updated "))
				.thenExecute(() -> {
					String page = text(services().view(theirs.get()));
					check(helper, page.contains("Switch Power Switch") && page.contains("Battery mode Battery") && page.contains("Generator Generator")
							&& page.contains("[On]") && page.contains("[Discharge]") && page.contains("[Disable]") && !page.contains("Only this laptop's owner"),
							"controls:\n" + page);
					// a player who does not own the laptop (and is no operator) cannot control through it
					AppSession guests = new AppSession(guest, laptop(helper, LAB), ServicesApp.ID);
					guests.select(theirs.get().selection());
					String guestPage = text(services().view(guests));
					check(helper, guestPage.contains("Only this laptop's owner or an operator can use controls through it.") && guestPage.contains("[On-]"),
							"guest page:\n" + guestPage);
					services().act(guests, "do:" + point(helper, sw, ControlCapability.SWITCH) + ":on", Map.of());
					check(helper, !guests.feedbackOk() && !laptop(helper, LAB).services().waiting(srv.get()), "the guest's control is not sent: " + guests.feedback());
					// a value the capability does not have, and a point not listed, are not sent
					services().act(theirs.get(), "do:" + point(helper, sw, ControlCapability.SWITCH) + ":enable", Map.of());
					check(helper, !theirs.get().feedbackOk(), "not a switch value");
					services().act(theirs.get(), "do:" + UUID.randomUUID() + ":on", Map.of());
					check(helper, !theirs.get().feedbackOk(), "not listed");
				})
				.thenIdle(12) // the view's own list request went out just now
				.thenExecute(() -> {
					// the owner of the laptop: sent, carried out by the switch's own operation
					services().act(theirs.get(), "do:" + point(helper, sw, ControlCapability.SWITCH) + ":on", Map.of());
					check(helper, theirs.get().feedbackOk() && theirs.get().feedback().isEmpty(), "sent: " + theirs.get().feedback());
					String pending = text(services().view(theirs.get()));
					check(helper, pending.contains("Waiting for the server: Switch Power Switch: On...") && pending.contains("[On-]"), "pending:\n" + pending);
				})
				.thenWaitUntil(shows(helper, theirs, "Done: switch turned on"))
				.thenExecute(() -> check(helper, closed(helper), "the switch is on"))
				.thenWaitUntil(shows(helper, theirs, "  on\n [On] [Off]")) // the list asked again after the operation shows the new state
				.thenExecute(() -> check(helper, text(services().view(theirs.get())).contains("Done: switch turned on"), "the outcome stays shown after the list refresh"))
				.thenIdle(22)
				.thenExecute(control(helper, visitor, LAB, srv, () -> point(helper, sw, ControlCapability.SWITCH), "enable", before))
				.thenWaitUntil(outcome(helper, LAB, srv, before, ServiceWire.Code.UNSUPPORTED, "not a value"))
				.thenIdle(12)
				.thenExecute(control(helper, visitor, LAB, srv, UUID::randomUUID, "on", before))
				.thenWaitUntil(outcome(helper, LAB, srv, before, ServiceWire.Code.NOT_EXPOSED, "not exposed"))
				.thenIdle(22)
				.thenExecute(control(helper, visitor, LAB, srv, () -> point(helper, bat, ControlCapability.BATTERY_MODE), "discharge", before))
				.thenWaitUntil(outcome(helper, LAB, srv, before, ServiceWire.Code.OK, "battery set to"))
				.thenExecute(() -> check(helper, mode(helper) == StorageMode.OUTPUT_ONLY, "battery discharge only: " + mode(helper)))
				.thenIdle(22)
				.thenExecute(control(helper, visitor, LAB, srv, () -> point(helper, gen, ControlCapability.GENERATOR), "disable", before))
				.thenWaitUntil(outcome(helper, LAB, srv, before, ServiceWire.Code.OK, "generator disabled"))
				.thenExecute(() -> {
					check(helper, !helper.getBlockEntity(GEN, GeneratorBlockEntity.class).isEnabled(), "generator disabled");
					// downgraded to VIEW: the next operation is refused
					dm().act(admin.get(), "srv:view:" + lab.get().uuid(), Map.of());
				})
				.thenIdle(22)
				.thenExecute(control(helper, visitor, LAB, srv, () -> point(helper, sw, ControlCapability.SWITCH), "off", before))
				.thenWaitUntil(outcome(helper, LAB, srv, before, ServiceWire.Code.DENIED, "view access only"))
				.thenExecute(() -> {
					check(helper, closed(helper), "a downgraded laptop changes nothing");
					dm().act(admin.get(), "srv:control:" + lab.get().uuid(), Map.of());
					// the point removed by the owner: refused at once
					dm().act(admin.get(), "srv:unexpose:" + point(helper, sw, ControlCapability.SWITCH), Map.of());
					check(helper, admin.get().feedbackOk(), "removed: " + admin.get().feedback());
				})
				.thenIdle(22)
				.thenExecute(control(helper, visitor, LAB, srv, swPoint::get, "off", before))
				.thenWaitUntil(outcome(helper, LAB, srv, before, ServiceWire.Code.NOT_EXPOSED, "not exposed"))
				.thenExecute(() -> {
					check(helper, closed(helper), "a removed point changes nothing");
					dm().act(admin.get(), "srv:revoke:" + lab.get().uuid(), Map.of());
				})
				.thenIdle(22)
				.thenExecute(control(helper, visitor, LAB, srv, () -> point(helper, bat, ControlCapability.BATTERY_MODE), "normal", before))
				.thenWaitUntil(outcome(helper, LAB, srv, before, ServiceWire.Code.DENIED, "no access"))
				.thenExecute(() -> {
					check(helper, mode(helper) == StorageMode.OUTPUT_ONLY, "a revoked laptop changes nothing");
					away(owner, visitor, guest);
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ targets, duplicates, limits

	@GameTest(maxTicks = 3000, environment = "nextech-gametest:isolated_control_targets")
	public void invalidTargetsAreRefusedAndARepeatedRequestRunsOnce(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		AtomicReference<DeviceId> lab = new AtomicReference<>();
		AtomicReference<DeviceId> srv = new AtomicReference<>();
		AtomicReference<DeviceId> sw = new AtomicReference<>();
		AtomicReference<DeviceId> bat = new AtomicReference<>();
		AtomicReference<DeviceId> bat2 = new AtomicReference<>();
		AtomicReference<DeviceId> far = new AtomicReference<>();
		AtomicReference<Optional<LaptopServices.Outcome>> before = new AtomicReference<>();
		AtomicLong done = new AtomicLong();
		AtomicReference<UUID> repeatId = new AtomicReference<>();
		ServerLevel level = helper.getLevel();
		BlockPos farPos = helper.absolutePos(SERVER).offset(120, 0, 0); // owned by the owner, beyond the server's 96 blocks
		layout(helper, me, me); // here the lab laptop is the owner's too (owner laptops get VIEW only; CONTROL is granted below)
		level.getChunk(farPos);
		level.setBlockAndUpdate(farPos, EnergyContent.POWER_SWITCH.defaultBlockState());
		if (level.getBlockEntity(farPos) instanceof DeviceHostBlockEntity h) {
			h.setPendingOwner(me);
		}
		helper.startSequence()
				.thenWaitUntil(bound(helper, LAB, lab))
				.thenWaitUntil(bound(helper, SERVER, srv))
				.thenWaitUntil(bound(helper, SWITCH, sw))
				.thenWaitUntil(bound(helper, BATTERY, bat))
				.thenWaitUntil(() -> {
					Optional<DeviceId> id = level.getBlockEntity(farPos) instanceof DeviceHostBlockEntity h ? h.deviceId() : Optional.empty();
					check(helper, id.isPresent(), "far switch bound");
					far.set(id.get());
				})
				.thenExecute(() -> CELLS.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, addressed(lab.get()) && addressed(srv.get()), "addressed"))
				.thenExecute(() -> {
					on(helper, LAB);
					check(helper, dev.nextech.mod.service.ServerControls.exposable(server(helper), far.get().uuid(), ControlCapability.SWITCH).isEmpty(),
							"a device beyond 96 blocks cannot be exposed");
					// set up directly: a CONTROL grant and exposures, also one beyond the scope (as if the switch had been moved away)
					ServiceAccess access = ServiceAccess.load(List.of(new ServiceAccess.Grant(lab.get().uuid(), "lab", AccessLevel.CONTROL)), List.of());
					server(helper).setState(server(helper).state().withAccess(access).withControls(List.of(
							new ControlPoint(new UUID(1, 1), sw.get().uuid(), ControlCapability.SWITCH, "Power Switch"),
							new ControlPoint(new UUID(1, 2), bat.get().uuid(), ControlCapability.BATTERY_MODE, "Battery"),
							new ControlPoint(new UUID(1, 3), far.get().uuid(), ControlCapability.SWITCH, "Far switch"))));
				})
				.thenWaitUntil(() -> check(helper, engine().route(lab.get(), srv.get()).reachable(), "route"))
				.thenExecute(control(helper, owner, LAB, srv, () -> new UUID(1, 3), "on", before))
				.thenWaitUntil(outcome(helper, LAB, srv, before, ServiceWire.Code.TARGET_INVALID, "scope"))
				.thenExecute(() -> devices().hostUnloaded(level, helper.getBlockEntity(SWITCH, DeviceHostBlockEntity.class)))
				.thenIdle(22)
				.thenExecute(control(helper, owner, LAB, srv, () -> new UUID(1, 1), "on", before))
				.thenWaitUntil(outcome(helper, LAB, srv, before, ServiceWire.Code.TARGET_UNAVAILABLE, "not loaded"))
				.thenExecute(() -> {
					check(helper, !helper.getBlockEntity(SWITCH, PowerSwitchBlockEntity.class).switchClosed(), "an unloaded switch is not touched");
					devices().queueHost(helper.getBlockEntity(SWITCH, DeviceHostBlockEntity.class));
					// the battery is replaced: the new one (a new id) must not inherit the exposure
					helper.setBlock(BATTERY, Blocks.AIR);
					owned(helper, BATTERY, EnergyContent.BATTERY, me);
				})
				.thenWaitUntil(bound(helper, BATTERY, bat2))
				.thenIdle(22)
				.thenExecute(control(helper, owner, LAB, srv, () -> new UUID(1, 2), "off", before))
				.thenWaitUntil(outcome(helper, LAB, srv, before, ServiceWire.Code.TARGET_INVALID, "gone"))
				.thenExecute(() -> check(helper, !bat2.get().equals(bat.get()) && helper.getBlockEntity(BATTERY, BatteryBlockEntity.class).mode() == StorageMode.BOTH,
						"the replacement battery is untouched"))
				// a request delivered twice runs once (the handler is called again with the same message, as a repeated delivery would)
				.thenWaitUntil(() -> check(helper, devices().liveHost(sw.get()).isPresent(), "switch loaded again"))
				.thenIdle(22)
				.thenExecute(() -> {
					done.set(server(helper).controlsDone());
					repeatId.set(UUID.randomUUID());
					deliver(helper, lab, srv, ServiceWire.control(repeatId.get(), new UUID(1, 1), "on"));
				})
				.thenExecute(() -> check(helper, server(helper).controlsDone() == done.get() + 1 && helper.getBlockEntity(SWITCH, PowerSwitchBlockEntity.class).switchClosed(),
						"carried out once"))
				.thenIdle(30)
				.thenExecute(() -> {
					dev.nextech.mod.content.energy.PowerSwitchBlock.setClosed(level, helper.absolutePos(SWITCH), false); // turned off by hand meanwhile
					deliver(helper, lab, srv, ServiceWire.control(repeatId.get(), new UUID(1, 1), "on"));
					check(helper, server(helper).controlsDone() == done.get() + 1 && !helper.getBlockEntity(SWITCH, PowerSwitchBlockEntity.class).switchClosed(),
							"the repeat got the same answer and turned nothing on again");
				})
				// a second operation within 20 ticks is rate limited (answered, not queued)
				.thenIdle(30)
				.thenExecute(control(helper, owner, LAB, srv, () -> new UUID(1, 1), "on", before))
				.thenWaitUntil(outcome(helper, LAB, srv, before, ServiceWire.Code.OK, "switch turned on"))
				.thenIdle(11)
				.thenExecute(control(helper, owner, LAB, srv, () -> new UUID(1, 1), "off", before))
				.thenWaitUntil(outcome(helper, LAB, srv, before, ServiceWire.Code.RATE_LIMITED, "try again"))
				.thenExecute(() -> {
					check(helper, helper.getBlockEntity(SWITCH, PowerSwitchBlockEntity.class).switchClosed(), "the limited operation did not run");
					level.setBlockAndUpdate(farPos, Blocks.AIR.defaultBlockState());
					away(owner);
				})
				.thenSucceed();
	}

	/** Delivers a message to the server's handler as the network engine would, from the lab laptop. */
	private static void deliver(GameTestHelper helper, AtomicReference<DeviceId> from, AtomicReference<DeviceId> to, String text) {
		Message m = new Message(1, from.get(), engine().info(from.get()).flatMap(NetworkDeviceInfo::address).orElseThrow(), to.get(),
				engine().info(to.get()).flatMap(NetworkDeviceInfo::address).orElseThrow(), ServerBlockEntity.SERVICE, MessagePayload.ofUtf8(text),
				helper.getLevel().getGameTime());
		server(helper).capabilities().get(NexTechCapabilities.MESSAGE_RECEIVER).orElseThrow().handlers().get(ServerBlockEntity.SERVICE).receive(m);
	}
}
