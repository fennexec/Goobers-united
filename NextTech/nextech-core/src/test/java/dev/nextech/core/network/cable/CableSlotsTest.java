package dev.nextech.core.network.cable;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which kind of cable an addon layer means in a world: fixed from the first cell on, whatever is installed. */
class CableSlotsTest {
	@Test
	void aKindInUseKeepsItsLayerWhateverIsInstalled() {
		assertEquals(Map.of(3, "a:gold", 4, "b:tin"), CableSlots.EMPTY.layout(List.of("a:gold", "b:tin")));
		CableSlots tin = CableSlots.EMPTY.with(4, "b:tin");
		assertEquals(Map.of(3, "a:gold", 4, "b:tin"), tin.layout(List.of("b:tin", "a:gold")), "another order");
		assertEquals(Map.of(3, "c:new", 4, "b:tin"), tin.layout(List.of("c:new")), "a removed mod's layer is not given away; one never laid is");
		assertEquals(Map.of(4, "b:tin"), tin.layout(List.of()));
	}

	@Test
	void aWorldHasRoomForFiveKinds() {
		Map<Integer, String> layout = CableSlots.EMPTY.with(5, "z:old").layout(List.of("a:1", "a:2", "a:3", "a:4", "a:5"));
		assertEquals(Map.of(3, "a:1", 4, "a:2", 5, "z:old", 6, "a:3", 7, "a:4"), layout);
	}

	@Test
	void aLayerNeverChangesItsKind() {
		CableSlots s = CableSlots.EMPTY.with(3, "a:gold");
		assertEquals(s, s.with(3, "a:gold"));
		assertThrows(IllegalArgumentException.class, () -> s.with(3, "b:tin"));
		assertThrows(IllegalArgumentException.class, () -> s.with(4, "a:gold"));
		for (int own : new int[] {-1, 0, 1, 2, 8}) {
			assertThrows(IllegalArgumentException.class, () -> s.with(own, "b:tin"), "layer " + own);
		}
		assertThrows(IllegalArgumentException.class, () -> s.with(4, "two words:x"));
	}

	@Test
	void theStoredTableIsReadBackOrRefusedWhole() {
		CableSlots s = CableSlots.EMPTY.with(3, "a:gold").with(7, "b:deep/tin");
		String text = s.encode();
		assertEquals(Optional.of(s), CableSlots.decode(text));
		assertEquals(Optional.of(CableSlots.EMPTY), CableSlots.decode(CableSlots.EMPTY.encode()));
		for (int cut = 0; cut < text.length(); cut++) {
			assertTrue(CableSlots.decode(text.substring(0, cut)).isEmpty(), "cut at " + cut);
		}
		for (int i = 0; i < text.length(); i++) {
			char other = text.charAt(i) == '4' ? '5' : '4';
			assertTrue(CableSlots.decode(text.substring(0, i) + other + text.substring(i + 1)).isEmpty(), "changed at " + i);
		}
		assertFalse(CableSlots.decode(text + "x").isPresent());
		assertFalse(CableSlots.decode("").isPresent());
	}
}
