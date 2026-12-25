package dev.grimm.tides.ally;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for AllyManager.
 * Tests one player's side of the ally state.
 */
class AllyManagerTest {
	
	private AllyManager manager;
	private UUID player1;
	private UUID player2;
	
	@BeforeEach
	void setUp() {
		manager = new AllyManager();
		player1 = UUID.randomUUID();
		player2 = UUID.randomUUID();
	}
	
	@Test
	void testAddOutgoingRequest() {
		// When
		boolean result = manager.addOutgoingRequest(player1, player2);
		
		// Then
		assertTrue(result, "Outgoing request should be added");
		assertFalse(manager.getOutgoingRequests().isEmpty(), "Should have 1 outgoing request");
	}
	
	@Test
	void testPreventSelfRequest() {
		// When
		boolean result = manager.addOutgoingRequest(player1, player1);
		
		// Then
		assertFalse(result, "Self-request should be rejected");
		assertTrue(manager.getOutgoingRequests().isEmpty(), "No outgoing requests");
	}
	
	@Test
	void testPreventDuplicateRequest() {
		// Given
		manager.addOutgoingRequest(player1, player2);
		
		// When
		boolean result = manager.addOutgoingRequest(player1, player2);
		
		// Then
		assertFalse(result, "Duplicate request should be rejected");
		assertEquals(1, manager.getOutgoingRequests().size(), "Still have only 1 request");
	}
	
	@Test
	void testAddIncomingRequest() {
		// Given
		AllyRequest request = new AllyRequest(player1, player2);
		
		// When
		manager.addIncomingRequest(request);
		
		// Then
		assertFalse(manager.getIncomingRequests().isEmpty(), "Should have 1 incoming request");
		assertTrue(manager.getIncomingRequests().contains(request));
	}
	
	@Test
	void testAcceptRequest() {
		// Given
		AllyRequest request = new AllyRequest(player1, player2);
		manager.addIncomingRequest(request);
		
		// When
		boolean result = manager.acceptRequest(request);
		
		// Then
		assertTrue(result, "Request should be accepted");
		assertTrue(manager.getOutgoingRequests().isEmpty(), "No outgoing requests after acceptance");
		assertTrue(manager.getIncomingRequests().isEmpty(), "No incoming requests after acceptance");
		assertFalse(manager.getAllies().isEmpty(), "Should have 1 ally");
	}
	
	@Test
	void testAcceptNonExistentRequest() {
		// When
		AllyRequest nonExistent = new AllyRequest(player1, player2);
		boolean result = manager.acceptRequest(nonExistent);
		
		// Then
		assertFalse(result, "Should fail to accept non-existent request");
		assertTrue(manager.getIncomingRequests().isEmpty(), "No incoming requests");
	}
	
	@Test
	void testDenyRequest() {
		// Given
		AllyRequest request = new AllyRequest(player1, player2);
		manager.addIncomingRequest(request);
		
		// When
		boolean result = manager.denyRequest(request);
		
		// Then
		assertTrue(result, "Request should be denied");
		assertTrue(manager.getIncomingRequests().isEmpty(), "No incoming requests after denial");
	}
	
	@Test
	void testGetAllies() {
		// Given
		AllyRequest request1 = new AllyRequest(player1, player2);
		AllyRequest request2 = new AllyRequest(UUID.randomUUID(), player2);
		manager.addIncomingRequest(request1);
		manager.addIncomingRequest(request2);
		manager.acceptRequest(request1);
		
		// When
		List<UUID> allies = manager.getAllies();
		
		// Then
		assertEquals(1, allies.size(), "Should have 1 ally after acceptance");
		assertTrue(allies.contains(player1), "Should contain player1 as ally");
	}
	
	@Test
	void testHasAllyAsAlly() {
		// Given
		AllyRequest request = new AllyRequest(player1, player2);
		manager.addIncomingRequest(request);
		manager.acceptRequest(request);
		
		// When/Then
		assertTrue(manager.hasAllyAsAlly(player1), "player2 should have player1 as ally");
		assertFalse(manager.hasAllyAsAlly(UUID.randomUUID()), "player2 should not have random player as ally");
	}
	
	@Test
	void testRemoveAlly() {
		// Given
		AllyRequest request = new AllyRequest(player1, player2);
		manager.addIncomingRequest(request);
		manager.acceptRequest(request);
		
		// When
		boolean result = manager.removeAlly(player1);
		
		// Then
		assertTrue(result, "Ally should be removed");
		assertTrue(manager.getAllies().isEmpty(), "No allies after removal");
	}
	
	@Test
	void testRemoveNonExistentAlly() {
		// When
		boolean result = manager.removeAlly(player1);
		
		// Then
		assertFalse(result, "Should fail to remove non-existent ally");
	}
	
	@Test
	void testClearAll() {
		// Given
		manager.addOutgoingRequest(player1, player2);
		AllyRequest request = new AllyRequest(player1, player2);
		manager.addIncomingRequest(request);
		manager.acceptRequest(request);
		
		// When
		manager.clearAll();
		
		// Then
		assertTrue(manager.getOutgoingRequests().isEmpty(), "Outgoing requests cleared");
		assertTrue(manager.getIncomingRequests().isEmpty(), "Incoming requests cleared");
		assertTrue(manager.getAllies().isEmpty(), "Allies cleared");
	}
}
