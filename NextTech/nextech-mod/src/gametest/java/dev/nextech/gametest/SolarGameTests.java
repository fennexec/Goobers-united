package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.energy.ElectricLampBlock;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.SolarPanelBlock;
import dev.nextech.mod.content.energy.SolarPanelBlockEntity;
import dev.nextech.mod.content.energy.SolarSlope;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkBlock;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Solar panels under a pinned sky (each test environment sets the time and weather): output
 * follows daylight, a roof stops it, and solar power alone runs a small network with a laptop by
 * day but not at night.
 */
public final class SolarGameTests {
	private static final BlockPos PANEL = new BlockPos(1, 1, 1);
	private static final BlockPos LAMP = new BlockPos(3, 1, 1);

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static SolarPanelBlockEntity panel(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockEntity(pos, SolarPanelBlockEntity.class);
	}

	/**
	 * Sets the sky for this test directly (time, weather and the rain and thunder levels, which
	 * vanilla otherwise fades over seconds), rather than trusting the batch environment alone.
	 */
	private static void sky(GameTestHelper helper, int time, boolean rain) {
		net.minecraft.server.level.ServerLevel level = helper.getLevel();
		level.setDayTime(time);
		level.setWeatherParameters(rain ? 0 : 100_000, rain ? 100_000 : 0, rain, false);
		level.setRainLevel(rain ? 1.0F : 0.0F);
		level.setThunderLevel(0.0F);
	}

	/** What the panel sees (for failure messages). */
	private static String sky(GameTestHelper helper, BlockPos panel) {
		net.minecraft.server.level.ServerLevel level = helper.getLevel();
		BlockPos above = helper.absolutePos(panel).above();
		return "daylight " + panel(helper, panel).daylight() + ", output " + panel(helper, panel).output() + ", sky light above "
				+ level.getBrightness(net.minecraft.world.level.LightLayer.SKY, above) + ", block above " + level.getBlockState(above)
				+ ", sky darken " + level.getSkyDarken() + ", rain " + level.getRainLevel(1) + ", thunder " + level.getThunderLevel(1)
				+ ", day time " + level.getDayTime() % 24000;
	}

	private static boolean lit(GameTestHelper helper) {
		return helper.getBlockState(LAMP).getValue(ElectricLampBlock.LIT);
	}

	private static void lampCircuit(GameTestHelper helper) {
		helper.setBlock(PANEL, EnergyContent.SOLAR_PANEL);
		helper.setBlock(new BlockPos(2, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(LAMP, EnergyContent.ELECTRIC_LAMP);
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

	private static boolean addressed(DeviceId id) {
		return engine().info(id).filter(NetworkDeviceInfo::online).flatMap(NetworkDeviceInfo::address).isPresent();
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

	@GameTest(maxTicks = 200, environment = "nextech-gametest:solar_noon")
	public void solarPanelPowersALampAtNoonButNotUnderARoof(GameTestHelper helper) {
		sky(helper, 6000, false);
		lampCircuit(helper);
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, panel(helper, PANEL).daylight() >= 0, "the panel reads the daylight"))
				.thenWaitUntil(() -> check(helper, lit(helper), "noon, clear sky: the lamp (32 FE/t) is lit from the panel alone: " + sky(helper, PANEL)))
				.thenExecute(() -> {
					SolarPanelBlockEntity p = panel(helper, PANEL);
					check(helper, p.daylight() >= 14 && p.output() == SolarPanelBlockEntity.PEAK * p.daylight() / 15,
							"full sun: daylight " + p.daylight() + ", output " + p.output());
					check(helper, helper.getBlockState(PANEL).getValue(SolarPanelBlock.ACTIVE), "the panel shows it is active");
					helper.setBlock(PANEL.above(), Blocks.STONE); // a roof right over it
				})
				.thenWaitUntil(() -> check(helper, panel(helper, PANEL).output() == 0, "no open sky: no output"))
				.thenWaitUntil(() -> check(helper, !lit(helper) && !helper.getBlockState(PANEL).getValue(SolarPanelBlock.ACTIVE),
						"under a roof the lamp goes out and the panel shows inactive"))
				.thenExecute(() -> helper.setBlock(PANEL.above(), Blocks.AIR))
				.thenWaitUntil(() -> check(helper, lit(helper), "roof gone: power is back"))
				.thenSucceed();
	}

	@GameTest(maxTicks = 400, environment = "nextech-gametest:solar_rain")
	public void rainLowersSolarOutput(GameTestHelper helper) {
		sky(helper, 6000, true);
		lampCircuit(helper);
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, panel(helper, PANEL).daylight() >= 0, "the panel reads the daylight"))
				// vanilla fades rain in over a few seconds
				.thenWaitUntil(() -> {
					SolarPanelBlockEntity p = panel(helper, PANEL);
					check(helper, p.output() > 0 && p.output() < SolarPanelBlockEntity.PEAK,
							"rain at noon: some output but less than full sun: daylight " + p.daylight() + ", " + p.output() + " FE/t");
				})
				.thenIdle(5)
				.thenExecute(() -> check(helper, !lit(helper), "too little for the lamp's full 32 FE/t"))
				.thenSucceed();
	}

	@GameTest(maxTicks = 100, environment = "nextech-gametest:solar_night")
	public void solarPanelGivesNothingAtNight(GameTestHelper helper) {
		sky(helper, 18000, false);
		lampCircuit(helper);
		helper.startSequence()
				.thenWaitUntil(() -> check(helper, panel(helper, PANEL).daylight() >= 0, "the panel reads the daylight"))
				.thenWaitUntil(() -> check(helper, panel(helper, PANEL).output() == 0 && panel(helper, PANEL).daylight() == 0,
						"night: no output: " + sky(helper, PANEL)))
				.thenExecute(() -> {
					check(helper, !lit(helper) && !helper.getBlockState(PANEL).getValue(SolarPanelBlock.ACTIVE), "lamp dark, panel inactive");
				})
				.thenSucceed();
	}

	/**
	 * Terminal – router – terminal and a laptop, all on one solar panel through copper cables
	 * underneath: by day the network works and the laptop reaches both terminals.
	 */
	@GameTest(maxTicks = 400, environment = "nextech-gametest:solar_noon")
	public void solarPowerAloneRunsASmallNetworkWithALaptop(GameTestHelper helper) {
		sky(helper, 6000, false);
		BlockPos t1 = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos t2 = new BlockPos(5, 1, 1);
		BlockPos laptop = new BlockPos(3, 1, 3);
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1), new BlockPos(3, 1, 2));
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> r = new AtomicReference<>();
		AtomicReference<DeviceId> l = new AtomicReference<>();
		for (int x = 1; x <= 5; x++) {
			helper.setBlock(new BlockPos(x, 0, 1), EnergyContent.COPPER_CABLE);
		}
		helper.setBlock(new BlockPos(6, 0, 1), EnergyContent.SOLAR_PANEL); // open sky above it
		helper.setBlock(t1, NetworkContent.TERMINAL);
		helper.setBlock(router, NetworkContent.ROUTER);
		helper.setBlock(t2, NetworkContent.TERMINAL);
		helper.setBlock(laptop, NetworkContent.LAPTOP);
		helper.startSequence()
				.thenWaitUntil(bound(helper, t1, a))
				.thenWaitUntil(bound(helper, t2, b))
				.thenWaitUntil(bound(helper, router, r))
				.thenWaitUntil(bound(helper, laptop, l))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(r.get()) && engine().isRegistered(l.get()), "admitted"))
				.thenExecute(() -> cells.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, helper.getBlockState(router).getValue(NetworkBlock.POWERED), "the router runs on solar power: "
						+ sky(helper, new BlockPos(6, 0, 1))))
				.thenWaitUntil(() -> check(helper, addressed(a.get()) && addressed(b.get()) && addressed(l.get())
						&& engine().route(a.get(), b.get()).reachable(), "both terminals and the laptop are on the network"))
				.thenExecute(() -> {
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					lap.setCharge(LaptopBlockEntity.CAPACITY);
					check(helper, lap.switchOn(), "the laptop starts");
				})
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(laptop, LaptopBlockEntity.class).peers().stream()
						.filter(p -> p.id().equals(a.get().uuid()) || p.id().equals(b.get().uuid())).count() == 2,
						"the laptop reaches both solar-powered terminals"))
				.thenExecute(() -> cells.forEach(c -> uncell(helper, c)))
				.thenSucceed();
	}

	@GameTest(maxTicks = 200, environment = "nextech-gametest:solar_night")
	public void aSolarOnlyNetworkIsDarkAtNight(GameTestHelper helper) {
		sky(helper, 18000, false);
		BlockPos router = new BlockPos(3, 1, 1);
		AtomicReference<DeviceId> r = new AtomicReference<>();
		helper.setBlock(new BlockPos(3, 0, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(new BlockPos(4, 0, 1), EnergyContent.SOLAR_PANEL);
		helper.setBlock(router, NetworkContent.ROUTER);
		helper.startSequence()
				.thenWaitUntil(bound(helper, router, r))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(r.get()), "admitted"))
				.thenIdle(30)
				.thenExecute(() -> {
					check(helper, !helper.getBlockState(router).getValue(NetworkBlock.POWERED), "no sun, no battery: the router has no power");
					check(helper, !engine().info(r.get()).map(NetworkDeviceInfo::online).orElse(true), "and is offline");
				})
				.thenSucceed();
	}

	/** Panels put on a small roof of oak stairs lie slanted, meet in one surface and give what a flat one gives. */
	@GameTest(maxTicks = 200, environment = "nextech-gametest:solar_noon")
	public void panelsOnStairsLieSlantedAndMeetInOneSurface(GameTestHelper helper) {
		sky(helper, 6000, false);
		BlockPos low = new BlockPos(2, 1, 3);
		BlockPos high = new BlockPos(2, 2, 2);
		var stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, net.minecraft.core.Direction.NORTH);
		for (BlockPos p : List.of(low, low.east(), high, high.east())) {
			helper.setBlock(p, stairs);
			place(helper, p);
		}
		BlockPos upsideDown = new BlockPos(5, 1, 5);
		helper.setBlock(upsideDown, stairs.setValue(net.minecraft.world.level.block.StairBlock.HALF, net.minecraft.world.level.block.state.properties.Half.TOP));
		place(helper, upsideDown);
		check(helper, slope(helper, low.above()) == SolarSlope.NORTH && slope(helper, high.above()) == SolarSlope.NORTH, "slanted, rising with the stairs");
		check(helper, slope(helper, upsideDown.above()) == SolarSlope.FLAT, "flat on a flat top");
		helper.startSequence()
				.thenWaitUntil(() -> {
					var state = helper.getBlockState(low.above());
					check(helper, state.getValue(PipeBlock.NORTH) && state.getValue(PipeBlock.EAST) && !state.getValue(PipeBlock.SOUTH) && !state.getValue(PipeBlock.WEST),
							"joined to the one up the roof and the one beside it: " + state);
					state = helper.getBlockState(high.above());
					check(helper, state.getValue(PipeBlock.SOUTH) && !state.getValue(PipeBlock.NORTH), "and down the roof: " + state);
				})
				.thenWaitUntil(() -> check(helper, panel(helper, high.above()).output() >= SolarPanelBlockEntity.PEAK * 14 / 15, "full output on a roof"))
				.thenSucceed();
	}

	private static SolarSlope slope(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(SolarSlope.PROPERTY);
	}

	/** Puts a panel on top of a block as a player does. */
	private static void place(GameTestHelper helper, BlockPos on) {
		BlockPos at = helper.absolutePos(on);
		var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
		var stack = new net.minecraft.world.item.ItemStack(EnergyContent.SOLAR_PANEL);
		player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
		stack.useOn(new net.minecraft.world.item.context.UseOnContext(player, net.minecraft.world.InteractionHand.MAIN_HAND,
				new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(at).add(0, 0.5, 0), net.minecraft.core.Direction.UP, at, false)));
	}
}
