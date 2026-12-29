package dev.grimm.tides.ally;

import java.util.Objects;
import java.util.UUID;

/**
 * Represents an ally relationship between two players.
 * Records who sent the request and who received it. The alliance itself is mutual.
 */
public class AllyRelationship {
	
	private final UUID requester;
	private final UUID target;
	
	public AllyRelationship(UUID requester, UUID target) {
		if (requester.equals(target)) {
			throw new IllegalArgumentException("Cannot create relationship with self");
		}
		this.requester = requester;
		this.target = target;
	}
	
	public UUID getRequester() {
		return requester;
	}
	
	public UUID getTarget() {
		return target;
	}
	
	/**
	 * Check if this relationship represents player having other as ally.
	 */
	public boolean containsPlayer(UUID player) {
		return requester.equals(player) && !target.equals(player);
	}
	
	/**
	 * Get the ally player from this relationship.
	 * Returns the target if called from requester's perspective.
	 */
	public UUID getAllyOf(UUID player) {
		if (requester.equals(player)) {
			return target;
		}
		if (target.equals(player)) {
			return requester;
		}
		throw new IllegalArgumentException(player + " is not part of this relationship");
	}
	
	@Override
	public boolean equals(Object o) {
		if (this == o) return true;
		if (o == null || getClass() != o.getClass()) return false;
		
		AllyRelationship that = (AllyRelationship) o;
		return requester.equals(that.requester) &&
			   target.equals(that.target);
	}
	
	@Override
	public int hashCode() {
		return Objects.hash(requester, target);
	}
	
	@Override
	public String toString() {
		return "AllyRelationship{requester=" + requester + ", target=" + target + "}";
	}
}
