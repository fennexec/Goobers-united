package dev.grimm.tides.platform;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/** An entity was added to or removed from a server level (including chunk loading and unloading). */
public final class ServerEntityEvents {

	@FunctionalInterface
	public interface Load {
		void onLoad(Entity entity, ServerLevel level);
	}

	@FunctionalInterface
	public interface Unload {
		void onUnload(Entity entity, ServerLevel level);
	}

	public static final Event<Load> ENTITY_LOAD = EventFactory.createArrayBacked(Load.class,
			listeners -> (entity, level) -> {
				for (Load listener : listeners) {
					listener.onLoad(entity, level);
				}
			});

	public static final Event<Unload> ENTITY_UNLOAD = EventFactory.createArrayBacked(Unload.class,
			listeners -> (entity, level) -> {
				for (Unload listener : listeners) {
					listener.onUnload(entity, level);
				}
			});

	private ServerEntityEvents() {}
}
