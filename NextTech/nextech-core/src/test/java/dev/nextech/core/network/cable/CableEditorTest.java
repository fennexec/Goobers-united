package dev.nextech.core.network.cable;

import dev.nextech.api.device.DeviceId;
import dev.nextech.core.network.cable.CableEdit.Change;
import dev.nextech.core.network.cable.CableEdit.Refusal;
import dev.nextech.core.network.cable.CableEdit.Rule;
import dev.nextech.core.network.cable.CableObservation.Connected;
import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.nextech.core.network.cable.CableFace.EAST;
import static dev.nextech.core.network.cable.CableFace.NORTH;
import static dev.nextech.core.network.cable.CableFace.SOUTH;
import static dev.nextech.core.network.cable.CableFace.UP;
import static dev.nextech.core.network.cable.CableFace.WEST;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Placement and deliberate link edits: C2, supplement point 1 and correction 3. */
final class CableEditorTest extends CableFixture {
	private static final CablePos P = at(5, 5);

	private int placedMask(CableEdit edit, CablePos pos) {
		for (Change change : edit.changes()) {
			if (change.pos().equals(pos)) {
				return change.mask();
			}
		}
		throw new AssertionError("no change at " + pos + " in " + edit);
	}

	private CableEdit place(CablePos pos) {
		meter.beginOperation();
		CableEdit edit = editor().place(pos, null);
		meter.endOperation();
		return edit;
	}

	private boolean hasRule(CableEdit edit, Rule rule) {
		return edit.notes().stream().anyMatch(n -> n.rule() == rule);
	}

	// ------------------------------------------------------------------ preconditions

	@Test
	void refusesOccupiedHostAndUnknownPositions() {
		world.cell(P, 0);
		assertEquals(Refusal.OCCUPIED, place(P).refusal());
		endpoint(1, at(9, 9));
		assertEquals(Refusal.DEVICE_HOST, place(at(9, 9)).refusal());
		world.unload(at(20, 0));
		assertEquals(Refusal.UNKNOWN_POSITION, place(at(20, 0)).refusal());
	}

	@Test
	void isolatedCellHasNoLinks() {
		CableEdit edit = place(P);
		assertTrue(edit.accepted());
		assertEquals(List.of(new Change(P, 0)), edit.changes());
	}

	// ------------------------------------------------------------------ candidates

	@Test
	void linksAFreeDevicePort() {
		endpoint(1, at(4, 5));
		CableEdit edit = place(P);
		assertEquals(WEST.bit(), placedMask(edit, P));
		assertEquals(1, edit.changes().size()); // the device is never written
	}

	@Test
	void extendsAnOpenEnd() {
		DeviceId a = endpoint(1, at(0, 5));
		world.run(at(0, 5), EAST, 4, false); // cells x=1..4, open at x=4
		CableEdit edit = place(P);
		assertEquals(WEST.bit(), placedMask(edit, P));
		assertEquals(WEST.bit() | EAST.bit(), placedMask(edit, at(4, 5)));
		world.apply(edit);
		// a device placed next to the open end later is not linked by itself (links need the cell's bit)
		DeviceId b = endpoint(2, at(6, 5));
		assertEquals(CableObservation.InvalidReason.DEAD_END,
				((CableObservation.Invalid) trace(port(a))).reason());
		world.apply(editor().addLink(P, EAST));
		assertEquals(new Connected(port(b), 5), trace(port(a)));
	}

	@Test
	void parallelRunsAreNeverMerged() {
		world.run(at(0, 4), EAST, 8, false); // a run along z=4, x=1..8; its middle is next to (5,5)
		world.cell(at(1, 4), EAST.bit()); // open at both ends
		CableEdit edit = place(P);
		assertEquals(0, placedMask(edit, P)); // (5,4) has two links: not a candidate
	}

	@Test
	void unknownNeighbourIsNeverLinked() {
		CablePos edge = at(15, 5);
		world.cell(at(16, 5), WEST.bit());
		world.unload(at(16, 5));
		assertEquals(0, placedMask(place(edge), edge));
	}

	@Test
	void alreadyCabledPortIsNotLinked() {
		endpoint(1, at(4, 5));
		world.link(at(4, 6), NORTH); // interface 0 already has a cable on its south face
		CableEdit edit = place(P);
		assertEquals(0, placedMask(edit, P));
		assertTrue(edit.notes().stream().anyMatch(n -> n.reason() == CableWalk.AbortReason.PORT_TAKEN));
	}

	@Test
	void danglingBitTowardPIsCompletedNotRejected() {
		world.cell(at(4, 5), EAST.bit() | WEST.bit()); // points at p (empty) and west
		world.cell(at(3, 5), EAST.bit());
		CableEdit edit = place(P);
		assertEquals(WEST.bit(), placedMask(edit, P));
		assertEquals(1, edit.changes().size()); // (4,5) already had the bit
	}

	@Test
	void candidateWithForeignOneSidedBitIsNotLinked() {
		world.cell(at(4, 5), UP.bit()); // its only bit points at an empty known position
		CableEdit edit = place(P);
		assertEquals(0, placedMask(edit, P));
		assertTrue(edit.notes().stream().anyMatch(n -> n.reason() == CableWalk.AbortReason.DANGLING));
	}

	@Test
	void placementAgainstAComponentWithAOneSidedLinkIsRefused() {
		world.run(at(0, 5), EAST, 4, false); // x=1..4
		world.cell(at(1, 5), WEST.bit() | EAST.bit()); // x=1 points west at (0,5)...
		world.cell(at(0, 5), NORTH.bit()); // ...a cell that does not point back
		CableEdit edit = place(P);
		assertEquals(0, placedMask(edit, P));
		assertTrue(edit.notes().stream().anyMatch(n -> n.reason() == CableWalk.AbortReason.ONE_SIDED));
	}

	@Test
	void runThroughObstructedUnknownDamagedOrPendingCellsIsNotProven() {
		for (int variant = 0; variant < 4; variant++) {
			TestCableWorld w = new TestCableWorld();
			w.run(at(10, 5), EAST, 10, false); // x=11..20, open at 11 and 20
			w.cell(at(11, 5), EAST.bit());
			switch (variant) {
				case 0 -> w.hosts.put(at(13, 5).key(), HostRead.UNBOUND); // obstructed
				case 1 -> w.unload(at(16, 5)); // unknown chunk
				case 2 -> w.unknownPositions.add(at(14, 5).key()); // damaged position
				default -> {
					w.cell(at(20, 5), WEST.bit() | EAST.bit()); // the far end points at a pending host
					w.hosts.put(at(21, 5).key(), HostRead.UNBOUND);
				}
			}
			CableEdit edit = new CableEditor(new CableView(w, meter)).place(at(10, 5), null);
			assertEquals(0, placedMask(edit, at(10, 5)), "variant " + variant);
			assertFalse(edit.notes().isEmpty(), "variant " + variant);
		}
	}

	@Test
	void independentOpenEndsDoNotProveAnythingWhenAnEndPointsIntoTheUnknown() {
		world.cell(at(15, 5), EAST.bit() | WEST.bit()); // candidate at x=15 pointing east into chunk 1
		world.cell(at(16, 5), WEST.bit());
		world.unload(at(16, 5));
		CablePos p = at(14, 5);
		CableEdit edit = place(p);
		assertEquals(0, placedMask(edit, p));
		assertTrue(edit.notes().stream().anyMatch(n -> n.reason() == CableWalk.AbortReason.UNKNOWN));
	}

	// ------------------------------------------------------------------ joins

	@Test
	void joinsTwoDisjointRuns() {
		DeviceId a = endpoint(1, at(0, 5));
		DeviceId b = endpoint(2, at(10, 5));
		world.run(at(0, 5), EAST, 4, false); // x=1..4
		world.run(at(10, 5), WEST, 4, false); // x=9..6
		CableEdit edit = place(P);
		assertEquals(WEST.bit() | EAST.bit(), placedMask(edit, P));
		world.apply(edit);
		assertEquals(new Connected(port(b), 9), trace(port(a)));
	}

	@Test
	void joinRefusedWhenCandidatesShareCells() {
		// U-shaped run whose two open ends are both next to p
		world.link(at(4, 5), SOUTH);
		world.link(at(4, 6), EAST);
		world.link(at(5, 6), EAST);
		world.link(at(6, 6), NORTH);
		CableEdit edit = place(P);
		assertEquals(WEST.bit(), placedMask(edit, P)); // only one end: no cycle
		assertTrue(edit.notes().stream().anyMatch(n -> n.reason() == CableWalk.AbortReason.SHARED_CELL));
	}

	@Test
	void joinRefusedForAShortLoopThroughOneCell() {
		world.link(at(5, 4), EAST); // (5,4) north of p, (6,4), then (6,5) east of p
		world.link(at(6, 4), SOUTH);
		CableEdit edit = place(P);
		assertEquals(1, CableCell.links(placedMask(edit, P)));
	}

	@Test
	void joinRefusedWhenBothEndsReachTheSameDeviceSameInterface() {
		endpoint(1, at(5, 9));
		world.run(at(5, 9), NORTH, 3, false); // z=8..6: north face... ends open at (5,6) south of p
		world.link(at(4, 9), EAST); // a second cable on the same interface, from the west
		world.link(at(4, 9), NORTH);
		world.link(at(4, 8), NORTH);
		world.link(at(4, 7), NORTH);
		world.link(at(4, 6), NORTH);
		world.cell(at(4, 5), SOUTH.bit()); // open end west of p
		CableEdit edit = place(P);
		assertEquals(0, placedMask(edit, P)); // the interface already has two cables: nothing proven
	}

	@Test
	void joinRefusedWhenBothEndsReachTheSameDeviceOnDifferentInterfaces() {
		int none = CableWorld.NO_PORT;
		bridge(1, at(5, 9), 2, table(none, none, none, none, 0, 1));
		world.link(at(4, 9), EAST); // interface 0 (west face)
		world.link(at(4, 9), NORTH);
		world.link(at(4, 8), NORTH);
		world.link(at(4, 7), NORTH);
		world.link(at(4, 6), NORTH);
		world.cell(at(4, 5), SOUTH.bit());
		world.link(at(6, 9), WEST); // interface 1 (east face)
		world.link(at(6, 9), NORTH);
		world.link(at(6, 8), NORTH);
		world.link(at(6, 7), NORTH);
		world.link(at(6, 6), NORTH);
		world.cell(at(6, 5), SOUTH.bit());
		CableEdit edit = place(P);
		assertEquals(WEST.bit(), placedMask(edit, P));
		assertTrue(hasRule(edit, Rule.SAME_DEVICE));
	}

	@Test
	void branchesMeetingAtAMalformedCellProveNothing() {
		world.cell(at(5, 2), WEST.bit() | EAST.bit() | SOUTH.bit()); // over-linked meeting point
		world.link(at(4, 2), SOUTH);
		world.cell(at(4, 2), world.mask(at(4, 2)) | EAST.bit());
		world.link(at(4, 3), SOUTH);
		world.link(at(4, 4), SOUTH);
		world.cell(at(4, 5), NORTH.bit()); // open end west of p
		world.link(at(6, 2), SOUTH);
		world.cell(at(6, 2), world.mask(at(6, 2)) | WEST.bit());
		world.link(at(6, 3), SOUTH);
		world.link(at(6, 4), SOUTH);
		world.cell(at(6, 5), NORTH.bit()); // open end east of p
		world.cell(at(5, 3), NORTH.bit()); // the meeting cell's third link
		CableEdit edit = place(P);
		assertEquals(0, placedMask(edit, P));
	}

	@Test
	void existingCycleBehindACandidateIsNotProven() {
		world.cell(at(4, 5), NORTH.bit());
		world.cell(at(4, 4), SOUTH.bit() | NORTH.bit() | WEST.bit()); // entry of a ring: three links
		world.cell(at(4, 3), SOUTH.bit() | WEST.bit());
		world.cell(at(3, 3), EAST.bit() | SOUTH.bit());
		world.cell(at(3, 4), NORTH.bit() | EAST.bit());
		CableEdit edit = place(P);
		assertEquals(0, placedMask(edit, P));
		assertTrue(edit.notes().stream().anyMatch(n -> n.reason() == CableWalk.AbortReason.OVERLINKED));
	}

	@Test
	void threeOrMoreCandidatesLinkOnlyTheLastPlacedCell() {
		world.cell(at(4, 5), 0);
		world.cell(at(6, 5), 0);
		world.cell(at(5, 4), 0);
		assertEquals(0, placedMask(place(P), P));
		meter.beginOperation();
		CableEdit edit = editor().place(P, at(6, 5));
		meter.endOperation();
		assertEquals(EAST.bit(), placedMask(edit, P));
		assertTrue(hasRule(edit, Rule.TOO_MANY_CANDIDATES));
	}

	@Test
	void lastPlacedIsPreferredWhenOnlyOneOfTwoCanBeLinked() {
		world.link(at(4, 5), SOUTH); // U shape again: one of the two ends only
		world.link(at(4, 6), EAST);
		world.link(at(5, 6), EAST);
		world.link(at(6, 6), NORTH);
		meter.beginOperation();
		CableEdit edit = editor().place(P, at(6, 5));
		meter.endOperation();
		assertEquals(EAST.bit(), placedMask(edit, P));
	}

	// ------------------------------------------------------------------ length

	@Test
	void singleRunLengthBoundaries() {
		for (int existing : new int[] {254, 255, 256}) {
			TestCableWorld w = new TestCableWorld();
			w.run(at(0, 0), EAST, existing, false); // x=1..existing, open at both ends
			w.cell(at(1, 0), EAST.bit());
			CablePos p = at(existing + 1, 0);
			CableEdit edit = new CableEditor(new CableView(w, meter)).place(p, null);
			boolean linked = placedMask(edit, p) != 0;
			assertEquals(existing + 1 <= CableLimits.MAX_RUN, linked, "run of " + existing + " plus one");
		}
	}

	@Test
	void joinLengthBoundaries() {
		for (int right : new int[] {154, 155, 156}) {
			TestCableWorld w = new TestCableWorld();
			w.run(at(0, 0), EAST, 100, false); // x=1..100
			w.cell(at(1, 0), EAST.bit());
			CablePos p = at(101, 0);
			w.run(at(102 + right, 0), WEST, right, false); // x=101+right..102
			w.cell(at(101 + right, 0), WEST.bit());
			CableEdit edit = new CableEditor(new CableView(w, meter)).place(p, null);
			int total = 100 + right + 1;
			assertEquals(total <= CableLimits.MAX_RUN ? 2 : 1, CableCell.links(placedMask(edit, p)), "total " + total);
		}
	}

	// ------------------------------------------------------------------ deliberate edits

	@Test
	void addLinkJoinsTwoCells() {
		world.cell(at(1, 0), 0);
		world.cell(at(2, 0), 0);
		CableEdit edit = editor().addLink(at(1, 0), EAST);
		assertTrue(edit.accepted());
		world.apply(edit);
		assertEquals(EAST.bit(), world.mask(at(1, 0)));
		assertEquals(WEST.bit(), world.mask(at(2, 0)));
		assertEquals(Refusal.ALREADY_LINKED, editor().addLink(at(1, 0), EAST).refusal());
	}

	@Test
	void addLinkRefusedWhenTheTopologyCannotBeEstablished() {
		world.cell(at(14, 0), 0);
		world.cell(at(15, 0), EAST.bit());
		world.cell(at(16, 0), WEST.bit());
		world.unload(at(16, 0));
		CableEdit edit = editor().addLink(at(14, 0), EAST);
		assertEquals(Refusal.NOT_PROVEN, edit.refusal());
		assertEquals(Refusal.UNKNOWN_POSITION, editor().addLink(at(15, 0), EAST).refusal());
	}

	@Test
	void addLinkRefusedWhenItWouldCloseACycle() {
		world.link(at(1, 0), EAST); // (1,0)-(2,0)
		world.link(at(2, 0), SOUTH); // (2,0)-(2,1)
		world.link(at(2, 1), WEST); // (2,1)-(1,1)
		CableEdit edit = editor().addLink(at(1, 1), NORTH); // would close the square
		assertEquals(Refusal.NOT_PROVEN, edit.refusal());
	}

	@Test
	void addLinkRefusesAThirdLink() {
		world.link(at(1, 0), EAST);
		world.link(at(1, 0), WEST);
		world.cell(at(1, 1), 0);
		assertEquals(Refusal.TOO_MANY_LINKS, editor().addLink(at(1, 0), SOUTH).refusal());
	}

	@Test
	void addLinkToADevicePort() {
		DeviceId a = endpoint(1, at(0, 0));
		DeviceId b = endpoint(2, at(3, 0));
		world.cell(at(1, 0), EAST.bit());
		world.cell(at(2, 0), WEST.bit());
		world.apply(editor().addLink(at(1, 0), WEST));
		world.apply(editor().addLink(at(2, 0), EAST));
		assertEquals(new Connected(port(b), 2), trace(port(a)));
		assertEquals(Refusal.ALREADY_LINKED, editor().addLink(at(2, 0), EAST).refusal());
	}

	@Test
	void addLinkToATakenPortOrTheSameDeviceIsRefused() {
		endpoint(1, at(0, 0));
		world.link(at(0, 1), NORTH); // south face cabled
		world.cell(at(1, 0), 0);
		assertEquals(Refusal.NOT_PROVEN, editor().addLink(at(1, 0), WEST).refusal());

		int none = CableWorld.NO_PORT;
		bridge(2, at(10, 0), 2, table(none, none, none, none, 0, 1));
		// interface 0's cable leaves the west face and comes round to the cell east of the bridge
		world.cell(at(9, 0), EAST.bit() | SOUTH.bit());
		world.cell(at(9, 1), NORTH.bit() | EAST.bit());
		world.cell(at(10, 1), WEST.bit() | EAST.bit());
		world.cell(at(11, 1), WEST.bit() | NORTH.bit());
		world.cell(at(11, 0), SOUTH.bit());
		CableEdit edit = editor().addLink(at(11, 0), WEST); // into interface 1 of the same bridge
		assertEquals(Refusal.NOT_PROVEN, edit.refusal());
		assertTrue(hasRule(edit, Rule.SAME_DEVICE));
	}

	@Test
	void removeLinkClearsKnownSidesOnly() {
		world.link(at(15, 0), EAST);
		CableEdit edit = editor().removeLink(at(15, 0), EAST);
		world.apply(edit);
		assertEquals(0, world.mask(at(15, 0)));
		assertEquals(0, world.mask(at(16, 0)));

		world.link(at(15, 0), EAST);
		world.unload(at(16, 0));
		edit = editor().removeLink(at(15, 0), EAST);
		assertEquals(List.of(new Change(at(15, 0), 0)), edit.changes());
	}

	@Test
	void removeCellClearsKnownNeighboursAndIsAlwaysAllowed() {
		world.link(at(1, 0), EAST);
		world.link(at(2, 0), EAST);
		world.cell(at(2, 1), NORTH.bit()); // one-sided toward (2,0)
		world.apply(editor().removeCell(at(2, 0)));
		assertEquals(TestCableWorld.NO_CELL, world.mask(at(2, 0)));
		assertEquals(0, world.mask(at(1, 0)));
		assertEquals(0, world.mask(at(3, 0)));
		assertEquals(0, world.mask(at(2, 1)));
		assertEquals(Refusal.NO_CELL, editor().removeCell(at(2, 0)).refusal());
	}

	// ------------------------------------------------------------------ whole runs

	@Test
	void aRunConnectsItsEndsOnly() {
		endpoint(1, at(0, 5));
		endpoint(2, at(5, 5));
		endpoint(3, at(2, 6)); // beside the run
		world.cell(at(3, 4), 0); // so is this open cell
		CableEdit edit = editor().route(List.of(at(1, 5), at(2, 5), at(3, 5), at(4, 5)), at(0, 5), at(5, 5));
		assertTrue(edit.accepted(), edit.toString());
		assertEquals(4, edit.changes().size());
		for (int x = 1; x < 5; x++) {
			assertEquals(WEST.bit() | EAST.bit(), placedMask(edit, at(x, 5)));
		}
	}

	@Test
	void aRunExtendsAnOpenCellAndMayEndOpen() {
		endpoint(1, at(0, 5));
		world.run(at(0, 5), EAST, 2, false);
		CableEdit edit = editor().route(List.of(at(3, 5), at(3, 6)), at(2, 5), null);
		assertTrue(edit.accepted(), edit.toString());
		assertEquals(WEST.bit() | EAST.bit(), placedMask(edit, at(2, 5)));
		assertEquals(CableFace.between(at(3, 6), at(3, 5)).bit(), placedMask(edit, at(3, 6)));
	}

	@Test
	void aRunIsRefusedWhole() {
		endpoint(1, at(0, 5));
		endpoint(2, at(3, 5));
		world.cell(at(2, 5), 0);
		assertEquals(Refusal.OCCUPIED, editor().route(List.of(at(1, 5), at(2, 5)), at(0, 5), at(3, 5)).refusal());
		assertEquals(Refusal.NO_PORT, editor().route(List.of(at(1, 5)), at(0, 5), at(1, 6)).refusal());
		// both ends at the same device
		assertEquals(Refusal.NOT_PROVEN, editor().route(List.of(at(1, 5), at(1, 6), at(0, 6)), at(0, 5), at(0, 5)).refusal());
	}
}
