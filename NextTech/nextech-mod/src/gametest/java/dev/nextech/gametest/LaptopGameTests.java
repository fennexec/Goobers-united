package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.network.LaptopBlock;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopState;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.TerminalBlock;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.network.NetworkWorld;
import dev.nextech.mod.sync.LaptopScreenPayload;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The laptop in the world: it charges from energy cables, runs from its battery and switches
 * itself off when the battery runs out; it messages other laptops through a router, answers pings,
 * ignores the network while off, and pulses terminals on a redstone channel.
 */
public final class LaptopGameTests {
	private static final BlockPos LAPTOP = new BlockPos(1, 1, 1);

	private static NetworkEngine engine() {
		return NexTechRuntime.network().orElseThrow().engine();
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static LaptopBlockEntity laptop(GameTestHelper helper, BlockPos relative) {
		return helper.getBlockEntity(relative, LaptopBlockEntity.class);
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

	private static boolean shownOn(GameTestHelper helper, BlockPos relative) {
		return helper.getBlockState(relative).getValue(LaptopBlock.ON);
	}

	// Own batch: it would change the layout of the default batch, and its messages would be in flight
	// while other tests check that the message queue is empty.
	@GameTest(maxTicks = 300, environment = "nextech-gametest:isolated_laptop")
	public void laptopChargesFromCablesRunsOnBatteryAndShutsDownWhenEmpty(GameTestHelper helper) {
		AtomicReference<DeviceId> id = new AtomicReference<>();
		BlockPos cable = new BlockPos(2, 1, 1);
		BlockPos generator = new BlockPos(3, 1, 1);
		helper.setBlock(LAPTOP, NetworkContent.LAPTOP);
		helper.startSequence()
				.thenWaitUntil(bound(helper, LAPTOP, id))
				.thenIdle(2)
				.thenExecute(() -> {
					check(helper, laptop(helper, LAPTOP).stored() == 0, "a new laptop starts empty");
					check(helper, !laptop(helper, LAPTOP).switchOn(), "an empty, unpowered laptop does not start");
					helper.setBlock(cable, EnergyContent.COPPER_CABLE);
					TestPower.generator(helper, generator);
				})
				.thenWaitUntil(() -> check(helper, laptop(helper, LAPTOP).gridIn() == LaptopBlockEntity.CHARGE_RATE,
						"charging at the full rate while off: " + laptop(helper, LAPTOP).gridIn()))
				.thenExecute(() -> {
					check(helper, laptop(helper, LAPTOP).switchOn(), "starts on cable power");
				})
				.thenWaitUntil(() -> check(helper, shownOn(helper, LAPTOP), "the block shows it on"))
				.thenWaitUntil(() -> check(helper, laptop(helper, LAPTOP).gridIn() == LaptopBlockEntity.DRAW + LaptopBlockEntity.CHARGE_RATE,
						"draws its use plus charging: " + laptop(helper, LAPTOP).gridIn()))
				.thenIdle(LaptopBlockEntity.CHARGE_RATE > 0 ? 25 : 0)
				.thenExecute(() -> {
					LaptopState saved = laptop(helper, LAPTOP).state();
					check(helper, saved.on(), "on is persisted");
					check(helper, saved.stored() > 0, "the charge is persisted within a second: " + saved.stored());
					helper.setBlock(generator, Blocks.AIR);
				})
				.thenWaitUntil(() -> check(helper, laptop(helper, LAPTOP).gridIn() == 0, "no cable power any more"))
				.thenExecute(() -> {
					LaptopBlockEntity l = laptop(helper, LAPTOP);
					check(helper, l.isOn(), "keeps running on its battery");
					l.setCharge(LaptopBlockEntity.DRAW * 3);
				})
				.thenWaitUntil(() -> check(helper, !laptop(helper, LAPTOP).isOn(), "switches off when the battery is empty"))
				.thenWaitUntil(() -> check(helper, !shownOn(helper, LAPTOP), "the block shows it off"))
				.thenExecute(() -> {
					LaptopBlockEntity l = laptop(helper, LAPTOP);
					check(helper, l.log().stream().anyMatch(s -> s.contains("Battery empty")), "it says why: " + l.log());
					check(helper, !l.state().on(), "off is persisted");
					check(helper, !l.switchOn(), "cannot start again without power");
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_laptop")
	public void laptopsMessageThroughARouterAndPulseTerminals(GameTestHelper helper) {
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos second = new BlockPos(5, 1, 1);
		BlockPos terminal = new BlockPos(3, 1, 3);
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> r = new AtomicReference<>();
		AtomicReference<DeviceId> t = new AtomicReference<>();
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1), new BlockPos(3, 1, 2));
		helper.setBlock(LAPTOP, NetworkContent.LAPTOP);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		helper.setBlock(second, NetworkContent.LAPTOP);
		TestPower.powered(helper, terminal, NetworkContent.TERMINAL, terminal.below());
		helper.startSequence()
				.thenWaitUntil(bound(helper, LAPTOP, a))
				.thenWaitUntil(bound(helper, second, b))
				.thenWaitUntil(bound(helper, router, r))
				.thenWaitUntil(bound(helper, terminal, t))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(a.get()) && engine().isRegistered(b.get())
						&& engine().isRegistered(r.get()) && engine().isRegistered(t.get()), "admitted"))
				.thenExecute(() -> cells.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, addressed(a.get()) && addressed(b.get()) && addressed(t.get()), "all addressed"))
				.thenExecute(() -> {
					for (BlockPos p : List.of(LAPTOP, second)) {
						laptop(helper, p).setCharge(LaptopBlockEntity.CAPACITY);
						check(helper, laptop(helper, p).switchOn(), "starts on battery");
					}
					List<LaptopScreenPayload.Peer> peers = laptop(helper, LAPTOP).peers();
					check(helper, peers.stream().anyMatch(p -> p.id().equals(b.get().uuid()) && p.laptop()), "sees the other laptop: " + peers);
					check(helper, peers.stream().anyMatch(p -> p.id().equals(t.get().uuid()) && !p.laptop()), "sees the terminal: " + peers);
					laptop(helper, second).setState(laptop(helper, second).state().withHostname("lab"));
					laptop(helper, LAPTOP).message(b.get().uuid(), "hello");
					laptop(helper, LAPTOP).ping(Optional.empty());
				})
				.thenWaitUntil(() -> check(helper, laptop(helper, second).state().inbox().stream().anyMatch(m -> m.text().equals("hello")),
						"the message arrives in the inbox"))
				.thenWaitUntil(() -> check(helper, laptop(helper, LAPTOP).log().stream().anyMatch(s -> s.contains("Delivered to lab")),
						"the sender gets a receipt: " + laptop(helper, LAPTOP).log()))
				.thenWaitUntil(() -> check(helper, laptop(helper, LAPTOP).log().stream().filter(s -> s.contains("Reply from")).count() >= 2,
						"both devices answer the ping: " + laptop(helper, LAPTOP).log()))
				.thenExecute(() -> {
					laptop(helper, second).switchOff("test");
					laptop(helper, LAPTOP).message(b.get().uuid(), "anyone?");
				})
				.thenIdle(20)
				.thenExecute(() -> {
					check(helper, laptop(helper, second).state().inbox().size() == 1, "a laptop that is off ignores messages");
					check(helper, laptop(helper, LAPTOP).peers().stream().noneMatch(p -> p.id().equals(b.get().uuid())), "nor is it listed");
					check(helper, laptop(helper, LAPTOP).log().getLast().contains("not reachable"), "the sender is told: " + laptop(helper, LAPTOP).log());
					laptop(helper, LAPTOP).signal(0);
				})
				.thenWaitUntil(() -> check(helper, helper.getBlockState(terminal).getValue(TerminalBlock.LIT), "the laptop pulses the terminal"))
				.thenExecute(() -> helper.setBlock(router.below(), Blocks.AIR)) // the router loses its power
				.thenWaitUntil(() -> check(helper, laptop(helper, LAPTOP).connectionStatus().contains("router has no power"),
						"the laptop says why it is cut off: " + laptop(helper, LAPTOP).connectionStatus()))
				.thenExecute(() -> {
					check(helper, laptop(helper, LAPTOP).isOn(), "the laptop stays on (its own battery)");
					check(helper, laptop(helper, LAPTOP).peers().isEmpty(), "nothing is reachable without the router");
					check(helper, laptop(helper, second).state().inbox().size() == 1, "messages are kept");
					TestPower.generator(helper, router.below());
				})
				.thenWaitUntil(() -> check(helper, laptop(helper, LAPTOP).peers().stream().anyMatch(p -> p.id().equals(t.get().uuid()))
						&& laptop(helper, LAPTOP).connectionStatus().equals("cable"), "power back: the laptop reaches the terminal again"))
				.thenExecute(() -> cells.forEach(c -> uncell(helper, c)))
				.thenSucceed();
	}
}
