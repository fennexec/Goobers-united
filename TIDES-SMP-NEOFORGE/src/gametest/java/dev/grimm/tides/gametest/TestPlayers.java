package dev.grimm.tides.gametest;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** Real server players for tests. Call {@link #remove} when done. */
final class TestPlayers {

	private static final java.util.concurrent.atomic.AtomicInteger NEXT = new java.util.concurrent.atomic.AtomicInteger();

	/**
	 * A server player with a connection to nowhere, in survival. (Minecraft's own mock player always
	 * counts as creative and every one has the same name; these tests need neither.)
	 */
	static ServerPlayer join(GameTestHelper context) {
		var server = context.getLevel().getServer();
		String name = "test" + NEXT.incrementAndGet();
		var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(
				new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), name), false);
		ServerPlayer player = new ServerPlayer(server, context.getLevel(), cookie.gameProfile(), cookie.clientInformation());
		var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
		new io.netty.channel.embedded.EmbeddedChannel(connection);
		// The connection goes nowhere, but it accepts what a real client with this mod would.
		var channels = net.neoforged.neoforge.network.registration.ChannelAttributes.getOrCreateCommonChannels(
				connection, net.minecraft.network.ConnectionProtocol.PLAY);
		channels.add(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("neoforge", "sync_attachments"));
		channels.addAll(dev.grimm.tides.platform.PayloadTypeRegistry.ids());
		server.getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(GameType.SURVIVAL);
		// A new player cannot be hurt for three seconds, counted down in a tick these players never get.
		try {
			var field = ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");
			field.setAccessible(true);
			field.setInt(player, 0);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Could not make the test player vulnerable", e);
		}
		Vec3 centre = context.absoluteVec(new Vec3(1.5, 2, 1.5));
		player.teleportTo(context.getLevel(), centre.x, centre.y, centre.z, 0, 0);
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
