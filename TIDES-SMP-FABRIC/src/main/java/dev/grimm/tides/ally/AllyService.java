package dev.grimm.tides.ally;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.DimensionDataStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Ally system operations. Every change that affects two players goes through here,
 * so both sides always stay consistent.
 * Takes UUIDs so that offline players can be targeted. Server-side only.
 */
public class AllyService {

	/** Outcome of an ally operation. */
	public enum Result {
		SUCCESS,
		SELF,
		ALREADY_ALLIES,
		/** This player already sent the other a request. */
		ALREADY_SENT,
		/** The other player already sent this one a request; accept or deny that instead. */
		ALREADY_RECEIVED,
		NO_REQUEST,
		NOT_ALLIES
	}

	private static final Logger LOGGER = LoggerFactory.getLogger(AllyService.class);

	private final AllyStorage storage;
	private final Runnable save;

	AllyService(AllyStorage storage, Runnable save) {
		this.storage = storage;
		this.save = save;
	}

	/** The ally system of a running server. Call on the server thread. */
	public static AllyService get(MinecraftServer server) {
		DimensionDataStorage dataStorage = server.overworld().getDataStorage();
		return new AllyService(dataStorage.computeIfAbsent(AllyStorage.TYPE), dataStorage::scheduleSave);
	}

	private void changed() {
		storage.setDirty();
		save.run();
	}

	/** Send an ally request. It has no effect on alliances until the target accepts. */
	public Result sendRequest(UUID sender, UUID target) {
		Result result = addRequest(sender, target);
		if (result == Result.SUCCESS) {
			changed();
			LOGGER.info("Ally request from {} to {}", sender, target);
		}
		return result;
	}

	/** The request rules without saving or logging, also used when loading. */
	Result addRequest(UUID sender, UUID target) {
		if (sender.equals(target)) {
			return Result.SELF;
		}
		AllyManager senderManager = storage.getPlayerManager(sender);
		if (senderManager.hasAllyAsAlly(target)) {
			return Result.ALREADY_ALLIES;
		}
		if (senderManager.getIncomingRequests().contains(new AllyRequest(target, sender))) {
			return Result.ALREADY_RECEIVED;
		}
		AllyRequest request = new AllyRequest(sender, target);
		if (!senderManager.addOutgoingRequest(request)) {
			return Result.ALREADY_SENT;
		}
		storage.getPlayerManager(target).addIncomingRequest(request);
		return Result.SUCCESS;
	}

	/** Accept the request that {@code requester} sent to {@code player}. */
	public Result acceptRequest(UUID player, UUID requester) {
		if (player.equals(requester)) {
			return Result.SELF;
		}
		AllyRequest request = new AllyRequest(requester, player);
		if (!storage.getPlayerManager(player).acceptRequest(request)) {
			return Result.NO_REQUEST;
		}
		AllyManager requesterManager = storage.getPlayerManager(requester);
		requesterManager.removeOutgoingRequest(request);
		requesterManager.addAlly(player);
		changed();
		LOGGER.info("{} and {} are now allies", requester, player);
		return Result.SUCCESS;
	}

	/** Deny the request that {@code requester} sent to {@code player}. */
	public Result denyRequest(UUID player, UUID requester) {
		if (player.equals(requester)) {
			return Result.SELF;
		}
		AllyRequest request = new AllyRequest(requester, player);
		if (!storage.getPlayerManager(player).denyRequest(request)) {
			return Result.NO_REQUEST;
		}
		storage.getPlayerManager(requester).removeOutgoingRequest(request);
		changed();
		LOGGER.info("{} denied the ally request from {}", player, requester);
		return Result.SUCCESS;
	}

	/** End an alliance for both players. */
	public Result removeAlly(UUID player, UUID other) {
		if (!storage.getPlayerManager(player).removeAlly(other)) {
			return Result.NOT_ALLIES;
		}
		storage.getPlayerManager(other).removeAlly(player);
		changed();
		LOGGER.info("{} ended the alliance with {}", player, other);
		return Result.SUCCESS;
	}

	public boolean areAllies(UUID first, UUID second) {
		return storage.getPlayerManager(first).hasAllyAsAlly(second);
	}

	public List<UUID> getAllies(UUID player) {
		return storage.getPlayerManager(player).getAllies();
	}

	/** Players whose requests {@code player} has not yet answered. */
	public List<UUID> getIncomingRequesters(UUID player) {
		return storage.getPlayerManager(player).getIncomingRequests().stream().map(AllyRequest::getRequester).toList();
	}

	/** Players {@code player} has sent a still pending request to. */
	public List<UUID> getRequestedPlayers(UUID player) {
		return storage.getPlayerManager(player).getOutgoingRequests().stream().map(AllyRequest::getTarget).toList();
	}

	/** Record a player's current name so they can be targeted while offline. */
	public void rememberPlayer(UUID player, String name) {
		if (!name.equals(storage.names().put(player, name))) {
			changed();
		}
	}

	/** The last known name, or the UUID if the player has never been recorded. */
	public String nameOf(UUID player) {
		return storage.names().getOrDefault(player, player.toString());
	}

	/** Every player who has been recorded. */
	public Set<UUID> knownPlayers() {
		return Set.copyOf(storage.names().keySet());
	}

	/** The first of the candidates with this name, ignoring case. */
	public Optional<UUID> findByName(String name, Collection<UUID> candidates) {
		return candidates.stream().filter(id -> nameOf(id).equalsIgnoreCase(name)).findFirst();
	}
}
