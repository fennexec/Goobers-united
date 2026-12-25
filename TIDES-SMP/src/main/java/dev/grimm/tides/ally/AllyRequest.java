package dev.grimm.tides.ally;

import java.util.Objects;
import java.util.UUID;

/**
 * Represents a pending ally relationship request.
 * A request is sent from requester TO target.
 * When target accepts, both players become allies.
 */
public class AllyRequest {
	
	private final UUID requester;
	private final UUID target;
	
	public AllyRequest(UUID requester, UUID target) {
		if (requester.equals(target)) {
			throw new IllegalArgumentException("Cannot request oneself");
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
	
	@Override
	public boolean equals(Object o) {
		if (this == o) return true;
		if (o == null || getClass() != o.getClass()) return false;
		
		AllyRequest that = (AllyRequest) o;
		return requester.equals(that.requester) &&
			   target.equals(that.target);
	}
	
	@Override
	public int hashCode() {
		return Objects.hash(requester, target);
	}
	
	@Override
	public String toString() {
		return "AllyRequest{" +
			   "requester=" + requester +
			   ", target=" + target +
			   '}';
	}
}
