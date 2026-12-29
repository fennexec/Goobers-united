package dev.grimm.tides.platform;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/** Once per server tick, and once per level tick. */
public final class ServerTickEvents {

	@FunctionalInterface
	public interface ServerTick {
		void onTick(MinecraftServer server);
	}

	@FunctionalInterface
	public interface LevelTick {
		void onTick(ServerLevel level);
	}

	public static final Event<ServerTick> START_SERVER_TICK = server();
	public static final Event<ServerTick> END_SERVER_TICK = server();
	public static final Event<LevelTick> END_WORLD_TICK = EventFactory.createArrayBacked(LevelTick.class,
			listeners -> level -> {
				for (LevelTick listener : listeners) {
					listener.onTick(level);
				}
			});

	private ServerTickEvents() {}

	private static Event<ServerTick> server() {
		return EventFactory.createArrayBacked(ServerTick.class, listeners -> server -> {
			for (ServerTick listener : listeners) {
				listener.onTick(server);
			}
		});
	}
}
