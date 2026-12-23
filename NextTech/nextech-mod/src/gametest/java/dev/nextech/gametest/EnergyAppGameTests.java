package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.network.LaptopBlockEntity;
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
 * The Energy laptop app: its figures are the energy world's own (node statuses and network reports),
 * its problems are ones the simulation shows, it lists only the laptop owner's devices, and an
 * unloaded device is shown as unloaded and counted nowhere.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class EnergyAppGameTests {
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

	private static long produced(DeviceId id) {
		return energy().node(id).map(n -> energy().status(n)).map(NodeStatus::produced).orElse(-1L);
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

	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_energy_app")
	public void theEnergyAppShowsTheGridAsTheSimulationHasIt(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		UUID me = owner.getUUID();
		BlockPos g1 = new BlockPos(1, 1, 1);
		BlockPos battery = new BlockPos(3, 1, 2);
		BlockPos lamp = new BlockPos(4, 1, 1);
		BlockPos g2 = new BlockPos(1, 1, 3); // disabled, with fuel
		BlockPos g3 = new BlockPos(5, 1, 3); // enabled, no fuel
		BlockPos solar = new BlockPos(1, 1, 5);
		BlockPos lamp2 = new BlockPos(2, 1, 5);
		BlockPos lamp3 = new BlockPos(4, 1, 5); // alone: nothing supplies it
		BlockPos router = new BlockPos(6, 1, 6); // alone: no power
		BlockPos sw = new BlockPos(6, 1, 4); // open
		BlockPos foreign = new BlockPos(7, 1, 1);
		BlockPos laptop = new BlockPos(0, 1, 7);
		AtomicReference<DeviceId> idG1 = new AtomicReference<>();
		AtomicReference<DeviceId> idG2 = new AtomicReference<>();
		AtomicReference<DeviceId> idSolar = new AtomicReference<>();
		AtomicReference<DeviceId> idLamp3 = new AtomicReference<>();
		AtomicReference<DeviceId> idForeign = new AtomicReference<>();
		AtomicReference<DeviceId> idBattery = new AtomicReference<>();
		helper.getLevel().setDayTime(6000); // noon for the solar panel
		owned(helper, g1, EnergyContent.GENERATOR, me);
		helper.getBlockEntity(g1, GeneratorBlockEntity.class).addFuel(1_000_000);
		owned(helper, new BlockPos(2, 1, 1), EnergyContent.COPPER_CABLE, me);
		owned(helper, new BlockPos(3, 1, 1), EnergyContent.COPPER_CABLE, me);
		owned(helper, battery, EnergyContent.BATTERY, me);
		owned(helper, lamp, EnergyContent.ELECTRIC_LAMP, me);
		owned(helper, g2, EnergyContent.GENERATOR, me);
		helper.getBlockEntity(g2, GeneratorBlockEntity.class).addFuel(500_000);
		owned(helper, g3, EnergyContent.GENERATOR, me);
		owned(helper, solar, EnergyContent.SOLAR_PANEL, me);
		owned(helper, lamp2, EnergyContent.ELECTRIC_LAMP, me);
		owned(helper, lamp3, EnergyContent.ELECTRIC_LAMP, me);
		owned(helper, router, NetworkContent.ROUTER, me);
		owned(helper, sw, EnergyContent.POWER_SWITCH, me);
		owned(helper, foreign, EnergyContent.GENERATOR, stranger.getUUID());
		owned(helper, laptop, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, g1, idG1))
				.thenWaitUntil(bound(helper, g2, idG2))
				.thenWaitUntil(bound(helper, solar, idSolar))
				.thenWaitUntil(bound(helper, lamp3, idLamp3))
				.thenWaitUntil(bound(helper, foreign, idForeign))
				.thenWaitUntil(bound(helper, battery, idBattery))
				.thenWaitUntil(bound(helper, laptop, new AtomicReference<>()))
				.thenExecute(() -> {
					helper.getBlockEntity(g2, GeneratorBlockEntity.class).setEnabled(false);
					((SimpleEnergyStorage) helper.getBlockEntity(battery, BatteryBlockEntity.class).capabilities()
							.get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow()).restore(40_000, 0);
				})
				.thenIdle(30)
				.thenExecute(() -> {
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					EnergySurvey s = EnergySurvey.of(lap);
					// totals are the nodes' own figures
					check(helper, s.production() == produced(idG1.get()) + produced(idSolar.get()) + produced(idG2.get()),
							"production is the sum of the nodes' own figures: " + s.production());
					check(helper, produced(idG1.get()) == 128, "the fuelled generator gives its full 128 FE/t (lamp + battery charging): " + produced(idG1.get()));
					check(helper, produced(idG2.get()) == 0, "the disabled generator produces nothing");
					check(helper, produced(idSolar.get()) > 0, "the solar panel produces at noon: " + produced(idSolar.get()));
					long batteryStored = helper.getBlockEntity(battery, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE)
							.orElseThrow().stored();
					check(helper, s.capacity() == BatteryBlockEntity.CAPACITY && s.stored() == batteryStored, "storage: " + s.stored() + "/" + s.capacity());
					check(helper, s.storageFlow() > 0, "the battery is charging: " + s.storageFlow());
					check(helper, s.entries().stream().noneMatch(e -> e.info().id().equals(idForeign.get())), "another player's generator is not listed");
					check(helper, s.unloaded() == 0 && s.notInGrid() == 0, "everything loaded and in the grid");
					String problems = s.problems().stream().map(p -> p.entry().map(e -> e.info().typeId().path() + ": ").orElse("") + p.text())
							.reduce("", (a, b) -> a + b + "\n");
					check(helper, problems.contains("generator: disabled") && problems.contains("generator: out of fuel")
							&& problems.contains("router: no power") && problems.contains("power_switch: open")
							&& problems.contains("electric_lamp: gets 0 of 32 FE/t") && problems.contains("short by 32 FE/t"),
							"the simulation's problems:\n" + problems);
					check(helper, !s.adequate(), "not adequately powered");

					// the app's pages
					LaptopApp app = LaptopApps.find(EnergyApp.ID).orElseThrow();
					AppSession mine = new AppSession(owner, lap, EnergyApp.ID);
					String overview = text(app.view(mine));
					check(helper, overview.contains("Production " + s.production() + " FE/t") && overview.contains("UNDERPOWERED")
							&& overview.contains("of 100k FE") && overview.contains("Grid networks"), "overview:\n" + overview);
					app.act(mine, "page:devices", Map.of());
					String list = text(app.view(mine));
					check(helper, list.contains("disabled, fuel") && list.contains("enabled, NO FUEL") && list.contains("daylight")
							&& list.contains("off: carries nothing") && list.contains("NO POWER") && !list.contains("Copper Cable"), "devices:\n" + list);
					app.act(mine, "device:" + idLamp3.get().uuid() + "|problems", Map.of());
					String detail = text(app.view(mine));
					check(helper, detail.contains("From this laptop") && detail.contains("blocks") && detail.contains("Problem gets 0 of 32 FE/t")
							&& detail.contains("in overworld"), "detail:\n" + detail);
					app.act(mine, "device:" + idForeign.get().uuid() + "|devices", Map.of());
					check(helper, !mine.feedbackOk(), "another player's device cannot be opened");
					app.act(mine, "device:" + UUID.randomUUID(), Map.of());
					check(helper, !mine.feedbackOk(), "a forged id cannot be opened");
					app.act(mine, "page:secret", Map.of());
					check(helper, !mine.feedbackOk(), "an unknown page is refused");
					// the stranger's laptop session shows the stranger's (here: only their generator)
					AppSession theirs = new AppSession(stranger, lap, EnergyApp.ID);
					app.act(theirs, "page:devices", Map.of());
					check(helper, text(app.view(theirs)).contains("disabled"), "the page shows the laptop owner's devices, read only, whoever looks");
					// refresh: the next view follows the world
					helper.getBlockEntity(g2, GeneratorBlockEntity.class).setEnabled(true);
				})
				.thenIdle(5)
				.thenExecute(() -> {
					EnergySurvey s = EnergySurvey.of(helper.getBlockEntity(laptop, LaptopBlockEntity.class));
					check(helper, s.problems().stream().noneMatch(p -> p.text().startsWith("disabled")), "enabled again: no longer a problem");
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 200, environment = "nextech-gametest:chunk_isolated_energy_app")
	public void anUnloadedBatteryIsShownAsUnloadedAndNotCounted(GameTestHelper helper) {
		UUID me = UUID.randomUUID();
		BlockPos battery = new BlockPos(2, 1, 2);
		BlockPos laptop = new BlockPos(2, 1, 4);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<LaptopBlockEntity> lap = new AtomicReference<>();
		owned(helper, battery, EnergyContent.BATTERY, me);
		owned(helper, laptop, NetworkContent.LAPTOP, me);
		helper.startSequence()
				.thenWaitUntil(bound(helper, battery, b))
				.thenWaitUntil(bound(helper, laptop, new AtomicReference<>()))
				.thenWaitUntil(() -> check(helper, devices().find(b.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)), "active"))
				.thenIdle(3)
				.thenExecute(() -> {
					lap.set(helper.getBlockEntity(laptop, LaptopBlockEntity.class));
					check(helper, EnergySurvey.of(lap.get()).capacity() == BatteryBlockEntity.CAPACITY, "counted while loaded");
					devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(battery)));
				})
				.thenExecuteAfter(1, () -> {
					EnergySurvey s = EnergySurvey.of(lap.get());
					check(helper, s.unloaded() >= 1 && s.capacity() == 0, "unloaded: listed, counted nowhere: " + s.unloaded() + ", " + s.capacity());
					LaptopApp app = LaptopApps.find(EnergyApp.ID).orElseThrow();
					AppSession session = new AppSession(helper.makeMockServerPlayerInLevel(), lap.get(), EnergyApp.ID);
					app.act(session, "page:devices", Map.of());
					String list = text(app.view(session));
					check(helper, list.contains("unloaded (not checked)") && !list.contains("NO POWER"), "shown as unloaded:\n" + list);
					check(helper, devices().find(b.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "not loaded for it");
					devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(battery)));
				})
				.thenWaitUntil(() -> check(helper, devices().find(b.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)), "back"))
				.thenSucceed();
	}
}
