package dev.grimm.tides.platform;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Which players to send something to. */
public final class PlayerLookup {

	private PlayerLookup() {}

	public static Collection<ServerPlayer> all(MinecraftServer server) {
		return server.getPlayerList().getPlayers();
	}

	public static Collection<ServerPlayer> level(ServerLevel level) {
		return level.players();
	}

	/** The players that see this entity, not counting the entity itself. */
	public static Collection<ServerPlayer> tracking(Entity entity) {
		if (!(entity.level() instanceof ServerLevel level)) {
			return List.of();
		}
		List<ServerPlayer> players = new ArrayList<>(level.getChunkSource().chunkMap.getPlayersWatching(entity));
		players.remove(entity);
		return players;
	}

	public static Collection<ServerPlayer> around(ServerLevel level, Vec3 position, double radius) {
		List<ServerPlayer> players = new ArrayList<>();
		for (ServerPlayer player : level.players()) {
			if (player.position().distanceToSqr(position) <= radius * radius) {
				players.add(player);
			}
		}
		return players;
	}
}
