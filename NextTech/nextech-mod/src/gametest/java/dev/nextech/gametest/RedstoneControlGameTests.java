package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.ElectricLampBlock;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.energy.GeneratorBlock;
import dev.nextech.mod.content.energy.GeneratorBlockEntity;
import dev.nextech.mod.content.energy.GeneratorState;
import dev.nextech.mod.content.energy.PowerSwitchBlock;
import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.LeverBlock;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Redstone control, opt-in: ignored by default (nothing built before changes); a power switch or
 * generator set to follow redstone takes the current input at once and then acts on its changes.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class RedstoneControlGameTests {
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

	private static boolean closed(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(PowerSwitchBlock.CLOSED);
	}

	private static boolean lit(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(ElectricLampBlock.LIT);
	}

	private static GeneratorBlockEntity generator(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockEntity(pos, GeneratorBlockEntity.class);
	}

	@GameTest(maxTicks = 300)
	public void aPowerSwitchFollowsALever(GameTestHelper helper) {
		BlockPos gen = new BlockPos(0, 1, 1);
		BlockPos sw = new BlockPos(1, 1, 1);
		BlockPos lamp = new BlockPos(2, 1, 1);
		BlockPos lever = new BlockPos(1, 1, 2);
		AtomicReference<DeviceId> s = new AtomicReference<>();
		TestPower.generator(helper, gen);
		helper.setBlock(sw, EnergyContent.POWER_SWITCH);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.setBlock(lever, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, net.minecraft.world.level.block.state.properties.AttachFace.FLOOR)
				.setValue(LeverBlock.FACING, Direction.NORTH));
		helper.startSequence()
				.thenWaitUntil(bound(helper, sw, s))
				.thenIdle(5)
				.thenExecute(() -> check(helper, !closed(helper, sw) && !lit(helper, lamp), "placed open: the lamp is dark"))
				.thenExecute(() -> helper.pullLever(lever))
				.thenIdle(10)
				.thenExecute(() -> {
					check(helper, !closed(helper, sw) && helper.getBlockState(sw).getValue(RedstoneControl.PROPERTY) == RedstoneControl.IGNORE,
							"by default redstone is ignored: the lever does nothing");
					// sneak-use with an empty hand: "on while powered", applied at once (the lever is on)
					Player player = helper.makeMockPlayer(GameType.SURVIVAL);
					player.setShiftKeyDown(true);
					helper.useBlock(sw, player);
					check(helper, helper.getBlockState(sw).getValue(RedstoneControl.PROPERTY) == RedstoneControl.ON_WHEN_POWERED, "sneak-use: on while powered");
				})
				.thenWaitUntil(() -> check(helper, closed(helper, sw) && lit(helper, lamp), "the lever is on: the switch closes at once, the lamp lights"))
				.thenExecute(() -> {
					// by hand while the lever is on: only a change of the input acts, so the hand wins
					Player player = helper.makeMockPlayer(GameType.SURVIVAL);
					helper.useBlock(sw, player);
					check(helper, !closed(helper, sw), "opened by hand while powered");
				})
				.thenIdle(10)
				.thenExecute(() -> check(helper, !closed(helper, sw) && !lit(helper, lamp), "and it stays open: no change of input"))
				.thenExecute(() -> helper.pullLever(lever)) // off: it opens (it already is)
				.thenIdle(5)
				.thenExecute(() -> check(helper, !closed(helper, sw), "lever off: open"))
				.thenExecute(() -> helper.pullLever(lever))
				.thenWaitUntil(() -> check(helper, closed(helper, sw) && lit(helper, lamp), "lever on again: closed"))
				.thenExecute(() -> helper.pullLever(lever))
				.thenWaitUntil(() -> check(helper, !closed(helper, sw) && !lit(helper, lamp), "lever off: opens, the lamp goes dark"))
				// off while powered: the reverse
				.thenExecute(() -> check(helper, PowerSwitchBlock.setRedstone(helper.getLevel(), helper.absolutePos(sw), RedstoneControl.OFF_WHEN_POWERED),
						"set to off while powered"))
				.thenWaitUntil(() -> check(helper, closed(helper, sw), "the lever is off: closed at once"))
				.thenExecute(() -> helper.pullLever(lever))
				.thenWaitUntil(() -> check(helper, !closed(helper, sw), "lever on: open"))
				// a new switch placed against a signal ignores it until set
				.thenExecute(() -> {
					helper.setBlock(new BlockPos(4, 1, 2), Blocks.REDSTONE_BLOCK);
					helper.setBlock(new BlockPos(4, 1, 1), EnergyContent.POWER_SWITCH);
				})
				.thenIdle(5)
				.thenExecute(() -> {
					check(helper, !closed(helper, new BlockPos(4, 1, 1)), "placed next to a redstone block: ignored, open");
					check(helper, helper.getBlockState(new BlockPos(4, 1, 1)).getValue(PowerSwitchBlock.POWERED), "but it knows its input");
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 300)
	public void aRedstoneSignalDisablesAGenerator(GameTestHelper helper) {
		BlockPos gen = new BlockPos(0, 1, 1);
		BlockPos lamp = new BlockPos(2, 1, 1);
		BlockPos signal = new BlockPos(0, 1, 2);
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicReference<DeviceId> g2 = new AtomicReference<>();
		helper.setBlock(gen, EnergyContent.GENERATOR);
		generator(helper, gen).addFuel(500_000);
		helper.setBlock(new BlockPos(1, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.startSequence()
				.thenWaitUntil(bound(helper, gen, g))
				.thenWaitUntil(() -> check(helper, lit(helper, lamp), "fuelled: lit"))
				.thenExecute(() -> helper.setBlock(signal, Blocks.REDSTONE_BLOCK))
				.thenIdle(10)
				.thenExecute(() -> {
					check(helper, generator(helper, gen).isEnabled() && lit(helper, lamp), "by default a signal is ignored: it runs");
					check(helper, GeneratorBlock.setRedstone(helper.getLevel(), helper.absolutePos(gen), RedstoneControl.OFF_WHEN_POWERED), "off while powered");
				})
				.thenWaitUntil(() -> check(helper, !generator(helper, gen).isEnabled() && !lit(helper, lamp), "powered: disabled at once, dark"))
				.thenExecute(() -> {
					check(helper, !NexTechRuntime.devices().orElseThrow().states().get(g.get(), GeneratorState.SPEC).enabled(), "stored disabled");
					check(helper, helper.getBlockState(gen).getValue(GeneratorBlock.POWERED), "it remembers the input");
					// by hand (the Device Manager's path) while powered: the last change wins
					generator(helper, gen).setEnabled(true);
				})
				.thenWaitUntil(() -> check(helper, lit(helper, lamp), "enabled by hand while powered: it runs"))
				.thenExecute(() -> helper.setBlock(signal, Blocks.AIR))
				.thenIdle(5)
				.thenExecute(() -> check(helper, generator(helper, gen).isEnabled() && lit(helper, lamp), "signal off: enabled (it was)"))
				.thenExecute(() -> helper.setBlock(signal, Blocks.REDSTONE_BLOCK))
				.thenWaitUntil(() -> check(helper, !generator(helper, gen).isEnabled(), "on again: disabled"))
				.thenExecute(() -> helper.setBlock(signal, Blocks.AIR))
				.thenWaitUntil(() -> check(helper, generator(helper, gen).isEnabled() && lit(helper, lamp), "off: enabled, lit"))
				// on while powered: a generator that runs only on a signal
				.thenExecute(() -> GeneratorBlock.setRedstone(helper.getLevel(), helper.absolutePos(gen), RedstoneControl.ON_WHEN_POWERED))
				.thenWaitUntil(() -> check(helper, !generator(helper, gen).isEnabled(), "on while powered, no signal: disabled at once"))
				.thenExecute(() -> helper.setBlock(signal, Blocks.REDSTONE_BLOCK))
				.thenWaitUntil(() -> check(helper, generator(helper, gen).isEnabled() && lit(helper, lamp), "signal: it runs"))
				// a new generator placed against a signal ignores it
				.thenExecute(() -> {
					helper.setBlock(new BlockPos(5, 1, 2), Blocks.REDSTONE_BLOCK);
					helper.setBlock(new BlockPos(5, 1, 1), EnergyContent.GENERATOR);
				})
				.thenWaitUntil(bound(helper, new BlockPos(5, 1, 1), g2))
				.thenIdle(5)
				.thenExecute(() -> check(helper, generator(helper, new BlockPos(5, 1, 1)).isEnabled()
						&& NexTechRuntime.devices().orElseThrow().states().get(g2.get(), GeneratorState.SPEC).enabled(), "placed powered: ignored, enabled"))
				.thenSucceed();
	}

	/**
	 * A backup generator with no laptop: a comparator reads the battery and powers the generator, so
	 * it is disabled while the battery holds charge and runs when the battery is empty.
	 */
	@GameTest(maxTicks = 400)
	public void aComparatorRunsABackupGeneratorWhenTheBatteryIsEmpty(GameTestHelper helper) {
		BlockPos bat = new BlockPos(1, 1, 2);
		BlockPos comparator = new BlockPos(2, 1, 2);
		BlockPos gen = new BlockPos(3, 1, 2);
		BlockPos lamp = new BlockPos(2, 3, 2);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicBoolean ran = new AtomicBoolean();
		helper.setBlock(bat, EnergyContent.BATTERY);
		helper.setBlock(comparator.below(), Blocks.STONE);
		helper.setBlock(comparator, Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.WEST)); // reads west, powers east
		helper.setBlock(gen, EnergyContent.GENERATOR);
		generator(helper, gen).addFuel(500_000);
		for (int x = 1; x <= 3; x++) {
			helper.setBlock(new BlockPos(x, 2, 2), EnergyContent.COPPER_CABLE); // battery, generator and lamp joined above the comparator
		}
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		helper.startSequence()
				.thenWaitUntil(bound(helper, bat, b))
				.thenWaitUntil(bound(helper, gen, g))
				.thenExecute(() -> GeneratorBlock.setRedstone(helper.getLevel(), helper.absolutePos(gen), RedstoneControl.OFF_WHEN_POWERED))
				.thenWaitUntil(() -> check(helper, helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities()
						.get(NexTechCapabilities.ENERGY_STORAGE).isPresent(), "storage"))
				.thenExecute(() -> ((SimpleEnergyStorage) helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities()
						.get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow()).restore(50_000, 0))
				.thenWaitUntil(() -> check(helper, !generator(helper, gen).isEnabled() && lit(helper, lamp),
						"battery charged: the comparator disables the generator, the battery lights the lamp"))
				.thenExecute(() -> ((SimpleEnergyStorage) helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities()
						.get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow()).restore(0, 0))
				.thenWaitUntil(() -> {
					if (generator(helper, gen).isEnabled()) {
						ran.set(true);
					}
					check(helper, ran.get(), "battery empty: the comparator reads 0, the generator runs");
				})
				.thenIdle(20)
				.thenExecute(() -> {
					long stored = helper.getBlockEntity(bat, BatteryBlockEntity.class).capabilities().get(NexTechCapabilities.ENERGY_STORAGE)
							.map(EnergyStorage::stored).orElse(0L);
					check(helper, stored > 0 && lit(helper, lamp), "the generator recharged the battery and the lamp stayed lit: " + stored);
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 300)
	public void theDeviceManagerSetsRedstoneForItsOwnerOnly(GameTestHelper helper) {
		net.minecraft.server.level.ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		net.minecraft.server.level.ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		BlockPos gen = new BlockPos(1, 1, 1);
		BlockPos sw = new BlockPos(3, 1, 1);
		BlockPos laptop = new BlockPos(1, 1, 4);
		AtomicReference<DeviceId> g = new AtomicReference<>();
		AtomicReference<DeviceId> s = new AtomicReference<>();
		for (BlockPos p : java.util.List.of(gen, sw, laptop)) {
			helper.setBlock(p, p == gen ? EnergyContent.GENERATOR : p == sw ? EnergyContent.POWER_SWITCH : dev.nextech.mod.content.network.NetworkContent.LAPTOP);
			helper.getBlockEntity(p, DeviceHostBlockEntity.class).setPendingOwner(owner.getUUID());
		}
		helper.setBlock(new BlockPos(3, 1, 2), Blocks.REDSTONE_BLOCK); // the switch's input is on
		helper.startSequence()
				.thenWaitUntil(bound(helper, gen, g))
				.thenWaitUntil(bound(helper, sw, s))
				.thenWaitUntil(bound(helper, laptop, new AtomicReference<>()))
				.thenIdle(3)
				.thenExecute(() -> {
					dev.nextech.mod.laptop.LaptopApp app = dev.nextech.mod.laptop.LaptopApps.find(dev.nextech.mod.laptop.DeviceManagerApp.ID).orElseThrow();
					dev.nextech.mod.content.network.LaptopBlockEntity lap = helper.getBlockEntity(laptop, dev.nextech.mod.content.network.LaptopBlockEntity.class);
					dev.nextech.mod.laptop.AppSession theirs = new dev.nextech.mod.laptop.AppSession(stranger, lap, dev.nextech.mod.laptop.DeviceManagerApp.ID);
					app.act(theirs, "open:" + s.get().uuid(), Map.of());
					app.act(theirs, "rs:ON_WHEN_POWERED", Map.of());
					check(helper, !theirs.feedbackOk() && helper.getBlockState(sw).getValue(RedstoneControl.PROPERTY) == RedstoneControl.IGNORE, "a stranger is refused");
					dev.nextech.mod.laptop.AppSession mine = new dev.nextech.mod.laptop.AppSession(owner, lap, dev.nextech.mod.laptop.DeviceManagerApp.ID);
					app.act(mine, "open:" + s.get().uuid(), Map.of());
					StringBuilder page = new StringBuilder();
					app.view(mine).lines().forEach(l -> {
						l.spans().forEach(x -> page.append(x.text()));
						page.append('\n');
					});
					check(helper, page.toString().contains("Redstone ignored, input on") && page.toString().contains("Switch off (open)"), "the switch's page:\n" + page);
					app.act(mine, "rs:SOMETIMES", Map.of());
					check(helper, !mine.feedbackOk(), "an unknown setting is refused");
					app.act(mine, "rs:ON_WHEN_POWERED", Map.of());
					check(helper, mine.feedbackOk() && closed(helper, sw), "the owner sets it: closed at once (the input is on)");
					app.act(mine, "sw:open", Map.of());
					check(helper, mine.feedbackOk() && !closed(helper, sw), "and can open it by hand from the app: the last change wins");
					app.act(mine, "open:" + g.get().uuid(), Map.of());
					app.act(mine, "rs:OFF_WHEN_POWERED", Map.of());
					check(helper, mine.feedbackOk() && helper.getBlockState(gen).getValue(RedstoneControl.PROPERTY) == RedstoneControl.OFF_WHEN_POWERED
							&& generator(helper, gen).isEnabled(), "the generator: off while powered; no input: enabled");
				})
				.thenSucceed();
	}
}
