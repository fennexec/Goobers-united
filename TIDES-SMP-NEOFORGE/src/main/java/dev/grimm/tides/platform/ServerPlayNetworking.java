package dev.grimm.tides.platform;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;

/** Packets from clients to the server, and sending packets to one player. */
public final class ServerPlayNetworking {

	public record Context(ServerPlayer player, MinecraftServer server) {}

	@FunctionalInterface
	public interface PlayPayloadHandler<T extends CustomPacketPayload> {
		void receive(T payload, Context context);
	}

	static final Map<CustomPacketPayload.Type<?>, PlayPayloadHandler<?>> HANDLERS = new HashMap<>();

	private ServerPlayNetworking() {}

	/** Runs on the server thread. */
	public static <T extends CustomPacketPayload> void registerGlobalReceiver(CustomPacketPayload.Type<T> type,
			PlayPayloadHandler<T> handler) {
		HANDLERS.put(type, handler);
	}

	public static void send(ServerPlayer player, CustomPacketPayload payload) {
		PacketDistributor.sendToPlayer(player, payload);
	}

	/** False for a client without this mod, which would not understand the packet. */
	public static boolean canSend(ServerPlayer player, CustomPacketPayload.Type<?> type) {
		return player.connection != null && player.connection.hasChannel(type);
	}
}
