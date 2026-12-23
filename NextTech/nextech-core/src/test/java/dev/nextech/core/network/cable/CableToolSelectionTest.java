package dev.nextech.core.network.cable;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Which layer the cable tool works on (H2): the off-hand cable first, then the tool's setting. */
class CableToolSelectionTest {
	private static final List<CableLayer> CHOICES = List.of(CableLayer.NETWORK, CableLayer.ENERGY_COPPER, CableLayer.ENERGY_REINFORCED, CableLayer.ADDON_4);

	@Test
	void anotherModsCableIsSetByItsId() {
		CableToolSelection s = CableToolSelection.resolve(null, "a:gold", k -> k.equals("a:gold") ? CableLayer.ADDON_4 : null);
		assertEquals(new CableToolSelection(CableLayer.ADDON_4, CableToolSelection.Source.TOOL, null), s);
		assertEquals("a:gold", CableToolSelection.resolve(null, "a:gold").unknown(), "kept while its mod is not installed");
	}

	@Test
	void layerNamesRoundTripAndCycleInOrder() {
		for (CableLayer layer : CableLayer.values()) {
			assertEquals(layer.addon() ? null : layer, CableLayer.byKey(layer.key()), "an addon layer's number means nothing in another world");
		}
		assertEquals("energy_copper", CableLayer.ENERGY_COPPER.key());
		CableLayer at = CableLayer.NETWORK;
		for (CableLayer next : new CableLayer[] {CableLayer.ENERGY_COPPER, CableLayer.ENERGY_REINFORCED, CableLayer.ADDON_4, CableLayer.NETWORK}) {
			at = new CableToolSelection(at, CableToolSelection.Source.TOOL, null).cycled(CHOICES);
			assertEquals(next, at);
		}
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
			assertEquals(CableLayer.NETWORK, s.cycled(CHOICES), "changing the layer starts again at network");
		}
		// a known name longer than the limit cannot exist; the limit only bounds the lookup
		assertEquals(CableLayer.ENERGY_COPPER, CableToolSelection.resolve(null, "network").cycled(CHOICES));
		assertEquals(CableLayer.ADDON_4, CableToolSelection.resolve(null, "energy_reinforced").cycled(CHOICES));
	}
}
