package dev.nextech.gametest;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.energy.EnergyStorage;
import dev.nextech.core.energy.SimpleEnergyStorage;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.ElectricLampBlock;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.NetworkContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.DeviceManagerApp;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Battery modes: normal, charge only (a reserve), discharge only, off; set by sneak-use or the
 * Device Manager, honoured by the grid, stored with the charge.
 */
@SuppressWarnings("removal") // vanilla's mock server player is the only way to get a ServerPlayer here
public final class BatteryModeGameTests {
	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static DeviceManager devices() {
		return NexTechRuntime.devices().orElseThrow();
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

	private static BatteryBlockEntity battery(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockEntity(pos, BatteryBlockEntity.class);
	}

	private static long stored(GameTestHelper helper, BlockPos pos) {
		return battery(helper, pos).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).map(EnergyStorage::stored).orElse(-1L);
	}

	private static boolean lit(GameTestHelper helper, BlockPos pos) {
		return helper.getBlockState(pos).getValue(ElectricLampBlock.LIT);
	}

	@GameTest(maxTicks = 400, environment = "nextech-gametest:isolated_battery_modes")
	public void batteryModesAreHonouredByTheGrid(GameTestHelper helper) {
		ServerPlayer owner = helper.makeMockServerPlayerInLevel();
		ServerPlayer stranger = helper.makeMockServerPlayerInLevel();
		BlockPos gen = new BlockPos(1, 1, 1);
		BlockPos bat = new BlockPos(3, 1, 2);
		BlockPos lamp = new BlockPos(4, 1, 1);
		BlockPos laptop = new BlockPos(1, 1, 5);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicLong mark = new AtomicLong();
		TestPower.generator(helper, gen);
		helper.setBlock(new BlockPos(2, 1, 1), EnergyContent.COPPER_CABLE);
		helper.setBlock(new BlockPos(3, 1, 1), EnergyContent.COPPER_CABLE);
		owned(helper, bat, EnergyContent.BATTERY, owner.getUUID());
		helper.setBlock(lamp, EnergyContent.ELECTRIC_LAMP);
		owned(helper, laptop, NetworkContent.LAPTOP, owner.getUUID());
		helper.startSequence()
				.thenWaitUntil(bound(helper, bat, b))
				.thenWaitUntil(bound(helper, laptop, new AtomicReference<>()))
				.thenWaitUntil(() -> check(helper, stored(helper, bat) > 0, "normal: the battery charges from the surplus"))
				.thenExecute(() -> {
					check(helper, battery(helper, bat).mode() == StorageMode.BOTH, "a new battery is normal");
					// sneak-use: the next mode
					Player player = helper.makeMockPlayer(GameType.SURVIVAL);
					player.setShiftKeyDown(true);
					helper.useBlock(bat, player);
					check(helper, battery(helper, bat).mode() == StorageMode.INPUT_ONLY, "sneak-use: charge only");
					check(helper, devices().states().get(b.get(), BatteryBlockEntity.STATE).mode() == StorageMode.INPUT_ONLY, "stored at once");
					helper.setBlock(gen, Blocks.AIR); // no generator any more
				})
				.thenWaitUntil(() -> check(helper, !lit(helper, lamp), "charge only: the battery keeps its reserve, the lamp gets nothing"))
				.thenExecute(() -> mark.set(stored(helper, bat)))
				.thenIdle(10)
				.thenExecute(() -> {
					check(helper, stored(helper, bat) == mark.get(), "and the charge stays: " + mark.get() + " -> " + stored(helper, bat));
					// the Device Manager: the owner may, a stranger may not, a forged mode is refused
					LaptopApp app = LaptopApps.find(DeviceManagerApp.ID).orElseThrow();
					LaptopBlockEntity lap = helper.getBlockEntity(laptop, LaptopBlockEntity.class);
					AppSession theirs = new AppSession(stranger, lap, DeviceManagerApp.ID);
					app.act(theirs, "open:" + b.get().uuid(), Map.of());
					app.act(theirs, "bat:OUTPUT_ONLY", Map.of());
					check(helper, !theirs.feedbackOk() && battery(helper, bat).mode() == StorageMode.INPUT_ONLY, "the stranger is refused");
					AppSession mine = new AppSession(owner, lap, DeviceManagerApp.ID);
					app.act(mine, "open:" + b.get().uuid(), Map.of());
					app.act(mine, "bat:EVERYTHING", Map.of());
					check(helper, !mine.feedbackOk() && battery(helper, bat).mode() == StorageMode.INPUT_ONLY, "an unknown mode is refused");
					app.act(mine, "bat:OUTPUT_ONLY", Map.of());
					check(helper, mine.feedbackOk() && battery(helper, bat).mode() == StorageMode.OUTPUT_ONLY, "discharge only, set by the owner");
				})
				.thenWaitUntil(() -> check(helper, lit(helper, lamp), "discharge only: the battery feeds the lamp"))
				.thenExecute(() -> {
					TestPower.generator(helper, gen); // a generator again: a discharge-only battery takes nothing from it
					mark.set(stored(helper, bat));
				})
				.thenIdle(20)
				.thenExecute(() -> {
					check(helper, stored(helper, bat) <= mark.get(), "discharge only: no charging from the surplus: " + mark.get() + " -> " + stored(helper, bat));
					battery(helper, bat).setMode(StorageMode.DISABLED);
					mark.set(stored(helper, bat));
				})
				.thenIdle(20)
				.thenExecute(() -> {
					check(helper, stored(helper, bat) == mark.get(), "off: neither charging nor discharging");
					battery(helper, bat).setMode(StorageMode.BOTH);
					mark.set(stored(helper, bat));
				})
				.thenIdle(20)
				.thenExecute(() -> check(helper, stored(helper, bat) > mark.get(), "normal again: it charges"))
				.thenSucceed();
	}

	@GameTest(maxTicks = 200, environment = "nextech-gametest:chunk_isolated_battery_mode")
	public void aBatteryKeepsItsModeAcrossAnUnload(GameTestHelper helper) {
		BlockPos bat = new BlockPos(2, 1, 2);
		AtomicReference<DeviceId> b = new AtomicReference<>();
		owned(helper, bat, EnergyContent.BATTERY, UUID.randomUUID());
		helper.startSequence()
				.thenWaitUntil(bound(helper, bat, b))
				.thenWaitUntil(() -> check(helper, battery(helper, bat).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).isPresent(), "storage"))
				.thenExecute(() -> {
					((SimpleEnergyStorage) battery(helper, bat).capabilities().get(NexTechCapabilities.ENERGY_STORAGE).orElseThrow()).restore(30_000, 0);
					check(helper, battery(helper, bat).setMode(StorageMode.INPUT_ONLY), "charge only");
					devices().chunkUnloaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(bat)));
				})
				.thenExecuteAfter(2, () -> {
					check(helper, devices().find(b.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.DORMANT)), "unloaded");
					check(helper, devices().states().get(b.get(), BatteryBlockEntity.STATE).mode() == StorageMode.INPUT_ONLY, "the stored mode");
					devices().chunkLoaded(helper.getLevel(), helper.getLevel().getChunkAt(helper.absolutePos(bat)));
				})
				.thenWaitUntil(() -> check(helper, devices().find(b.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)), "reloaded"))
				.thenIdle(2)
				.thenExecute(() -> check(helper, battery(helper, bat).mode() == StorageMode.INPUT_ONLY && stored(helper, bat) == 30_000,
						"reloaded with its mode and charge: " + battery(helper, bat).mode() + ", " + stored(helper, bat)))
				.thenSucceed();
	}
}
