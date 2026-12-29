package dev.grimm.tides.ally;

/**
 * Status of an ally relationship request.
 */
public enum AllyRequestStatus {
	/**
	 * Request has not been accepted or rejected.
	 */
	PENDING,
	
	/**
	 * Request was accepted and relationship is active.
	 */
	ACCEPTED,
	
	/**
	 * Request was rejected.
	 */
	REJECTED,
	
	/**
	 * Relationship was removed.
	 */
	REMOVED
}
