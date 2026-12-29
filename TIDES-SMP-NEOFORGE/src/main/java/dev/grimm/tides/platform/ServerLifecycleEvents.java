package dev.grimm.tides.platform;

import net.minecraft.server.MinecraftServer;

/** Server start and stop. Fed by NeoForge's server lifecycle events in {@link Platform}. */
public final class ServerLifecycleEvents {

	@FunctionalInterface
	public interface ServerCallback {
		void accept(MinecraftServer server);
	}

	public static final Event<ServerCallback> SERVER_STARTING = create();
	public static final Event<ServerCallback> SERVER_STARTED = create();
	public static final Event<ServerCallback> SERVER_STOPPING = create();
	public static final Event<ServerCallback> SERVER_STOPPED = create();

	private ServerLifecycleEvents() {}

	private static Event<ServerCallback> create() {
		return EventFactory.createArrayBacked(ServerCallback.class, listeners -> server -> {
			for (ServerCallback listener : listeners) {
				listener.accept(server);
			}
		});
	}
}
