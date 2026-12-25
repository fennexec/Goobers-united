package dev.grimm.tides.ally;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static dev.grimm.tides.ally.AllyService.Result.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for AllyService.
 * Tests service layer methods using UUIDs.
 */
class AllyServiceTest {
	
	private AllyStorage storage;
	private UUID player1;
	private UUID player2;
	private AllyService service;
	
	@BeforeEach
	void setUp() {
		storage = new AllyStorage();
		player1 = UUID.randomUUID();
		player2 = UUID.randomUUID();
		service = new AllyService(storage, () -> {});
	}
	
	@Test
	void testGetAlliesEmpty() {
		AllyManager manager = storage.getPlayerManager(player1);
		List<UUID> allies = manager.getAllies();
		
		assertNotNull(allies);
		assertTrue(allies.isEmpty());
	}
	
	@Test
	void testAllyRequestCreation() {
		AllyRequest request = new AllyRequest(player1, player2);
		
		assertNotNull(request);
		assertEquals(player1, request.getRequester());
		assertEquals(player2, request.getTarget());
	}
	
	@Test
	void testSelfRequestRejection() {
		assertThrows(IllegalArgumentException.class, () -> {
			new AllyRequest(player1, player1);
		});
	}
	
	@Test
	void testRequestEquality() {
		AllyRequest request1 = new AllyRequest(player1, player2);
		AllyRequest request2 = new AllyRequest(player1, player2);
		AllyRequest request3 = new AllyRequest(player2, player1);
		
		assertEquals(request1, request2);
		assertFalse(request1.equals(request3));
	}

	@Test
	void requestReachesTargetWithoutCreatingAlliance() {
		assertEquals(SUCCESS, service.sendRequest(player1, player2));
		assertTrue(storage.getPlayerManager(player2).getIncomingRequests().contains(new AllyRequest(player1, player2)));
		assertFalse(service.areAllies(player1, player2));
		assertFalse(service.areAllies(player2, player1));
	}

	@Test
	void acceptMakesBothPlayersAllies() {
		service.sendRequest(player1, player2);
		assertEquals(SUCCESS, service.acceptRequest(player2, player1));
		assertEquals(List.of(player2), service.getAllies(player1));
		assertEquals(List.of(player1), service.getAllies(player2));
		assertTrue(storage.getPlayerManager(player1).getOutgoingRequests().isEmpty());
		assertTrue(storage.getPlayerManager(player2).getIncomingRequests().isEmpty());
	}

	@Test
	void senderCannotAcceptOwnRequest() {
		service.sendRequest(player1, player2);
		assertEquals(NO_REQUEST, service.acceptRequest(player1, player2));
		assertFalse(service.areAllies(player1, player2));
	}

	@Test
	void denyClearsBothSidesAndAllowsNewRequest() {
		service.sendRequest(player1, player2);
		assertEquals(SUCCESS, service.denyRequest(player2, player1));
		assertTrue(storage.getPlayerManager(player1).getOutgoingRequests().isEmpty());
		assertEquals(NO_REQUEST, service.acceptRequest(player2, player1));
		assertEquals(SUCCESS, service.sendRequest(player1, player2));
	}

	@Test
	void conflictingRequestsAreBlocked() {
		assertEquals(SELF, service.sendRequest(player1, player1));
		service.sendRequest(player1, player2);
		assertEquals(ALREADY_SENT, service.sendRequest(player1, player2));
		assertEquals(ALREADY_RECEIVED, service.sendRequest(player2, player1));
		service.acceptRequest(player2, player1);
		assertEquals(ALREADY_ALLIES, service.sendRequest(player1, player2));
		assertEquals(ALREADY_ALLIES, service.sendRequest(player2, player1));
	}

	@Test
	void removeEndsAllianceForBoth() {
		service.sendRequest(player1, player2);
		service.acceptRequest(player2, player1);
		assertEquals(SUCCESS, service.removeAlly(player1, player2));
		assertFalse(service.areAllies(player1, player2));
		assertFalse(service.areAllies(player2, player1));
		assertEquals(NOT_ALLIES, service.removeAlly(player2, player1));
	}

	@Test
	void namesResolveAmongCandidatesIgnoringCase() {
		service.rememberPlayer(player1, "Alice");
		service.rememberPlayer(player2, "Bob");
		assertEquals(player2, service.findByName("bob", service.knownPlayers()).orElseThrow());
		assertTrue(service.findByName("Bob", List.of(player1)).isEmpty());
		assertTrue(service.findByName("Nobody", service.knownPlayers()).isEmpty());
		assertEquals("Alice", service.nameOf(player1));
	}
}
