package dev.grimm.tides;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** Real server players for tests. Call {@link #remove} when done. */
final class TestPlayers {

	@SuppressWarnings("removal")
	static ServerPlayer join(GameTestHelper context) {
		ServerPlayer player = context.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		// Without this a player cannot be damaged: the server is waiting for their client to load.
		player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
		Vec3 centre = context.absoluteVec(new Vec3(1.5, 2, 1.5));
		player.snapTo(centre.x, centre.y, centre.z);
		return player;
	}

	static void remove(GameTestHelper context, ServerPlayer... players) {
		for (ServerPlayer player : players) {
			context.getLevel().getServer().getPlayerList().remove(player);
		}
	}

	/** Put the stack in the player's hand and right-click with it. */
	static ItemStack use(ServerPlayer player, ItemStack stack) {
		player.setItemInHand(InteractionHand.MAIN_HAND, stack);
		stack.getItem().use(player.level(), player, InteractionHand.MAIN_HAND);
		return stack;
	}
}
