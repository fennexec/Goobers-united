package dev.nextech.oil;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OilMapTest {
	private static List<OilField> fields(long seed, int regions) {
		List<OilField> out = new ArrayList<>();
		for (int x = -regions; x < regions; x++) {
			for (int z = -regions; z < regions; z++) {
				new OilMap(seed).field(x, z).ifPresent(out::add);
			}
		}
		return out;
	}

	/** Worlds are saved with the fields' places: this must never change. */
	@Test
	void theFieldsOfAWorldStayWhereTheyAre() {
		assertEquals("Optional[OilField[regionX=0, regionZ=0, x=207, z=107, radius=72, size=0.54002243, bend=4.897372, seeps=[Seep[x=174, z=89, radius=2.7784147]]]]", String.valueOf(new OilMap(12345).field(0, 0)));
	}

	@Test
	void aboutHalfOfTheRegionsHaveAFieldAndEachIsInsideItsRegion() {
		List<OilField> fields = fields(42, 40);
		assertTrue(fields.size() > 2900 && fields.size() < 3500, fields.size() + " of 6400");
		for (OilField f : fields) {
			int west = f.regionX() * OilMap.REGION;
			int north = f.regionZ() * OilMap.REGION;
			for (int i = 0; i <= OilMap.REGION; i += 4) { // nothing at the region's edge
				assertEquals(0, f.richness(west + i, north));
				assertEquals(0, f.richness(west + i, north + OilMap.REGION));
				assertEquals(0, f.richness(west, north + i));
				assertEquals(0, f.richness(west + OilMap.REGION, north + i));
			}
			assertEquals(1, f.richness(f.x(), f.z()), 1e-9);
			f.seeps().forEach(s -> assertTrue(f.richness(s.x(), s.z()) > 0, "a seep is above oil"));
		}
		long seeping = fields.stream().filter(f -> !f.seeps().isEmpty()).count();
		assertTrue(seeping > fields.size() * 0.3 && seeping < fields.size() * 0.5, seeping + " with seeps");
	}

	@Test
	void anotherSeedAndTheOtherSideOfTheWorldAreDifferent() {
		assertNotEquals(fields(1, 3), fields(2, 3));
		OilMap map = new OilMap(7);
		int same = 0;
		for (int i = 1; i < 60; i++) {
			same += map.field(i, 3).isPresent() == map.field(-i, 3).isPresent() ? 1 : 0;
		}
		assertTrue(same > 15 && same < 45, "no mirror: " + same);
	}

	@Test
	void whatIsFoundAtAPlaceIsTheFieldAround() {
		OilField f = fields(9, 3).getFirst();
		OilMap map = new OilMap(9);
		assertEquals(Optional.of(f), map.at(f.x(), f.z()));
		assertEquals(Optional.empty(), map.at(f.regionX() * OilMap.REGION, f.regionZ() * OilMap.REGION));
		assertTrue(map.within(f.x() + 200, f.z(), 200).contains(f));
	}

	@Test
	void aFieldGetsWeakerButNeverRunsDry() {
		OilField f = fields(9, 3).getFirst();
		assertEquals(f.flow(), f.flow(0));
		assertEquals(0.5, f.left(f.capacity() / 2), 1e-6);
		assertEquals(OilField.TRICKLE, f.left(f.capacity() * 50));
		assertTrue(f.flow(Long.MAX_VALUE) >= 2 * 81, "at least 2 mB a tick");
	}

	@Test
	void directionsAreSaidInWords() {
		var here = new net.minecraft.core.BlockPos(10, 70, 10);
		assertEquals("Oil right here", Survey.way(here, here.offset(3, 50, 3)));
		assertEquals("40 blocks north", Survey.way(here, here.offset(2, 0, -40)));
		assertEquals("141 blocks south-west", Survey.way(here, here.offset(-100, 0, 100)));
		assertEquals("100 blocks east", Survey.way(here, here.offset(100, 0, 0)));
	}

	@Test
	void pumpjacksShareWhatAFieldGives() {
		OilField f = fields(9, 3).getFirst();
		OilUse use = new OilUse(f, 0);
		long[] got = new long[8];
		for (int tick = 0; tick < 100; tick++) {
			long all = 0;
			for (int i = 0; i < got.length; i++) {
				long some = use.take(tick, 40 * 81);
				all += some;
				got[i] += tick == 0 ? 0 : some; // the first tick does not know yet how many there are
			}
			assertTrue(all <= f.flow() && all > f.flow() * 9 / 10, all + " of " + f.flow());
		}
		for (long g : got) {
			assertTrue(Math.abs(g - got[0]) <= got[0] / 50, "about the same for each");
		}
		assertTrue(use.taken() > 0);
		assertEquals(5, new OilUse(f, 0).take(0, 5), "never more than is wanted");
	}
}
