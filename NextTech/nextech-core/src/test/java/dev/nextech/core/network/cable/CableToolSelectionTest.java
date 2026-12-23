package dev.nextech.core.network.cable;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Which layer the cable tool works on (H2): the off-hand cable first, then the tool's setting. */
class CableToolSelectionTest {
	@Test
	void layerNamesRoundTripAndCycleInOrder() {
		for (CableLayer layer : CableLayer.values()) {
			assertEquals(layer, CableLayer.byKey(layer.key()));
		}
		assertEquals("energy_copper", CableLayer.ENERGY_COPPER.key());
		assertEquals(CableLayer.ENERGY_COPPER, CableLayer.NETWORK.next());
		assertEquals(CableLayer.ENERGY_REINFORCED, CableLayer.ENERGY_COPPER.next());
		assertEquals(CableLayer.NETWORK, CableLayer.ENERGY_REINFORCED.next());
		assertNull(CableLayer.byKey(null));
		assertNull(CableLayer.byKey("NETWORK"), "names are exact (lower case)");
		assertNull(CableLayer.byKey(" network"));
	}

	@Test
	void theOffhandCableWinsOverTheToolSetting() {
		CableToolSelection s = CableToolSelection.resolve(CableLayer.ENERGY_COPPER, "energy_reinforced");
		assertEquals(new CableToolSelection(CableLayer.ENERGY_COPPER, CableToolSelection.Source.OFFHAND, null), s);
		// even over an unknown setting, which then is not reported
		assertEquals(new CableToolSelection(CableLayer.NETWORK, CableToolSelection.Source.OFFHAND, null),
				CableToolSelection.resolve(CableLayer.NETWORK, "plasma"));
	}

	@Test
	void theToolSettingOrTheDefault() {
		assertEquals(new CableToolSelection(CableLayer.ENERGY_REINFORCED, CableToolSelection.Source.TOOL, null),
				CableToolSelection.resolve(null, "energy_reinforced"));
		assertEquals(new CableToolSelection(CableLayer.NETWORK, CableToolSelection.Source.DEFAULT, null), CableToolSelection.resolve(null, null));
	}

	@Test
	void unknownAndMalformedSettingsMeanNetworkAndAreReported() {
		for (String bad : new String[] {"plasma", "", "Network", "invalid", "3", "x".repeat(10_000)}) {
			CableToolSelection s = CableToolSelection.resolve(null, bad);
			assertEquals(CableLayer.NETWORK, s.layer(), bad);
			assertEquals(CableToolSelection.Source.DEFAULT, s.source());
			assertEquals(bad, s.unknown(), "kept for the message, never rewritten silently");
			assertEquals(CableLayer.NETWORK, s.cycled(), "changing the layer starts again at network");
		}
		// a known name longer than the limit cannot exist; the limit only bounds the lookup
		assertEquals(CableLayer.ENERGY_COPPER, CableToolSelection.resolve(null, "network").cycled());
		assertEquals(CableLayer.NETWORK, CableToolSelection.resolve(null, "energy_reinforced").cycled());
	}
}
