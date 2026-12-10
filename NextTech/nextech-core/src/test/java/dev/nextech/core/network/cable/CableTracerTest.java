package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.core.network.cable.CableObservation.Connected;
import dev.nextech.core.network.cable.CableObservation.Empty;
import dev.nextech.core.network.cable.CableObservation.Invalid;
import dev.nextech.core.network.cable.CableObservation.InvalidReason;
import dev.nextech.core.network.cable.CableObservation.Unknown;
import dev.nextech.core.network.cable.CableObservation.UnknownReason;
import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.nextech.core.network.cable.CableFace.DOWN;
import static dev.nextech.core.network.cable.CableFace.EAST;
import static dev.nextech.core.network.cable.CableFace.NORTH;
import static dev.nextech.core.network.cable.CableFace.SOUTH;
import static dev.nextech.core.network.cable.CableFace.UP;
import static dev.nextech.core.network.cable.CableFace.WEST;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** Every row of the C3 and D3 tables (docs/NETWORK_SYSTEM.md §17.9). */
final class CableTracerTest extends CableFixture {
	private void assertInvalid(InvalidReason reason, CableObservation observation) {
		Invalid invalid = assertInstanceOf(Invalid.class, observation, () -> "expected INVALID " + reason + ", got " + observation);
		assertEquals(reason, invalid.reason());
	}

	private void assertUnknown(UnknownReason reason, CableObservation observation) {
		Unknown unknown = assertInstanceOf(Unknown.class, observation, () -> "expected UNKNOWN " + reason + ", got " + observation);
		assertEquals(reason, unknown.reason());
	}

	@Test
	void straightRunConnectsBothWays() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(6, 0));
		world.run(at(0, 0), EAST, 5, true);
		assertEquals(new Connected(port(b), 5), trace(port(a)));
		assertEquals(new Connected(port(a), 5), trace(port(b)));
	}

	@Test
	void turnsAndClimbsConnect() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(3, 65, 1));
		world.link(at(1, 0), WEST);
		world.link(at(1, 0), EAST);
		world.link(at(2, 0), SOUTH);
		world.link(at(2, 1), UP);
		world.link(at(2, 65, 1), EAST);
		assertEquals(new Connected(port(b), 4), trace(port(a)));
		assertEquals(new Connected(port(a), 4), trace(port(b)));
	}

	@Test
	void runAcrossChunkBorderConnects() {
		DeviceId a = endpoint(1, at(10, 0));
		DeviceId b = endpoint(2, at(30, 0));
		world.run(at(10, 0), EAST, 19, true);
		assertEquals(new Connected(port(b), 19), trace(port(a)));
	}

	@Test
	void noCableIsEmpty() {
		DeviceId a = endpoint(1, at(0, 0));
		world.cell(at(1, 0), EAST.bit()); // a cell next to it that does not point at it
		assertInstanceOf(Empty.class, trace(port(a)));
	}

	@Test
	void twoCablesOnOneInterfaceAreInvalid() {
		DeviceId a = endpoint(1, at(0, 0));
		world.link(at(1, 0), WEST);
		world.link(at(0, 1), NORTH);
		assertInvalid(InvalidReason.TWO_CABLES, trace(port(a)));
	}

	@Test
	void twoKnownCablesAreInvalidEvenBesideAnUnknownFace() {
		DeviceId a = endpoint(1, at(15, 0));
		world.link(at(15, 65, 0), DOWN);
		world.link(at(15, 63, 0), UP);
		world.unload(at(16, 0));
		assertInvalid(InvalidReason.TWO_CABLES, trace(port(a)));
	}

	@Test
	void oneCableBesideAnUnknownFaceIsUnknown() {
		DeviceId a = endpoint(1, at(15, 0));
		endpoint(2, at(15, 4));
		world.run(at(15, 0), SOUTH, 3, true);
		world.unload(at(16, 0));
		assertUnknown(UnknownReason.POSITION, trace(port(a)));
	}

	@Test
	void deadEndIsInvalid() {
		DeviceId a = endpoint(1, at(0, 0));
		world.run(at(0, 0), EAST, 3, false);
		assertInvalid(InvalidReason.DEAD_END, trace(port(a)));
	}

	@Test
	void bitIntoEmptyKnownPositionIsDangling() {
		DeviceId a = endpoint(1, at(0, 0));
		world.run(at(0, 0), EAST, 3, true); // the last cell points east at nothing
		assertInvalid(InvalidReason.DANGLING, trace(port(a)));
	}

	@Test
	void oneSidedCellBitIsKnownInconsistent() {
		DeviceId a = endpoint(1, at(0, 0));
		world.run(at(0, 0), EAST, 3, true);
		world.cell(at(4, 0), EAST.bit()); // a cell there, but without the bit back west
		assertInvalid(InvalidReason.ONE_SIDED, trace(port(a)));
	}

	@Test
	void hostFaceWithoutWiredMappingIsKnownInconsistent() {
		DeviceId a = endpoint(1, at(0, 0));
		bridge(2, at(4, 0), 1, table(0, 0, 0, 0, CableWorld.NO_PORT, 0));
		world.run(at(0, 0), EAST, 3, true);
		assertInvalid(InvalidReason.NO_PORT, trace(port(a)));
	}

	@Test
	void farInterfaceThatIsNotWiredIsNoPort() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = world.device(TestCableWorld.id(2), at(4, 0), table(1, 1, 1, 1, 1, 1));
		assertEquals(dev.nextech.api.network.NetworkConfigResult.OK,
				engine.register(b, NetworkRole.ENDPOINT, List.of(InterfaceSpec.wired(), InterfaceSpec.wirelessClient())));
		world.run(at(0, 0), EAST, 3, true);
		assertInvalid(InvalidReason.NO_PORT, trace(port(a)));
	}

	@Test
	void runBackToTheSameDeviceIsInvalid() {
		int none = CableWorld.NO_PORT;
		DeviceId a = bridge(1, at(0, 0), 2, table(none, none, 1, none, none, 0));
		// east (interface 0) out, round and back into the north face (interface 1)
		world.cell(at(1, 0), WEST.bit() | NORTH.bit());
		world.cell(at(1, -1), SOUTH.bit() | WEST.bit());
		world.cell(at(0, -1), EAST.bit() | SOUTH.bit());
		assertInvalid(InvalidReason.SAME_DEVICE, trace(port(a, 0)));
	}

	@Test
	void deviceOnACellObstructsIt() {
		DeviceId a = endpoint(1, at(0, 0));
		endpoint(2, at(5, 0));
		world.run(at(0, 0), EAST, 4, true);
		world.hosts.put(at(2, 0).key(), HostRead.UNBOUND);
		assertInvalid(InvalidReason.OBSTRUCTED, trace(port(a)));
	}

	@Test
	void overLinkedCellIsInvalidLocally() {
		DeviceId a = endpoint(1, at(0, 0));
		world.run(at(0, 0), EAST, 3, true);
		world.cell(at(2, 0), WEST.bit() | EAST.bit() | UP.bit());
		world.unload(at(20, 0)); // unknown elsewhere does not matter: the proof is local
		assertInvalid(InvalidReason.OVERLINKED, trace(port(a)));
	}

	@Test
	void cyclesAreRejected() {
		DeviceId a = endpoint(1, at(0, 0));
		world.link(at(1, 0), WEST);
		world.link(at(1, 0), EAST);
		world.link(at(2, 0), SOUTH);
		world.link(at(2, 1), WEST);
		world.link(at(1, 1), NORTH); // back into (1,0): three links there
		CableObservation observation = trace(port(a));
		assertInstanceOf(Invalid.class, observation);
		assertNotEquals(Connected.class, observation.getClass());
	}

	@Test
	void runOf256ConnectsAnd257IsTooLong() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(257, 0));
		world.run(at(0, 0), EAST, 256, true);
		assertEquals(new Connected(port(b), 256), trace(port(a)));

		DeviceId c = endpoint(3, at(0, 5));
		endpoint(4, at(258, 5));
		world.run(at(0, 5), EAST, 257, true);
		assertInvalid(InvalidReason.TOO_LONG, trace(port(c)));
	}

	@Test
	void unknownMidRunPreserves() {
		DeviceId a = endpoint(1, at(0, 0));
		endpoint(2, at(40, 0));
		world.run(at(0, 0), EAST, 39, true);
		world.unload(at(20, 0));
		Unknown unknown = assertInstanceOf(Unknown.class, trace(port(a)));
		assertEquals(UnknownReason.POSITION, unknown.reason());
		assertEquals(at(16, 0), unknown.at());
	}

	@Test
	void damagedPositionIsUnknown() {
		DeviceId a = endpoint(1, at(0, 0));
		endpoint(2, at(6, 0));
		world.run(at(0, 0), EAST, 5, true);
		world.unknownPositions.add(at(3, 0).key());
		assertUnknown(UnknownReason.POSITION, trace(port(a)));
	}

	@Test
	void inconsistencyBeforeUnknownDisconnects() {
		DeviceId a = endpoint(1, at(0, 0));
		world.run(at(0, 0), EAST, 3, true);
		world.cell(at(4, 0), EAST.bit());
		world.unload(at(20, 0));
		assertInvalid(InvalidReason.ONE_SIDED, trace(port(a)));
	}

	@Test
	void unknownBeforeInconsistencyPreserves() {
		DeviceId a = endpoint(1, at(10, 0));
		world.run(at(10, 0), EAST, 10, true); // into chunk 1, ending dangling at x=20
		world.unload(at(16, 0));
		assertUnknown(UnknownReason.POSITION, trace(port(a)));
	}

	@Test
	void unboundHostAtTheEndIsPending() {
		DeviceId a = endpoint(1, at(0, 0));
		world.run(at(0, 0), EAST, 3, true);
		world.hosts.put(at(4, 0).key(), HostRead.UNBOUND);
		assertUnknown(UnknownReason.HOST_PENDING, trace(port(a)));
	}

	@Test
	void unregisteredFarDeviceIsPending() {
		DeviceId a = endpoint(1, at(0, 0));
		world.device(2, at(4, 0));
		world.run(at(0, 0), EAST, 3, true);
		assertUnknown(UnknownReason.DEVICE_PENDING, trace(port(a)));
	}

	@Test
	void secondCableAtTheFarInterfaceIsInvalid() {
		DeviceId a = endpoint(1, at(0, 0));
		endpoint(2, at(4, 0));
		world.run(at(0, 0), EAST, 3, true);
		world.link(at(4, 1), NORTH);
		assertInvalid(InvalidReason.TWO_CABLES_FAR, trace(port(a)));
	}

	@Test
	void unknownFaceAtTheFarInterfaceIsUnknown() {
		DeviceId a = endpoint(1, at(10, 0));
		endpoint(2, at(15, 0));
		world.run(at(10, 0), EAST, 4, true);
		world.unload(at(16, 0));
		assertUnknown(UnknownReason.POSITION, trace(port(a)));
	}

	@Test
	void missingFaceTablesArePending() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(4, 0));
		world.run(at(0, 0), EAST, 3, true);
		world.faces.remove(b);
		assertUnknown(UnknownReason.MAPPING_PENDING, trace(port(a)));
		world.faces.remove(a);
		assertUnknown(UnknownReason.MAPPING_PENDING, trace(port(a)));
	}

	@Test
	void deviceThatIsNotLiveIsStale() {
		DeviceId a = endpoint(1, at(0, 0));
		world.live.remove(a);
		assertUnknown(UnknownReason.HOST_NOT_LIVE, trace(port(a)));
	}

	@Test
	void interfaceWithoutFacesIsNotAPort() {
		int none = CableWorld.NO_PORT;
		DeviceId a = bridge(1, at(0, 0), 2, table(0, 0, 0, 0, 0, 0));
		assertUnknown(UnknownReason.NOT_A_PORT, trace(port(a, 1)));
		DeviceId b = bridge(2, at(0, 10), 2, table(none, none, none, none, none, none));
		assertUnknown(UnknownReason.NOT_A_PORT, trace(port(b, 0)));
	}

	@Test
	void tracingNeverWritesCells() {
		DeviceId a = endpoint(1, at(0, 0));
		endpoint(2, at(6, 0));
		world.run(at(0, 0), EAST, 5, true);
		world.cell(at(9, 0), WEST.bit() | EAST.bit() | UP.bit());
		var before = new java.util.HashMap<>(world.cells);
		trace(port(a));
		assertEquals(before, world.cells);
	}
}
