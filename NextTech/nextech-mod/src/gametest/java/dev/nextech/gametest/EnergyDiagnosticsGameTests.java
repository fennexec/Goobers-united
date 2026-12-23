package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.core.energy.NetworkReport;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.EnergyDiagnostics;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.PowerSwitchBlock;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.EnergyApp;
import dev.nextech.mod.laptop.EnergySurvey;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Energy connectivity diagnostics: read from the energy world's own links and network ids, shown in
 * the Energy app (device connection, grid page, causes in Problems, isolated cable runs).
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class EnergyDiagnosticsGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static DeviceManager devices() {
		return NexTechRuntime.devices().orElseThrow();
	}

	private static EnergyWorld energy() {
		return NexTechRuntime.energy().orElseThrow();
	}

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = helper.getBlockEntity(relative, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent(), "host at " + relative + " not bound yet");
			out.set(id.get());
		};
	}

	private static void owned(GameTestHelper helper, BlockPos pos, Block block, UUID owner) {
		helper.setBlock(pos, block);
		helper.getBlockEntity(pos, DeviceHostBlockEntity.class).setPendingOwner(owner);
	}

	private static void generator(GameTestHelper helper, BlockPos pos, UUID owner, long fuel) {
		owned(helper, pos, EnergyContent.GENERATOR, owner);
		if (fuel > 0) {
			helper.getBlockEntity(pos, GeneratorBlockEntity.class).addFuel(fuel);
		}
	}

	private static String text(AppView view) {
		StringBuilder out = new StringBuilder(view.title()).append('\n');
		for (AppView.Line line : view.lines()) {
			line.spans().forEach(s -> out.append(s.text()));
			line.buttons().forEach(b -> out.append(" [").append(b.label()).append(']'));
			out.append('\n');
		}
		return out.toString();
	}

	private static EnergyDiagnostics.Trace trace(GameTestHelper helper, BlockPos pos) {
		EnergyWorld.Node n = energy().nodeAt(helper.getLevel(), helper.absolutePos(pos)).orElseThrow(() -> new AssertionError("no node at " + pos));
		return EnergyDiagnostics.trace(energy(), n);
	}

	private static int network(GameTestHelper helper, BlockPos pos) {
		return energy().nodeAt(helper.getLevel(), helper.absolutePos(pos)).map(energy()::networkOf).orElse(-2);
	}

	private static String problems(EnergySurvey s) {
		StringBuilder out = new StringBuilder();
		s.problems().forEach(p -> out.append(p.entry().map(e -> e.info().typeId().path() + " " + e.info().location().x() + "," + e.info().location().z()
				+ ": ").orElse("")).append(p.text()).append('\n'));
		return out.toString();
	}

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_energy_diagnostics")
	public void connectivityIsDiagnosedFromTheGridsOwnTopology(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		// z=0: G1 -> 4 cables -> lamp, and a lamp on each cable: 5 x 32 FE/t wanted, 128 made (not enough generation)
		BlockPos g1 = new BlockPos(0, 1, 0);
		BlockPos lamp1 = new BlockPos(5, 1, 0);
		// isolated cable run
		BlockPos iso1 = new BlockPos(7, 1, 0);
		BlockPos iso2 = new BlockPos(7, 1, 1);
		// z=2: G2 -> cable -> OPEN switch -> cable -> lamp
		BlockPos g2 = new BlockPos(0, 1, 2);
		BlockPos sw = new BlockPos(2, 1, 2);
		BlockPos lamp2 = new BlockPos(4, 1, 2);
		// z=4: G3 -> cable -> TRIPPED breaker -> cable -> router
		BlockPos g3 = new BlockPos(0, 1, 4);
		BlockPos breaker = new BlockPos(2, 1, 4);
		BlockPos router = new BlockPos(4, 1, 4);
		// z=6: the stranger's generator -> cable -> lamp (supplied, the source not named); a lamp alone
		BlockPos g4 = new BlockPos(0, 1, 6);
		BlockPos lamp3 = new BlockPos(2, 1, 6);
		BlockPos lone = new BlockPos(5, 1, 6);
		// y=4, z=6: a generator without fuel -> cable -> lamp (connected, but its source gives nothing)
		BlockPos g5 = new BlockPos(0, 4, 6);
		BlockPos lamp5 = new BlockPos(2, 4, 6);
		BlockPos laptop = new BlockPos(7, 1, 7);
		AtomicReference<DeviceId> idLamp2 = new AtomicReference<>();
		AtomicReference<DeviceId> idRouter = new AtomicReference<>();
		AtomicReference<DeviceId> idBreaker = new AtomicReference<>();
		AtomicReference<DeviceId> idLone = new AtomicReference<>();
		AtomicReference<DeviceId> idG4 = new AtomicReference<>();
		AtomicReference<DeviceId> idLamp1 = new AtomicReference<>();
		generator(helper, g1, me, 1_000_000);
		for (int x = 1; x <= 4; x++) {
			owned(helper, new BlockPos(x, 1, 0), EnergyContent.COPPER_CABLE, me);
			owned(helper, new BlockPos(x, 2, 0), EnergyContent.ELECTRIC_LAMP, me);
		}
		owned(helper, lamp1, EnergyContent.ELECTRIC_LAMP, me);
		owned(helper, iso1, EnergyContent.COPPER_CABLE, me);
		owned(helper, iso2, EnergyContent.COPPER_CABLE, me);
		generator(helper, g2, me, 1_000_000);
		owned(helper, new BlockPos(1, 1, 2), EnergyContent.COPPER_CABLE, me);
		owned(helper, sw, EnergyContent.POWER_SWITCH, me); // placed open
		owned(helper, new BlockPos(3, 1, 2), EnergyContent.COPPER_CABLE, me);
		owned(helper, lamp2, EnergyContent.ELECTRIC_LAMP, me);
		generator(helper, g3, me, 1_000_000);
		owned(helper, new BlockPos(1, 1, 4), EnergyContent.COPPER_CABLE, me);
		owned(helper, breaker, EnergyContent.CIRCUIT_BREAKER, me);
		owned(helper, new BlockPos(3, 1, 4), EnergyContent.COPPER_CABLE, me);
		owned(helper, router, NetworkContent.ROUTER, me);
		generator(helper, g4, stranger.getUUID(), 1_000_000);
		owned(helper, new BlockPos(1, 1, 6), EnergyContent.COPPER_CABLE, me);
		owned(helper, lamp3, EnergyContent.ELECTRIC_LAMP, me);
		owned(helper, lone, EnergyContent.ELECTRIC_LAMP, me);
		generator(helper, g5, me, 0);
		owned(helper, new BlockPos(1, 4, 6), EnergyContent.COPPER_CABLE, me);
		owned(helper, lamp5, EnergyContent.ELECTRIC_LAMP, me);
		owned(helper, laptop, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, lamp2, idLamp2))
				.thenWaitUntil(bound(helper, router, idRouter))
				.thenWaitUntil(bound(helper, breaker, idBreaker))
				.thenWaitUntil(bound(helper, lone, idLone))
				.thenWaitUntil(bound(helper, g4, idG4))
				.thenWaitUntil(bound(helper, lamp1, idLamp1))
				.thenWaitUntil(bound(helper, laptop, new AtomicReference<>()))
				.thenWaitUntil(bound(helper, lamp5, new AtomicReference<>()))
				.thenExecute(() -> check(helper, energy().tripBreaker(idBreaker.get()) == EnergyWorld.ActionResult.DONE, "the breaker trips"))
				.thenIdle(20)
				.thenExecute(() -> {
					// 1. a connected device reports its actual network: the walk's network is the grid's
					EnergyDiagnostics.Trace t1 = trace(helper, lamp1);
					check(helper, t1.network() == network(helper, lamp1) && t1.network() >= 0 && t1.network() == network(helper, g1),
							"the lamp's network is the generator's: " + t1.network());
					check(helper, t1.supplied() && t1.cablesToSupply() == 4 && t1.cables() == 4, "source 4 cables away: " + t1.cablesToSupply());
					// 2. an isolated cable run
					EnergyDiagnostics.Trace iso = trace(helper, iso1);
					check(helper, !iso.hasDevices() && iso.cables() == 2 && !iso.supplied(), "the isolated run: 2 cables, no device");
					// 3. a device outside any network
					EnergyDiagnostics.Trace alone = trace(helper, lone);
					check(helper, alone.links() == 0 && alone.edge().isEmpty() && !alone.supplied(), "the lone lamp touches nothing");
					// 4. open switch: the lamp beyond it is cut off from G2 by it
					EnergyDiagnostics.Trace t2 = trace(helper, lamp2);
					check(helper, !t2.supplied() && t2.cutBy().map(n -> n.pos().equals(helper.absolutePos(sw))).orElse(false)
							&& t2.beyond().map(n -> n.pos().equals(helper.absolutePos(g2))).orElse(false), "cut off from G2 by the switch");
					check(helper, network(helper, sw) == -1 && EnergyDiagnostics.sides(energy(), energy().nodeAt(helper.getLevel(),
							helper.absolutePos(sw)).orElseThrow()).size() == 2, "the open switch is in no network, between two");
					// 5. tripped breaker
					EnergyDiagnostics.Trace t3 = trace(helper, router);
					check(helper, t3.cutBy().map(n -> n.pos().equals(helper.absolutePos(breaker))).orElse(false), "cut off by the breaker");
					check(helper, !helper.getBlockEntity(router, NetworkBlockEntity.class).hasPower(), "and the router is offline");

					EnergySurvey s = EnergySurvey.of(helper.getBlockEntity(laptop, LaptopBlockEntity.class));
					String p = problems(s);
					// 6. not enough generation vs cut off vs no source vs a source that gives nothing
					check(helper, p.contains("electric_lamp " + at(helper, lamp1) + ": gets") && p.contains("its grid's supply is all used (not enough generation)"),
							"insufficient generation:\n" + p);
					check(helper, p.contains("cut off from Generator " + helper.absolutePos(g2).getX()) && p.contains("by the open Power Switch"),
							"the open switch:\n" + p);
					check(helper, p.contains("router " + at(helper, router) + ": no power: offline on the network") && p.contains("by the tripped Circuit Breaker"),
							"infrastructure offline by the breaker:\n" + p);
					check(helper, p.contains("nothing is connected to it"), "the lone lamp:\n" + p);
					check(helper, p.contains("its grid's sources give nothing now"), "the unfuelled generator's lamp:\n" + p);
					// 8. the grid page's figures are the network report's
					LaptopApp app = LaptopApps.find(EnergyApp.ID).orElseThrow();
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					AppSession mine = new AppSession(owner, lap, EnergyApp.ID);
					app.act(mine, "grid:" + idLamp1.get().uuid() + "|devices", Map.of());
					String grid = text(app.view(mine));
					NetworkReport r = energy().networkReport(t1.network()).orElseThrow();
					check(helper, grid.contains("Grid #" + t1.network()) && grid.contains("fed by Generator")
							&& grid.contains("Makes " + r.produced() + " FE/t") && grid.contains("uses " + r.consumed() + " of " + r.requested() + " FE/t")
							&& grid.contains("6 devices (6 this laptop's), 4 cables") && grid.contains("Not getting enough"), "the grid page:\n" + grid);
					// the List: no hidden cables, not even an isolated run (they have no owner; the analyzer shows it, below)
					app.act(mine, "page:devices", Map.of());
					String list = text(app.view(mine));
					check(helper, !list.contains("Isolated cable run") && !list.contains("Copper Cable"), "the list:\n" + list);
					// the device page: the lamp behind the open switch
					app.act(mine, "device:" + idLamp2.get().uuid() + "|problems", Map.of());
					String d2 = text(app.view(mine));
					check(helper, d2.contains("Connection 1 side connected") && d2.contains("cut off from Generator") && d2.contains("[Grid]"),
							"the lamp's connection:\n" + d2);
					// the breaker's page: it separates two grids, one with a source and one without
					app.act(mine, "device:" + idBreaker.get().uuid() + "|devices", Map.of());
					String db = text(app.view(mine));
					check(helper, db.contains("tripped: it separates grid #") && db.contains("with a power source") && db.contains("NO power source: cut off"),
							"the breaker's page:\n" + db);
					// 9. another player's generator: the source is described, not named or placed
					app.act(mine, "device:" + lamp3Id(helper, lamp3) + "|devices", Map.of());
					String d3 = text(app.view(mine));
					check(helper, d3.contains("Source another player's generator") && !d3.contains("Generator " + helper.absolutePos(g4).getX() + " "),
							"the stranger's generator stays private:\n" + d3);
					// 10. forged and foreign ids: refused
					app.act(mine, "grid:" + UUID.randomUUID() + "|devices", Map.of());
					check(helper, !mine.feedbackOk(), "a forged id is refused");
					app.act(mine, "grid:" + idG4.get().uuid() + "|devices", Map.of());
					check(helper, !mine.feedbackOk(), "another player's device is refused");
					// the Network Analyzer's energy line: the same walk, the viewer's privacy
					EnergyWorld.Node n2 = energy().nodeAt(helper.getLevel(), helper.absolutePos(lamp2)).orElseThrow();
					String a2 = dev.nextech.mod.content.network.NetworkAnalyzerItem.energyLine(energy(), n2, owner);
					check(helper, a2.contains("cut off from generator at " + helper.absolutePos(g2).getX()) && a2.contains("by the open power switch at"),
							"the analyzer on the lamp: " + a2);
					EnergyWorld.Node n3 = energy().nodeAt(helper.getLevel(), helper.absolutePos(lamp3)).orElseThrow();
					check(helper, dev.nextech.mod.content.network.NetworkAnalyzerItem.energyLine(energy(), n3, owner).contains("source another player's generator"),
							"the owner does not see the stranger's generator's place");
					check(helper, dev.nextech.mod.content.network.NetworkAnalyzerItem.energyLine(energy(), n3, stranger)
							.contains("source generator at " + helper.absolutePos(g4).getX()), "the stranger sees their own");
					EnergyWorld.Node ni = energy().nodeAt(helper.getLevel(), helper.absolutePos(iso1)).orElseThrow();
					check(helper, dev.nextech.mod.content.network.NetworkAnalyzerItem.energyLine(energy(), ni, owner).startsWith("isolated cable run"),
							"the analyzer on the isolated run");
					EnergyWorld.Node ns = energy().nodeAt(helper.getLevel(), helper.absolutePos(sw)).orElseThrow();
					check(helper, dev.nextech.mod.content.network.NetworkAnalyzerItem.energyLine(energy(), ns, owner).startsWith("open: it separates grid #"),
							"the analyzer on the switch");
					// 11. topology changes: close the switch, reset the breaker
					PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(sw), true);
					check(helper, energy().resetBreaker(idBreaker.get()) == EnergyWorld.ActionResult.DONE, "reset");
				})
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(router, NetworkBlockEntity.class).hasPower(), "the router is powered again"))
				.thenExecute(() -> {
					EnergyDiagnostics.Trace t2 = trace(helper, lamp2);
					check(helper, t2.supplied() && t2.cutBy().isEmpty() && t2.network() == network(helper, g2), "closed: the lamp is on G2's grid");
					check(helper, trace(helper, router).supplied(), "reset: the router's grid has its source");
					String p = problems(EnergySurvey.of(helper.getBlockEntity(laptop, LaptopBlockEntity.class)));
					check(helper, !p.contains("by the open") && !p.contains("by the tripped") && !p.contains("router"), "no interruption left:\n" + p);
				})
				.thenSucceed();
	}

	private static String at(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		return p.getX() + "," + p.getZ();
	}

	private static String lamp3Id(GameTestHelper helper, BlockPos lamp3) {
		return helper.getBlockEntity(lamp3, DeviceHostBlockEntity.class).deviceId().orElseThrow().uuid().toString();
	}

	@GameTest(maxTicks = 300, environment = "nextech-gametest:chunk_isolated_energy_diagnostics")
	public void anUnloadedNeighbourIsUnknownNotDisconnected(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		// the lamp at the east edge of a chunk; the cable and generator just across the border
		int dx = 0;
		while ((helper.absolutePos(new BlockPos(dx, 1, 1)).getX() & 15) != 15) {
			dx++;
		}
		int dz = 0;
		while ((helper.absolutePos(new BlockPos(0, 1, dz)).getZ() & 15) != 4) {
			dz++;
		}
		BlockPos lamp = new BlockPos(dx, 1, dz);
		BlockPos conductor = lamp.east();
		BlockPos gen = lamp.east(2);
		BlockPos laptop = lamp.west(3);
		AtomicReference<DeviceId> l = new AtomicReference<>();
		AtomicReference<DeviceId> c = new AtomicReference<>();
		generator(helper, gen, me, 1_000_000);
		owned(helper, conductor, EnergyContent.POWER_SWITCH, me);
		PowerSwitchBlock.setClosed(helper.getLevel(), helper.absolutePos(conductor), true);
		owned(helper, lamp, EnergyContent.ELECTRIC_LAMP, me);
		owned(helper, laptop, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, lamp, l))
				.thenWaitUntil(bound(helper, conductor, c))
				.thenWaitUntil(bound(helper, laptop, new AtomicReference<>()))
				.thenWaitUntil(() -> check(helper, trace(helper, lamp).supplied(), "loaded: supplied"))
				// the cable's chunk unloads (the registry's hook): the conductor and generator go dormant, the lamp stays
				.thenExecute(() -> devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(conductor))))
				.thenWaitUntil(() -> check(helper, devices().find(c.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT))
						&& energy().nodeAt(helper.getLevel(), helper.absolutePos(conductor)).isEmpty(), "the conductor is dormant, no node"))
				.thenIdle(3)
				.thenExecute(() -> {
					EnergyDiagnostics.Trace t = trace(helper, lamp);
					check(helper, t.links() == 0 && t.edge().map(p -> p.equals(helper.absolutePos(conductor))).orElse(false),
							"no link, but the face is marked unknown, at the cable: " + t.edge());
					EnergySurvey s = EnergySurvey.of(helper.getBlockEntity(laptop, LaptopBlockEntity.class));
					String p = problems(s);
					check(helper, !p.contains("nothing is connected") && p.contains("no power source in the loaded part of its grid (it reaches an unloaded area"),
							"unloaded is not disconnected:\n" + p);
					LaptopApp app = LaptopApps.find(EnergyApp.ID).orElseThrow();
					AppSession session = new AppSession(owner, helper.getBlockEntity(laptop, LaptopBlockEntity.class), EnergyApp.ID);
					app.act(session, "device:" + l.get().uuid() + "|devices", Map.of());
					String d = text(app.view(session));
					check(helper, !d.contains("not connected") && d.contains("unloaded area"), "the lamp's page:\n" + d);
					app.act(session, "device:" + c.get().uuid() + "|devices", Map.of());
					String dc = text(app.view(session));
					check(helper, dc.contains("Its chunk is not loaded") && !dc.contains("not connected") && !dc.contains("Connection"), "the cable's page:\n" + dc);
					app.act(session, "grid:" + c.get().uuid() + "|devices", Map.of());
					check(helper, text(app.view(session)).contains("It is not in a grid network now."), "no grid claimed for an unloaded device");
					check(helper, devices().find(c.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "nothing was loaded for it");
					devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(conductor)));
				})
				.thenWaitUntil(() -> check(helper, trace(helper, lamp).supplied(), "reloaded: supplied again"))
				.thenSucceed();
	}
}
