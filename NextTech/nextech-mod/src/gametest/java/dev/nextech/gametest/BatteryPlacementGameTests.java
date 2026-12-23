package dev.nextech.gametest;

import com.mojang.authlib.GameProfile;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.network.NetworkContent;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * Battery banks phase 0 (docs/BATTERY_BANKS.md §5.3, §11): a refused placement through the server's
 * real item pipeline ({@code ServerPlayerGameMode.useItemOn} → {@code BlockItem.place}) leaves the
 * stack exactly as it was (count and components), in survival and in creative. Pins current
 * behaviour; no charged-item claims exist yet. The refusal by {@code getStateForPlacement} returning
 * null, which the bank-size check will use, is exercised on a device that already refuses that way
 * (a terminal on a ceiling, H3), because the battery has no such refusal today.
 */
public final class BatteryPlacementGameTests {
	private static ServerPlayer player(GameTestHelper helper, GameType mode) {
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "place-test"), false);
		ServerPlayer player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), cookie.gameProfile(), cookie.clientInformation());
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(mode);
		player.getInventory().clearContent();
		BlockPos at = helper.absolutePos(new BlockPos(0, 2, 0));
		player.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, Direction.EAST.toYRot(), 0);
		return player;
	}

	private static InteractionResult click(GameTestHelper helper, ServerPlayer player, BlockPos relative, Direction face) {
		BlockPos abs = helper.absolutePos(relative);
		Vec3 at = Vec3.atCenterOf(abs).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
		return player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
				new BlockHitResult(at, face, abs, false));
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	/** A stack of three with a component on it, so "unchanged" covers components, not just the count. */
	private static ItemStack stack(Block block) {
		ItemStack s = new ItemStack(block.asItem(), 3);
		s.set(DataComponents.CUSTOM_NAME, Component.literal("phase 0"));
		return s;
	}

	private static void refusalsKeepTheStack(GameTestHelper helper, GameType mode) {
		BlockPos support = new BlockPos(3, 1, 3);
		BlockPos blocked = new BlockPos(5, 1, 3);
		BlockPos crowded = new BlockPos(3, 1, 6);
		BlockPos ceiling = new BlockPos(6, 4, 6);
		helper.setBlock(support, Blocks.STONE);
		helper.setBlock(blocked, Blocks.STONE);
		helper.setBlock(blocked.above(), Blocks.STONE);
		helper.setBlock(crowded, Blocks.STONE);
		helper.setBlock(ceiling, Blocks.STONE);
		helper.spawnWithNoFreeWill(EntityType.PIG, crowded.above());
		ServerPlayer p = player(helper, mode);
		String m = mode.getName();
		try {
			ItemStack before = stack(EnergyContent.BATTERY);
			p.setItemInHand(InteractionHand.MAIN_HAND, before.copy());

			// 1. the target position is occupied by a block that cannot be replaced (BlockPlaceContext.canPlace)
			InteractionResult r = click(helper, p, blocked, Direction.UP);
			check(helper, !r.consumesAction() && helper.getBlockState(blocked.above()).is(Blocks.STONE), m + ": occupied target refused");
			check(helper, ItemStack.matches(before, p.getMainHandItem()), m + ": occupied target keeps the stack: " + p.getMainHandItem());

			// 2. an entity stands in the target position (BlockItem.canPlace: isUnobstructed)
			r = click(helper, p, crowded, Direction.UP);
			check(helper, !r.consumesAction() && helper.getBlockState(crowded.above()).isAir(), m + ": obstructed target refused");
			check(helper, ItemStack.matches(before, p.getMainHandItem()), m + ": obstructed target keeps the stack: " + p.getMainHandItem());

			// 3. getStateForPlacement returns null (the hook the bank-size check will use): a terminal has no ceiling mount
			ItemStack terminals = stack(NetworkContent.TERMINAL);
			p.setItemInHand(InteractionHand.MAIN_HAND, terminals.copy());
			r = click(helper, p, ceiling, Direction.DOWN);
			check(helper, !r.consumesAction() && helper.getBlockState(ceiling.below()).isAir(), m + ": getStateForPlacement null refused");
			check(helper, ItemStack.matches(terminals, p.getMainHandItem()), m + ": getStateForPlacement null keeps the stack: " + p.getMainHandItem());

			// 4. a successful placement: survival uses one, creative none; the rest keeps its components
			p.setItemInHand(InteractionHand.MAIN_HAND, before.copy());
			r = click(helper, p, support, Direction.UP);
			check(helper, r.consumesAction() && helper.getBlockState(support.above()).is(EnergyContent.BATTERY), m + ": placed");
			int expected = mode == GameType.CREATIVE ? 3 : 2;
			check(helper, p.getMainHandItem().getCount() == expected, m + ": count after a placement " + p.getMainHandItem().getCount());
			check(helper, ItemStack.isSameItemSameComponents(before, p.getMainHandItem()), m + ": components kept on the rest");
		} finally {
			helper.getLevel().getServer().getPlayerList().remove(p);
		}
	}

	@GameTest(maxTicks = 20)
	public void refusedPlacementKeepsTheStackInSurvival(GameTestHelper helper) {
		helper.startSequence().thenExecute(() -> refusalsKeepTheStack(helper, GameType.SURVIVAL)).thenSucceed();
	}

	@GameTest(maxTicks = 20)
	public void refusedPlacementKeepsTheStackInCreative(GameTestHelper helper) {
		helper.startSequence().thenExecute(() -> refusalsKeepTheStack(helper, GameType.CREATIVE)).thenSucceed();
	}
}
