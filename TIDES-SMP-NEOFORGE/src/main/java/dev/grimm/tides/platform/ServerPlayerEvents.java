package dev.grimm.tides.platform;

import net.minecraft.server.level.ServerPlayer;

/** Player respawn and leaving. */
public final class ServerPlayerEvents {

	@FunctionalInterface
	public interface AfterRespawn {
		/** {@code alive} is true when the player came back through the End portal rather than dying. */
		void afterRespawn(ServerPlayer oldPlayer, ServerPlayer newPlayer, boolean alive);
	}

	@FunctionalInterface
	public interface Leave {
		void onLeave(ServerPlayer player);
	}

	public static final Event<AfterRespawn> AFTER_RESPAWN = EventFactory.createArrayBacked(AfterRespawn.class,
			listeners -> (oldPlayer, newPlayer, alive) -> {
				for (AfterRespawn listener : listeners) {
					listener.afterRespawn(oldPlayer, newPlayer, alive);
				}
			});

	public static final Event<Leave> LEAVE = EventFactory.createArrayBacked(Leave.class,
			listeners -> player -> {
				for (Leave listener : listeners) {
					listener.onLeave(player);
				}
			});

	private ServerPlayerEvents() {}
}
