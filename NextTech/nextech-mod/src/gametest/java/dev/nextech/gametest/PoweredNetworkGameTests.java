package dev.nextech.gametest;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.content.energy.ElectricLampBlock;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlock;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.GeneratorState;
import dev.nextech.mod.content.network.NetworkBlock;
import dev.nextech.mod.content.network.NetworkBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.content.network.RouterState;
import dev.nextech.mod.content.network.TerminalBlock;
import dev.nextech.mod.content.network.TerminalBlockEntity;
import dev.nextech.mod.content.network.TerminalState;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.network.NetworkWorld;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Fuel-burning generators and powered network devices: no fuel, no electricity; no electricity,
 * no router, switch or access point; power back, network back with the same configuration and
 * addresses.
 */
public final class PoweredNetworkGameTests {
	private static NetworkEngine engine() {
		return NexTechRuntime.network().orElseThrow().engine();
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = helper.getBlockEntity(relative, DeviceHostBlockEntity.class).deviceId();
			check(helper, id.isPresent(), "host at " + relative + " not bound yet");
			out.set(id.get());
		};
	}

	private static Optional<String> address(DeviceId id) {
		return engine().info(id).filter(NetworkDeviceInfo::online).flatMap(NetworkDeviceInfo::address).map(Object::toString);
	}

	private static boolean online(DeviceId id) {
		return engine().info(id).map(NetworkDeviceInfo::online).orElse(false);
	}

	private static boolean reachable(DeviceId a, DeviceId b) {
		return engine().route(a, b).reachable();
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

	private static String describe(GameTestHelper helper, BlockPos pos) {
		StringBuilder out = new StringBuilder();
		helper.getBlockEntity(pos, NetworkBlockEntity.class).describe((l, v) -> out.append(l).append('=').append(v).append("; "));
		return out.toString();
	}

	private static boolean shownPowered(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(NetworkBlock.POWERED);
	}

	// ------------------------------------------------------------------ generator fuel

	@GameTest(maxTicks = 600)
	public void generatorBurnsFuelOnlyForWhatTheGridTakes(GameTestHelper helper) {
		BlockPos gen = new BlockPos(1, 1, 1);
		BlockPos lamp = new BlockPos(3, 1, 1);
		BlockPos hopper = new BlockPos(1, 2, 1);
		AtomicReference<DeviceId> id = new AtomicReference<>();
		AtomicLong mark = new AtomicLong();
		helper.setBlock(gen, EnergyContent.GENERATOR);
		helper.setBlock(new BlockPos(2, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		helper.startSequence()
				.thenWaitUntil(bound(helper, gen, id))
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, !helper.getBlockState(lamp).getValue(ElectricLampBlock.LIT), "no fuel, no electricity");
					check(helper, !helper.getBlockState(gen).getValue(GeneratorBlock.ACTIVE), "an empty generator is not active");
					player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.BAMBOO, 3));
					helper.useBlock(gen, player);
					check(helper, player.getMainHandItem().getCount() == 2, "one bamboo goes in per use");
					check(helper, helper.getBlockEntity(gen, GeneratorBlockEntity.class).fuel() == 50 * GeneratorBlockEntity.FE_PER_BURN_TICK,
							"bamboo (50 burn ticks) adds 4,000 FE: " + helper.getBlockEntity(gen, GeneratorBlockEntity.class).fuel());
				})
				.thenWaitUntil(() -> check(helper, helper.getBlockState(lamp).getValue(ElectricLampBlock.LIT), "fuelled: the lamp lights"))
				.thenExecute(() -> mark.set(helper.getBlockEntity(gen, GeneratorBlockEntity.class).fuel()))
				.thenIdle(10)
				.thenExecute(() -> {
					long burned = mark.get() - helper.getBlockEntity(gen, GeneratorBlockEntity.class).fuel();
					check(helper, burned == 10 * 32, "only what the lamp takes (32 FE/t) is burned: " + burned + " in 10 ticks");
					check(helper, helper.getBlockState(gen).getValue(GeneratorBlock.ACTIVE), "active while it produces");
				})
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(gen, GeneratorBlockEntity.class).fuel() == 0, "the fuel runs out"))
				.thenWaitUntil(() -> check(helper, !helper.getBlockState(lamp).getValue(ElectricLampBlock.LIT), "out of fuel: the lamp goes out"))
				.thenExecute(() -> {
					helper.setBlock(hopper, Blocks.HOPPER);
					helper.getBlockEntity(hopper, HopperBlockEntity.class).setItem(0, new ItemStack(Items.COAL, 2));
				})
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(gen, GeneratorBlockEntity.class).fuel() > 128_000,
						"a hopper feeds both coal in: " + helper.getBlockEntity(gen, GeneratorBlockEntity.class).fuel()))
				.thenWaitUntil(() -> check(helper, helper.getBlockState(lamp).getValue(ElectricLampBlock.LIT), "the lamp lights again"))
				.thenExecute(() -> {
					helper.setBlock(hopper, Blocks.AIR);
					long before = helper.getBlockEntity(gen, GeneratorBlockEntity.class).fuel();
					player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.LAVA_BUCKET));
					helper.useBlock(gen, player);
					long added = helper.getBlockEntity(gen, GeneratorBlockEntity.class).fuel() - before;
					check(helper, added == 20_000 * GeneratorBlockEntity.FE_PER_BURN_TICK, "a lava bucket adds 1,600,000 FE: " + added);
					check(helper, player.getMainHandItem().is(Items.BUCKET), "the empty bucket is given back");
				})
				.thenIdle(25)
				.thenExecute(() -> {
					GeneratorBlockEntity g = helper.getBlockEntity(gen, GeneratorBlockEntity.class);
					long stored = NexTechRuntime.devices().orElseThrow().states().get(id.get(), GeneratorState.SPEC).fuel();
					check(helper, Math.abs(stored - g.fuel()) <= 20 * 32, "the fuel is in the device state within a second: " + stored + " vs " + g.fuel());
					check(helper, g.room(new ItemStack(Items.LAVA_BUCKET)) == 0, "full enough: no second lava bucket fits");
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ router and switch

	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_power")
	public void routerAndSwitchStopWithoutPowerAndResumeWithTheSameAddresses(GameTestHelper helper) {
		BlockPos t1 = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos sw = new BlockPos(5, 1, 1);
		BlockPos t2 = new BlockPos(7, 1, 1);
		BlockPos routerGen = router.below();
		BlockPos switchGen = sw.below();
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1), new BlockPos(6, 1, 1));
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> r = new AtomicReference<>();
		AtomicReference<DeviceId> s = new AtomicReference<>();
		AtomicReference<String> addressA = new AtomicReference<>();
		AtomicReference<String> addressB = new AtomicReference<>();
		TestPower.powered(helper, t1, NetworkContent.TERMINAL, t1.below());
		TestPower.powered(helper, router, NetworkContent.ROUTER, routerGen);
		TestPower.powered(helper, sw, NetworkContent.SWITCH, switchGen);
		TestPower.powered(helper, t2, NetworkContent.TERMINAL, t2.below());
		helper.startSequence()
				.thenWaitUntil(bound(helper, t1, a))
				.thenWaitUntil(bound(helper, t2, b))
				.thenWaitUntil(bound(helper, router, r))
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(r.get()) && engine().isRegistered(s.get()), "admitted"))
				.thenExecute(() -> cells.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, address(a.get()).isPresent() && address(b.get()).isPresent() && reachable(a.get(), b.get()),
						"powered: both terminals addressed and reachable"))
				.thenExecute(() -> {
					addressA.set(address(a.get()).orElseThrow());
					addressB.set(address(b.get()).orElseThrow());
					check(helper, shownPowered(helper, router) && shownPowered(helper, sw), "the blocks show power");
					check(helper, describe(helper, router).contains("power=on, using 8 FE/t"), describe(helper, router));
					helper.setBlock(switchGen, Blocks.AIR); // the switch loses its power
				})
				.thenWaitUntil(() -> check(helper, !online(s.get()), "an unpowered switch goes offline"))
				.thenExecute(() -> {
					check(helper, !reachable(a.get(), b.get()), "an unpowered switch forwards nothing");
					check(helper, online(r.get()) && address(a.get()).equals(Optional.of(addressA.get())), "the router side keeps working");
					check(helper, !shownPowered(helper, sw), "the switch shows no power");
					check(helper, describe(helper, sw).contains("status=offline: no power"), describe(helper, sw));
					TestPower.generator(helper, switchGen);
				})
				.thenWaitUntil(() -> check(helper, online(s.get()) && reachable(a.get(), b.get()), "power back: the switch forwards again"))
				.thenExecute(() -> check(helper, address(b.get()).equals(Optional.of(addressB.get())), "terminal 2 keeps its address"))
				.thenExecute(() -> helper.setBlock(routerGen, Blocks.AIR)) // the router loses its power
				.thenWaitUntil(() -> check(helper, !online(r.get()), "an unpowered router goes offline"))
				.thenExecute(() -> {
					check(helper, !reachable(a.get(), b.get()), "no routing without the router");
					check(helper, address(a.get()).isEmpty(), "no addresses are handed out without the router: " + engine().info(a.get()));
					check(helper, engine().isRegistered(r.get()), "the router's configuration is kept");
					check(helper, NexTechRuntime.devices().orElseThrow().states().get(r.get(), RouterState.SPEC).facesConfigured(),
							"its face settings are kept");
				})
				.thenIdle(40)
				.thenExecute(() -> check(helper, !online(r.get()), "it stays offline while unpowered"))
				.thenExecute(() -> TestPower.generator(helper, routerGen))
				.thenWaitUntil(() -> check(helper, address(a.get()).isPresent() && address(b.get()).isPresent() && reachable(a.get(), b.get()),
						"power back: addresses and routing return"))
				.thenExecute(() -> {
					check(helper, address(a.get()).equals(Optional.of(addressA.get())) && address(b.get()).equals(Optional.of(addressB.get())),
							"with the same addresses: " + addressA.get() + "/" + addressB.get() + " -> " + address(a.get()) + "/" + address(b.get()));
					cells.forEach(c -> uncell(helper, c));
				})
				.thenSucceed();
	}

	// ------------------------------------------------------------------ access point

	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_power")
	public void anUnpoweredAccessPointDropsItsClientsAndTakesThemBackWithPower(GameTestHelper helper) {
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos ap = new BlockPos(3, 3, 1);
		BlockPos apGen = ap.above();
		BlockPos remote = new BlockPos(6, 1, 6);
		BlockPos wired = new BlockPos(1, 1, 1);
		List<BlockPos> cells = List.of(new BlockPos(3, 2, 1), new BlockPos(2, 1, 1));
		AtomicReference<DeviceId> apId = new AtomicReference<>();
		AtomicReference<DeviceId> client = new AtomicReference<>();
		AtomicReference<DeviceId> t1 = new AtomicReference<>();
		AtomicReference<String> network = new AtomicReference<>();
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		TestPower.powered(helper, ap, NetworkContent.ACCESS_POINT, apGen);
		TestPower.powered(helper, remote, NetworkContent.TERMINAL, remote.below());
		TestPower.powered(helper, wired, NetworkContent.TERMINAL, wired.below());
		helper.startSequence()
				.thenWaitUntil(bound(helper, ap, apId))
				.thenWaitUntil(bound(helper, remote, client))
				.thenWaitUntil(bound(helper, wired, t1))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(apId.get()) && engine().isRegistered(client.get()), "admitted"))
				.thenExecute(() -> cells.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, engine().interfaceInfo(new InterfaceRef(client.get(), 1)).orElseThrow().activeLinks()
						.contains(new InterfaceRef(apId.get(), 1)), "powered: the terminal joins the access point"))
				.thenExecute(() -> {
					// Open access points of earlier batches stay in the world and may be in range: secure this one and
					// give the terminal its key, so the terminal can only ever be on this access point.
					String name = engine().interfaceInfo(new InterfaceRef(apId.get(), 1)).orElseThrow().wireless().orElseThrow().name();
					engine().setWirelessNetwork(new InterfaceRef(apId.get(), 1), dev.nextech.api.network.WirelessNetworkConfig.secured(name, "solar"));
					TerminalBlockEntity terminal = helper.getBlockEntity(remote, TerminalBlockEntity.class);
					terminal.setSettings(new TerminalState(terminal.settings().channel(), Optional.of("solar")));
					engine().disassociate(new InterfaceRef(client.get(), 1));
				})
				.thenWaitUntil(() -> check(helper, engine().interfaceInfo(new InterfaceRef(client.get(), 1)).orElseThrow().activeLinks()
						.contains(new InterfaceRef(apId.get(), 1)), "the keyed terminal rejoins this access point"))
				.thenWaitUntil(() -> check(helper, reachable(t1.get(), client.get()), "and is reachable through it"))
				.thenExecute(() -> {
					network.set(engine().interfaceInfo(new InterfaceRef(apId.get(), 1)).orElseThrow().wireless().orElseThrow().name());
					helper.setBlock(apGen, Blocks.AIR);
				})
				.thenWaitUntil(() -> check(helper, !online(apId.get()), "an unpowered access point goes offline"))
				.thenExecute(() -> {
					check(helper, engine().interfaceInfo(new InterfaceRef(client.get(), 1)).orElseThrow().activeLinks()
							.stream().noneMatch(l -> l.device().equals(apId.get())), "its wireless link is down");
					check(helper, !reachable(t1.get(), client.get()), "the wireless terminal is cut off");
					check(helper, !shownPowered(helper, ap), "the access point shows no power");
				})
				.thenIdle(45) // two join rounds: an unpowered access point accepts nobody
				.thenExecute(() -> {
					check(helper, engine().interfaceInfo(new InterfaceRef(client.get(), 1)).orElseThrow().activeLinks()
							.stream().noneMatch(l -> l.device().equals(apId.get())), "still not joined while unpowered");
					check(helper, engine().interfaceInfo(new InterfaceRef(apId.get(), 1)).orElseThrow().wireless().map(w -> w.name())
							.equals(Optional.of(network.get())), "its wireless network settings are kept");
					TestPower.generator(helper, apGen);
				})
				.thenWaitUntil(() -> check(helper, engine().interfaceInfo(new InterfaceRef(client.get(), 1)).orElseThrow().activeLinks()
						.contains(new InterfaceRef(apId.get(), 1)) && reachable(t1.get(), client.get()), "power back: the terminal is back on it"))
				.thenExecute(() -> cells.forEach(c -> uncell(helper, c)))
				.thenSucceed();
	}

	// ------------------------------------------------------------------ terminals

	@GameTest(maxTicks = 600, environment = "nextech-gametest:isolated_power")
	public void anUnpoweredTerminalLeavesTheNetworkAndComesBackWithItsSettings(GameTestHelper helper) {
		BlockPos t1 = new BlockPos(1, 1, 1);
		BlockPos router = new BlockPos(3, 1, 1);
		BlockPos t2 = new BlockPos(5, 1, 1);
		BlockPos gen1 = t1.below();
		BlockPos gen2 = t2.below();
		List<BlockPos> cells = List.of(new BlockPos(2, 1, 1), new BlockPos(4, 1, 1));
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<String> addressB = new AtomicReference<>();
		TestPower.powered(helper, t1, NetworkContent.TERMINAL, gen1);
		TestPower.powered(helper, router, NetworkContent.ROUTER, router.below());
		TestPower.powered(helper, t2, NetworkContent.TERMINAL, gen2);
		helper.startSequence()
				.thenWaitUntil(bound(helper, t1, a))
				.thenWaitUntil(bound(helper, t2, b))
				.thenWaitUntil(() -> check(helper, engine().isRegistered(a.get()) && engine().isRegistered(b.get()), "admitted"))
				.thenExecute(() -> cells.forEach(c -> cell(helper, c)))
				.thenWaitUntil(() -> check(helper, address(a.get()).isPresent() && address(b.get()).isPresent() && reachable(a.get(), b.get()),
						"powered terminals reach each other"))
				.thenExecute(() -> {
					addressB.set(address(b.get()).orElseThrow());
					for (BlockPos t : List.of(t1, t2)) {
						TerminalBlockEntity terminal = helper.getBlockEntity(t, TerminalBlockEntity.class);
						terminal.setSettings(new TerminalState(3, terminal.settings().wifiKey()));
					}
					check(helper, helper.getBlockState(t2).getValue(TerminalBlock.ONLINE), "a powered terminal shows its screen");
					check(helper, describe(helper, t2).contains("power=on, using 1 FE/t"), describe(helper, t2));
					helper.setBlock(gen2, Blocks.AIR); // terminal 2 loses its power
				})
				.thenWaitUntil(() -> check(helper, !online(b.get()), "an unpowered terminal goes offline"))
				.thenExecute(() -> {
					check(helper, !reachable(a.get(), b.get()), "and cannot be reached");
					check(helper, !helper.getBlockState(t2).getValue(TerminalBlock.ONLINE), "its screen goes dark");
					check(helper, describe(helper, t2).contains("status=offline: no power"), describe(helper, t2));
					helper.setBlock(new BlockPos(0, 1, 1), Blocks.REDSTONE_BLOCK); // a pulse into terminal 1, channel 3
				})
				.thenIdle(20)
				.thenExecute(() -> {
					check(helper, !helper.getBlockState(t2).getValue(TerminalBlock.LIT), "an unpowered terminal receives no signal");
					helper.setBlock(new BlockPos(0, 1, 1), Blocks.AIR);
					check(helper, helper.getBlockEntity(t2, TerminalBlockEntity.class).settings().channel() == 3, "its channel is kept");
					TestPower.generator(helper, gen2);
				})
				.thenWaitUntil(() -> check(helper, online(b.get()) && reachable(a.get(), b.get())
						&& address(b.get()).equals(Optional.of(addressB.get())), "power back: on the network again with the same address"))
				.thenExecute(() -> helper.setBlock(new BlockPos(0, 1, 1), Blocks.REDSTONE_BLOCK))
				.thenWaitUntil(() -> check(helper, helper.getBlockState(t2).getValue(TerminalBlock.LIT), "and its channel-3 signal works again"))
				.thenExecute(() -> {
					helper.setBlock(new BlockPos(0, 1, 1), Blocks.AIR);
					helper.setBlock(gen1, Blocks.AIR); // now the sender loses its power
				})
				.thenWaitUntil(() -> check(helper, !online(a.get()), "terminal 1 offline"))
				.thenIdle(15) // let terminal 2's pulse end
				.thenExecute(() -> helper.setBlock(new BlockPos(0, 1, 1), Blocks.REDSTONE_BLOCK))
				.thenIdle(20)
				.thenExecute(() -> {
					check(helper, !helper.getBlockState(t2).getValue(TerminalBlock.LIT), "an unpowered terminal sends nothing");
					cells.forEach(c -> uncell(helper, c));
				})
				.thenSucceed();
	}
}
