package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceInfo;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.LanGroupInfo;
import dev.nextech.api.network.LanGroupMode;
import dev.nextech.api.network.LanGroupRef;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.WirelessNetworkConfig;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import dev.nextech.mod.laptop.NetworkConfigApp;
import dev.nextech.mod.laptop.PowerMonitorApp;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The laptop's applications against a real world: the Power Monitor's figures are the grid's, and
 * Network Config changes routers and access points in the engine, for their owner only.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class LaptopAppGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static NetworkEngine engine() {
		return NexTechRuntime.network().orElseThrow().engine();
	}

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = helper.getBlockEntity(relative, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent(), "host at " + relative + " not bound yet");
			out.set(id.get());
		};
	}

	/** Places a block owned by a player. */
	private static void owned(GameTestHelper helper, BlockPos pos, Block block, UUID owner) {
		helper.setBlock(pos, block);
		helper.getBlockEntity(pos, DeviceHostBlockEntity.class).setPendingOwner(owner);
	}

	private static void cell(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		CableService.Result result = NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(helper.getLevel())
				.place(new CablePos(p.getX(), p.getY(), p.getZ()), null);
		check(helper, result.done(), "cable at " + relative + ": " + result.message());
	}

	private static void uncell(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		NexTechRuntime.network().flatMap(NetworkWorld::cables).orElseThrow().service(helper.getLevel())
				.remove(new CablePos(p.getX(), p.getY(), p.getZ()));
	}

	private static String text(AppView view) {
		StringBuilder out = new StringBuilder();
		for (AppView.Line line : view.lines()) {
			line.spans().forEach(s -> out.append(s.text()));
			line.buttons().forEach(b -> out.append(" [").append(b.label()).append(b.enabled() ? "" : " (off)").append(']'));
			out.append('\n');
		}
		return out.toString();
	}

	private static LaptopApp app(String id) {
		return LaptopApps.find(id).orElseThrow();
	}

	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_apps")
	public void powerMonitorShowsTheGridsOwnFigures(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		BlockPos laptop = new BlockPos(1, 1, 1);
		BlockPos generator = new BlockPos(3, 1, 1);
		BlockPos battery = new BlockPos(5, 1, 1);
		BlockPos router = new BlockPos(3, 2, 1);
		BlockPos terminal = new BlockPos(6, 1, 4);
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<DeviceId> r = new AtomicReference<>();
		AtomicReference<DeviceId> t = new AtomicReference<>();
		owned(helper, laptop, NetworkContent.LAPTOP, owner.getUUID());
		owned(helper, generator, EnergyContent.GENERATOR, owner.getUUID());
		helper.getBlockEntity(generator, GeneratorBlockEntity.class).addFuel(1_000_000);
		helper.setBlock(new BlockPos(4, 1, 1), EnergyContent.COPPER_CABLE);
		owned(helper, battery, EnergyContent.BATTERY, owner.getUUID());
		owned(helper, router, NetworkContent.ROUTER, owner.getUUID()); // on the generator: powered
		owned(helper, terminal, NetworkContent.TERMINAL, owner.getUUID()); // nothing powers it
		helper.startSequence()
				.thenWaitUntil(bound(helper, laptop, l))
				.thenWaitUntil(bound(helper, router, r))
				.thenWaitUntil(bound(helper, terminal, t))
				.thenWaitUntil(() -> check(helper, NexTechRuntime.devices().orElseThrow().find(r.get()).flatMap(d -> d.owner())
						.equals(Optional.of(owner.getUUID())), "owned"))
				.thenIdle(10)
				.thenExecute(() -> {
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					lap.setCharge(LaptopBlockEntity.CAPACITY);
					check(helper, lap.switchOn(), "the laptop starts");
					PowerMonitorApp monitor = (PowerMonitorApp) app(PowerMonitorApp.ID);
					AppSession session = new AppSession(owner, lap, PowerMonitorApp.ID);
					PowerMonitorApp.Totals totals = monitor.totals(session);
					String shown = text(monitor.view(session));
					// the generator feeds the router (8 FE/t) and charges the battery: exactly what the grid took from it
					check(helper, totals.generated() >= 8 && totals.used() >= 8, "generation and use come from the grid: " + totals);
					check(helper, totals.capacity() == BatteryBlockEntity.CAPACITY, "one battery: " + totals);
					check(helper, totals.unpowered() == 1, "the terminal is the one unpowered device: " + totals + "\n" + shown);
					check(helper, shown.contains("Generator") && shown.contains("fuel") && shown.contains("Battery")
							&& shown.contains("Router") && shown.contains("8/8 FE/t"), "the lists name the devices:\n" + shown);
					check(helper, shown.contains("Terminal") && shown.contains("no power: offline (needs 1 FE/t)"),
							"the problem names the terminal and why:\n" + shown);
					check(helper, !shown.contains("unloaded"), "nothing here is unloaded:\n" + shown);
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_apps")
	public void networkConfigChangesRoutersAndAccessPointsForTheirOwnerOnly(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		BlockPos laptop = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos ap = new BlockPos(3, 3, 1);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(3, 2, 1));
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<DeviceId> r = new AtomicReference<>();
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<AppSession> mine = new AtomicReference<>();
		AtomicReference<AppSession> theirs = new AtomicReference<>();
		owned(helper, laptop, NetworkContent.LAPTOP, owner.getUUID());
		TestPower.generator(helper, router.below());
		owned(helper, router, NetworkContent.ROUTER, owner.getUUID());
		TestPower.generator(helper, ap.above());
		owned(helper, ap, NetworkContent.ACCESS_POINT, owner.getUUID());
		LaptopApp config = app(NetworkConfigApp.ID);
		helper.startSequence()
				.thenWaitUntil(bound(helper, laptop, l))
				.thenWaitUntil(bound(helper, router, r))
				.thenWaitUntil(bound(helper, ap, a))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(r.get()) && engine().isRegistered(a.get()), "admitted"))
				.thenExecute(() -> cells.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, engine().info(l.get()).flatMap(NetworkDeviceInfo::address).isPresent()
						&& engine().interfaceInfo(new InterfaceRef(a.get(), 1)).flatMap(InterfaceInfo::wireless).isPresent(), "laptop addressed, AP named"))
				.thenExecute(() -> {
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					lap.setCharge(LaptopBlockEntity.CAPACITY);
					check(helper, lap.switchOn(), "the laptop starts");
					mine.set(new AppSession(owner, lap, NetworkConfigApp.ID));
					theirs.set(new AppSession(stranger, lap, NetworkConfigApp.ID));
					String list = text(config.view(mine.get()));
					check(helper, list.contains("Router") && list.contains("Access Point") && list.contains("reachable"), "both listed:\n" + list);

					// a forged id is refused
					config.act(theirs.get(), "open:" + UUID.randomUUID(), Map.of());
					check(helper, theirs.get().selection() == null && !theirs.get().feedbackOk(), "an unknown device cannot be opened");

					// router: the owner changes the north face (no cable there; the laptop is on the west face)
					config.act(mine.get(), "open:" + r.get().uuid(), Map.of());
					check(helper, text(config.view(mine.get())).contains("Faces"), "router page:\n" + text(config.view(mine.get())));
					config.act(mine.get(), "face:2:transit", Map.of());
					check(helper, mine.get().feedbackOk(), "transit: " + mine.get().feedback());
					check(helper, lan(r.get(), 2).mode() == LanGroupMode.TRANSIT, "the engine has the north face as transit");
					config.act(mine.get(), "face:2:subnet", Map.of("subnet", "10.77.0.0/24"));
					check(helper, mine.get().feedbackOk() && lan(r.get(), 2).subnet().map(Object::toString).equals(Optional.of("10.77.0.0/24")),
							"a typed subnet is set: " + mine.get().feedback() + " " + lan(r.get(), 2));
					config.act(mine.get(), "face:2:subnet", Map.of("subnet", "not a subnet"));
					check(helper, !mine.get().feedbackOk() && lan(r.get(), 2).subnet().map(Object::toString).equals(Optional.of("10.77.0.0/24")),
							"a bad subnet is refused and changes nothing: " + mine.get().feedback());
					config.act(mine.get(), "face:9:auto", Map.of());
					check(helper, !mine.get().feedbackOk(), "an unknown face is refused");

					// the stranger may look but not change
					config.act(theirs.get(), "open:" + r.get().uuid(), Map.of());
					check(helper, text(config.view(theirs.get())).contains("Read only"), "read only for others");
					config.act(theirs.get(), "face:2:auto", Map.of());
					check(helper, !theirs.get().feedbackOk() && theirs.get().feedback().startsWith("Only the owner or an operator"),
							"refused: " + theirs.get().feedback());
					check(helper, !lan(r.get(), 2).automaticSubnet(), "and nothing changed");
					config.act(mine.get(), "face:2:auto", Map.of());
					check(helper, lan(r.get(), 2).automaticSubnet() && lan(r.get(), 2).mode() == LanGroupMode.SUBNET, "back to automatic");

					// access point
					config.act(mine.get(), "back", Map.of());
					config.act(mine.get(), "open:" + a.get().uuid(), Map.of());
					config.act(mine.get(), "ap:rename", Map.of("name", "Workshop"));
					check(helper, wifi(a.get()).name().equals("Workshop") && wifi(a.get()).key().isEmpty(), "renamed: " + mine.get().feedback());
					config.act(mine.get(), "ap:key", Map.of("key", "copper"));
					check(helper, wifi(a.get()).key().equals(Optional.of("copper")) && wifi(a.get()).name().equals("Workshop"), "secured, name kept");
					config.act(mine.get(), "ap:rename", Map.of("name", "Lab"));
					check(helper, wifi(a.get()).name().equals("Lab") && wifi(a.get()).key().equals(Optional.of("copper")), "renamed, key kept");
					config.act(mine.get(), "ap:range", Map.of("range", "100"));
					check(helper, NexTechRuntime.network().flatMap(NetworkWorld::blocks).orElseThrow().range(a.get()) == 100, "range set");
					config.act(mine.get(), "ap:range", Map.of("range", "5000"));
					check(helper, !mine.get().feedbackOk(), "an impossible range is refused");
					config.act(theirs.get(), "back", Map.of());
					config.act(theirs.get(), "open:" + a.get().uuid(), Map.of());
					config.act(theirs.get(), "ap:open", Map.of());
					check(helper, !theirs.get().feedbackOk() && wifi(a.get()).key().isPresent(), "the stranger cannot remove the key");
					config.act(mine.get(), "ap:open", Map.of());
					check(helper, wifi(a.get()).key().isEmpty() && wifi(a.get()).name().equals("Lab"), "the owner can");

					// no power, no remote configuration
					config.act(mine.get(), "back", Map.of());
					config.act(mine.get(), "open:" + r.get().uuid(), Map.of());
					helper.setBlock(router.below(), Blocks.AIR);
				})
				.thenWaitUntil(() -> check(helper, !engine().info(r.get()).map(NetworkDeviceInfo::online).orElse(true), "the router lost power"))
				.thenExecute(() -> {
					config.act(mine.get(), "face:2:transit", Map.of());
					check(helper, !mine.get().feedbackOk() && lan(r.get(), 2).mode() == LanGroupMode.SUBNET,
							"an unpowered router cannot be changed: " + mine.get().feedback());
					String list = text(config.view(mine.get()));
					check(helper, list.contains("NO POWER"), "and shows it:\n" + list);
					cells.forEach(c -> uncell(helper, c));
				})
				.thenSucceed();
	}

	private static LanGroupInfo lan(DeviceId router, int group) {
		return engine().lanGroup(new LanGroupRef(router, group)).orElseThrow();
	}

	private static WirelessNetworkConfig wifi(DeviceId ap) {
		return engine().interfaceInfo(new InterfaceRef(ap, 1)).flatMap(InterfaceInfo::wireless).orElseThrow();
	}
}
