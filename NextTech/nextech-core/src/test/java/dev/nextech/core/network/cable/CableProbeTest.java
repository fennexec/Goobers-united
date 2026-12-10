package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static dev.nextech.core.network.cable.CableFace.EAST;
import static dev.nextech.core.network.cable.CableFace.WEST;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The probe finds the ports an edit affects and remembers unknown chunks. */
final class CableProbeTest extends CableFixture {
	@Test
	void findsBothEndsOfTheRunThroughAnEditedCell() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(6, 0));
		world.run(at(0, 0), EAST, 5, true);
		CableProbe probe = CableProbe.run(view(), at(3, 0), world.mask(at(3, 0)));
		assertEquals(Set.of(port(a), port(b)), probe.ports());
		assertEquals(Set.of(), probe.blockingChunks());
	}

	@Test
	void findsEndsFromARemovedCellsNeighbours() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(6, 0));
		world.run(at(0, 0), EAST, 5, true);
		int old = world.mask(at(3, 0));
		world.apply(editor().removeCell(at(3, 0)));
		assertEquals(Set.of(port(a), port(b)), CableProbe.run(view(), at(3, 0), old).ports());
	}

	@Test
	void findsDevicesNextToTheEditedPosition() {
		DeviceId a = endpoint(1, at(0, 0));
		assertEquals(Set.of(port(a)), CableProbe.run(view(), at(1, 0), 0).ports());
	}

	@Test
	void recordsTheChunkThatStoppedAWalk() {
		endpoint(1, at(30, 0));
		world.run(at(30, 0), WEST, 20, true);
		world.unload(at(5, 0));
		CableProbe probe = CableProbe.run(view(), at(20, 0), world.mask(at(20, 0)));
		assertEquals(Set.of(CablePos.chunkKey(0, 0)), probe.blockingChunks());
		assertEquals(1, probe.ports().size());
	}

	@Test
	void walksAtMostTwoDirections() {
		world.cell(at(5, 5), 0b11_1111);
		assertEquals(Set.of(), CableProbe.run(view(), at(5, 5), 0b11_1111).ports());
	}
}
