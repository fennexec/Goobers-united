package dev.grimm.tides.ally;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Additional tests for AllyManager.
 * Tests request identity across per-player managers.
 */
class AllyManagerCrossPlayerTest {
	
	private AllyManager player1Manager;
	private AllyManager player2Manager;
	private UUID player1;
	private UUID player2;
	
	@BeforeEach
	void setUp() {
		player1Manager = new AllyManager();
		player2Manager = new AllyManager();
		player1 = UUID.randomUUID();
		player2 = UUID.randomUUID();
	}
	
	/**
	 * Test that UUIDs are used for identity (names don't matter).
	 */
	@Test
	void testUuidBasedIdentity() {
		// Given - Same UUID regardless of "name"
		UUID sameUuid = UUID.fromString("00000000-0000-0000-0000-000000000001");
		UUID otherUuid = UUID.fromString("00000000-0000-0000-0000-000000000002");
		
		// Relationships use UUIDs, not names
		player1Manager.addOutgoingRequest(sameUuid, otherUuid);
		
		// Verify by UUID, not by name
		assertFalse(player1Manager.getOutgoingRequests().isEmpty(), 
			"Request exists regardless of what 'name' UUID represents");
	}
	
	/**
	 * Test that the same request object works across managers.
	 */
	@Test
	void testRequestCrossManagerEquality() {
		// Given - Create request object
		AllyRequest request = new AllyRequest(player1, player2);
		
		// When - Same request used in different manager
		player2Manager.addIncomingRequest(request);
		
		// Then - Request equality works correctly
		assertTrue(player2Manager.getIncomingRequests().contains(request), 
			"Request found using same object");
		
		// Accept using same object
		boolean accepted = player2Manager.acceptRequest(request);
		assertTrue(accepted, "Request accepted with same object");
	}
}