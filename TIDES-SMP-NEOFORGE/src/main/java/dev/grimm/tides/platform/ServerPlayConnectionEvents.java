package dev.grimm.tides.platform;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/** A player joined or left the server. */
public final class ServerPlayConnectionEvents {

	@FunctionalInterface
	public interface Join {
		/** {@code sender} is unused and always null; it keeps the listener shape the code was written for. */
		void onPlayReady(ServerGamePacketListenerImpl handler, Object sender, MinecraftServer server);
	}

	@FunctionalInterface
	public interface Disconnect {
		void onPlayDisconnect(ServerGamePacketListenerImpl handler, MinecraftServer server);
	}

	public static final Event<Join> JOIN = EventFactory.createArrayBacked(Join.class,
			listeners -> (handler, sender, server) -> {
				for (Join listener : listeners) {
					listener.onPlayReady(handler, sender, server);
				}
			});

	public static final Event<Disconnect> DISCONNECT = EventFactory.createArrayBacked(Disconnect.class,
			listeners -> (handler, server) -> {
				for (Disconnect listener : listeners) {
					listener.onPlayDisconnect(handler, server);
				}
			});

	private ServerPlayConnectionEvents() {}
}
