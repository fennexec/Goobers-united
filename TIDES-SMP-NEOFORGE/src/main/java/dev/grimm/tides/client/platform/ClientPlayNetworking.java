package dev.grimm.tides.client.platform;

import dev.grimm.tides.platform.Platform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.PacketDistributor;

/** Packets from the server to this client, and sending packets to the server. Client only. */
public final class ClientPlayNetworking {

	public record Context(Minecraft client, LocalPlayer player) {}

	@FunctionalInterface
	public interface PlayPayloadHandler<T extends CustomPacketPayload> {
		void receive(T payload, Context context);
	}

	private ClientPlayNetworking() {}

	/** Runs on the client thread. */
	@SuppressWarnings("unchecked")
	public static <T extends CustomPacketPayload> void registerGlobalReceiver(CustomPacketPayload.Type<T> type,
			PlayPayloadHandler<T> handler) {
		Platform.CLIENT_HANDLERS.put(type, (payload, context) -> {
			Minecraft client = Minecraft.getInstance();
			if (client.player != null) {
				handler.receive((T) payload, new Context(client, client.player));
			}
		});
	}

	public static void send(CustomPacketPayload payload) {
		PacketDistributor.sendToServer(payload);
	}
}
