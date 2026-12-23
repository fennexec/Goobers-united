package dev.nextech.core.device;

import dev.nextech.core.device.DeviceOrientation.Mount;
import dev.nextech.core.network.cable.CableFace;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Mounted device orientation (H3): the device frame to world mapping. */
class DeviceOrientationTest {
	private static final CableFace[] HORIZONTAL = {CableFace.NORTH, CableFace.EAST, CableFace.SOUTH, CableFace.WEST};

	@Test
	void floorFacingNorthIsTheIdentity() {
		for (CableFace f : CableFace.values()) {
			assertEquals(f, DeviceOrientation.DEFAULT.toWorld(f));
			assertEquals(f, DeviceOrientation.DEFAULT.toLocal(f));
		}
	}

	@Test
	void everyOrientationIsARotationWithAnInverse() {
		for (Mount mount : Mount.values()) {
			for (CableFace facing : HORIZONTAL) {
				DeviceOrientation o = new DeviceOrientation(mount, facing);
				Set<CableFace> seen = EnumSet.noneOf(CableFace.class);
				for (CableFace f : CableFace.values()) {
					CableFace w = o.toWorld(f);
					seen.add(w);
					assertEquals(f, o.toLocal(w), o + " " + f);
					assertEquals(w.opposite(), o.toWorld(f.opposite()), "opposite faces stay opposite");
				}
				assertEquals(6, seen.size(), "a bijection");
				// a proper rotation (not a mirror): east = up x south (right-handed) is kept
				assertEquals(cross(o.toWorld(CableFace.UP), o.toWorld(CableFace.SOUTH)), o.toWorld(CableFace.EAST), o.toString());
			}
		}
	}

	@Test
	void theFrontAlwaysFacesTheFacingDirection() {
		for (Mount mount : Mount.values()) {
			for (CableFace facing : HORIZONTAL) {
				DeviceOrientation o = new DeviceOrientation(mount, facing);
				assertEquals(facing, o.toWorld(CableFace.NORTH));
				assertEquals(facing.opposite(), o.toWorld(CableFace.SOUTH), "the back is against a wall when wall-mounted");
			}
		}
	}

	@Test
	void floorAndWallKeepTheTopUpCeilingTurnsItDown() {
		for (CableFace facing : HORIZONTAL) {
			assertEquals(CableFace.UP, new DeviceOrientation(Mount.FLOOR, facing).toWorld(CableFace.UP));
			assertEquals(CableFace.UP, new DeviceOrientation(Mount.WALL, facing).toWorld(CableFace.UP));
			assertEquals(CableFace.DOWN, new DeviceOrientation(Mount.CEILING, facing).toWorld(CableFace.UP));
			assertEquals(CableFace.UP, new DeviceOrientation(Mount.CEILING, facing).toWorld(CableFace.DOWN), "the base against the ceiling");
		}
	}

	@Test
	void concreteMappings() {
		DeviceOrientation east = new DeviceOrientation(Mount.FLOOR, CableFace.EAST);
		assertEquals(CableFace.SOUTH, east.toWorld(CableFace.EAST), "turned a quarter clockwise: the right side faces south");
		assertEquals(CableFace.NORTH, east.toWorld(CableFace.WEST));
		assertEquals(CableFace.WEST, east.toWorld(CableFace.SOUTH));
		DeviceOrientation ceilingNorth = new DeviceOrientation(Mount.CEILING, CableFace.NORTH);
		assertEquals(CableFace.WEST, ceilingNorth.toWorld(CableFace.EAST), "upside down: right and left swap");
		assertEquals(CableFace.NORTH, ceilingNorth.toWorld(CableFace.NORTH));
		DeviceOrientation ceilingWest = new DeviceOrientation(Mount.CEILING, CableFace.WEST);
		assertEquals(CableFace.SOUTH, ceilingWest.toWorld(CableFace.EAST));
		assertEquals(CableFace.EAST, ceilingWest.toLocal(CableFace.SOUTH));
	}

	@Test
	void facingMustBeHorizontal() {
		assertThrows(IllegalArgumentException.class, () -> new DeviceOrientation(Mount.FLOOR, CableFace.UP));
		assertThrows(IllegalArgumentException.class, () -> new DeviceOrientation(Mount.WALL, CableFace.DOWN));
		assertThrows(IllegalArgumentException.class, () -> new DeviceOrientation(null, CableFace.NORTH));
	}

	private static CableFace cross(CableFace a, CableFace b) {
		int x = a.dy() * b.dz() - a.dz() * b.dy();
		int y = a.dz() * b.dx() - a.dx() * b.dz();
		int z = a.dx() * b.dy() - a.dy() * b.dx();
		for (CableFace f : CableFace.values()) {
			if (f.dx() == x && f.dy() == y && f.dz() == z) {
				return f;
			}
		}
		throw new AssertionError();
	}
}
