package dev.grimm.tides.ally;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Manages ally relationships for a single player.
 * Handles pending requests and mutual relationships.
 * Relationships are mutual: if A and B are allies, both have each other in their ally list.
 */
public class AllyManager {
	
	/** Pending requests that this player has made (outgoing). */
	private final Set<AllyRequest> outgoingRequests = new HashSet<>();
	
	/** Pending requests that this player has received (incoming). */
	private final Set<AllyRequest> incomingRequests = new HashSet<>();
	
	/** Active mutual relationships: players who this player is allied with. */
	private final Set<UUID> activeAllies = new HashSet<>();
	
	
	public AllyManager() {}
	
	/**
	 * Add an outgoing request (this player requests someone to be their ally).
	 * @param requesterUuid the UUID of the requester (this player)
	 * @param targetUuid the UUID of the target player
	 * @return true if request was added successfully, false if invalid or duplicate
	 */
	public boolean addOutgoingRequest(UUID requesterUuid, UUID targetUuid) {
		// Prevent self-request (check UUIDs before creating request)
		if (requesterUuid.equals(targetUuid)) {
			return false;
		}
		
		// Prevent duplicate request
		for (AllyRequest existing : outgoingRequests) {
		if (existing.getRequester().equals(requesterUuid) && 
				existing.getTarget().equals(targetUuid)) {
			return false;
		}
		}
		
		outgoingRequests.add(new AllyRequest(requesterUuid, targetUuid));
		return true;
	}
	
	/**
	 * Add an existing outgoing request.
	 * @param request the request to add
	 * @return true if request was added successfully
	 */
	public boolean addOutgoingRequest(AllyRequest request) {
		// Already validated in constructor, just check duplicate
		for (AllyRequest existing : outgoingRequests) {
		if (existing.equals(request)) {
			return false;
		}
		}
		outgoingRequests.add(request);
		return true;
	}
	
	/**
	 * Get all pending outgoing requests.
	 */
	public Set<AllyRequest> getOutgoingRequests() {
		return new HashSet<>(outgoingRequests);
	}
	
	/**
	 * Get all pending incoming requests (someone requested to be my ally).
	 */
	public Set<AllyRequest> getIncomingRequests() {
		return new HashSet<>(incomingRequests);
	}
	
	/**
	 * Add an incoming request.
	 */
	public void addIncomingRequest(AllyRequest request) {
		incomingRequests.add(request);
	}
	
	/**
	 * Accept an incoming request.
	 * Only updates this player's side; {@link AllyService} updates the requester's side.
	 * @param request the request to accept
	 * @return true if request was accepted, false if not found
	 */
	public boolean acceptRequest(AllyRequest request) {
		if (!incomingRequests.remove(request)) {
			return false;
		}
		activeAllies.add(request.getRequester());
		return true;
	}
	
	/**
	 * Deny an incoming request.
	 * @param request the request to deny
	 * @return true if request was denied, false if not found
	 */
	public boolean denyRequest(AllyRequest request) {
		return incomingRequests.remove(request);
	}
	
	/**
	 * Get list of allies for a player.
	 * @return list of ally UUIDs
	 */
	public List<UUID> getAllies() {
		return new ArrayList<>(activeAllies);
	}
	
	/**
	 * Check if this player has another as an ally.
	 * @param other the other player UUID to check
	 * @return true if this player has other as an ally
	 */
	public boolean hasAllyAsAlly(UUID other) {
		return activeAllies.contains(other);
	}
	
	/**
	 * Get count of active allies.
	 */
	public int getAllyCount() {
		return activeAllies.size();
	}
	
	/**
	 * Remove an ally.
	 * @param other the other player UUID to remove
	 * @return true if removed, false if not found
	 */
	public boolean removeAlly(UUID other) {
		return activeAllies.remove(other);
	}
	
	/**
	 * Clear all outgoing requests.
	 */
	public void clearOutgoingRequests() {
		outgoingRequests.clear();
	}
	
	/**
	 * Clear all incoming requests and active allies.
	 */
	public void clearAll() {
		outgoingRequests.clear();
		incomingRequests.clear();
		activeAllies.clear();
	}

	/**
	 * Add an ally.
	 * @param other the other player UUID to add as an ally
	 * @return true if added successfully, false if already an ally
	 */
	public boolean addAlly(UUID other) {
		return activeAllies.add(other);
	}

	/**
	 * Remove an outgoing request.
	 * @param request the request to remove
	 * @return true if removed, false if not found
	 */
	public boolean removeOutgoingRequest(AllyRequest request) {
		return outgoingRequests.remove(request);
	}
}