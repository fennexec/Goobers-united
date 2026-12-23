package com.example.moodlamp;

import dev.nextech.api.NexTechApi;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceDirectory;
import dev.nextech.api.feature.DeviceFeatures;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Runs in a real server world: {@code ./gradlew runGameTest}. */
public final class MoodLampGameTests {
	private static final BlockPos GENERATOR = new BlockPos(1, 2, 1);

	private static Block nextech(String name) {
		return BuiltInRegistries.BLOCK.getValue(ResourceLocation.fromNamespaceAndPath("nextech", name));
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	/** Fills the generator with NexTech's operator command, once it is a device. */
	private static void fuel(GameTestHelper helper) {
		BlockPos p = helper.absolutePos(GENERATOR);
		var server = helper.getLevel().getServer();
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(helper.getLevel()).withSuppressedOutput(),
				"nextech energy fuel " + p.getX() + " " + p.getY() + " " + p.getZ() + " 1000000");
	}

	private static DeviceFeatures features(GameTestHelper helper, BlockPos pos) {
		DeviceDirectory devices = NexTechApi.get().devices().orElseThrow();
		return devices.capability(helper.getBlockEntity(pos, LampBlockEntity.class).deviceId().orElseThrow(), NexTechCapabilities.FEATURES).orElseThrow();
	}

	/** Gold cable from the generator to the lamp: it lights; a feature sets colour and power as a laptop or automation would. */
	@GameTest(maxTicks = 100)
	public void theLampLightsOverGoldCable(GameTestHelper helper) {
		BlockPos lamp = new BlockPos(4, 2, 1);
		helper.setBlock(GENERATOR, nextech("generator"));
		helper.setBlock(lamp, MoodLamp.LAMP);
		for (int x = 1; x <= 4; x++) {
			helper.setBlock(new BlockPos(x, 1, 1), Blocks.STONE);
		}
		helper.startSequence()
				.thenIdle(3)
				.thenExecute(() -> {
					fuel(helper);
					check(helper, !helper.getBlockState(lamp).getValue(LampBlock.LIT), "dark without a cable");
					layCables(helper);
				})
				.thenWaitUntil(() -> check(helper, helper.getBlockState(lamp).getValue(LampBlock.LIT), "lit"))
				.thenExecute(() -> {
					DeviceFeatures features = features(helper, lamp);
					check(helper, features.set("colour", "blue").done() && features.state("colour").equals("blue"), "blue");
					check(helper, features.set("power", "off").done(), "off");
				})
				.thenWaitUntil(() -> check(helper, features(helper, lamp).state("light").equals("dark"), "dark when off"))
				.thenSucceed();
	}

	/** Uses the cable item on the stone under generator and lamp, as a player does. */
	@SuppressWarnings("removal") // the only mock player that is a real server player
	private static void layCables(GameTestHelper helper) {
		var player = helper.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(MoodLamp.GOLD_CABLE, 4));
		for (int x = 1; x <= 4; x++) {
			BlockPos at = helper.absolutePos(new BlockPos(x, 1, 1));
			player.snapTo(at.getX() + 0.5, at.getY() + 3, at.getZ() - 1);
			player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
					new BlockHitResult(Vec3.atCenterOf(at).add(0, 0, -0.5), Direction.NORTH, at, false));
		}
		check(helper, player.getMainHandItem().isEmpty(), "four cables laid, left: " + player.getMainHandItem());
		helper.getLevel().getServer().getPlayerList().remove(player);
	}

	/** The Charging Pad fills an energy cell that is put on it. */
	@GameTest(maxTicks = 100)
	public void theChargingPadFillsACell(GameTestHelper helper) {
		BlockPos pad = GENERATOR.east();
		helper.setBlock(GENERATOR, nextech("generator"));
		helper.setBlock(pad, nextech("charging_pad"));
		helper.startSequence()
				.thenIdle(3)
				.thenExecute(() -> {
					fuel(helper);
					((Container) helper.getLevel().getBlockEntity(helper.absolutePos(pad))).setItem(0, new ItemStack(MoodLamp.ENERGY_CELL));
				})
				.thenWaitUntil(() -> check(helper, EnergyCellItem.energy(((Container) helper.getLevel().getBlockEntity(helper.absolutePos(pad))).getItem(0)) > 0,
						"it charges"))
				.thenSucceed();
	}
}
