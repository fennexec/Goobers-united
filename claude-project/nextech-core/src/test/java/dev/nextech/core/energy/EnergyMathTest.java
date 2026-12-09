package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyUnits;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EnergyMathTest {
	@Test
	void mulDivHandlesOverflowingProducts() {
		assertEquals(Long.MAX_VALUE / 3, EnergyMath.mulDivFloor(Long.MAX_VALUE, 2, 6));
		assertEquals(7, EnergyMath.mulDivCeil(10, 2, 3));
		assertEquals(6, EnergyMath.mulDivFloor(10, 2, 3));
		assertEquals(Long.MAX_VALUE, EnergyMath.mulDivFloor(Long.MAX_VALUE, 3, 1), "saturates");
		assertEquals(Long.MAX_VALUE, EnergyMath.saturatedAdd(Long.MAX_VALUE, 1));
	}

	@Test
	void grossForAndAfterLossAreInverse() {
		for (int loss : new int[] {0, 1, 333_333, 999_999}) {
			for (long net = 0; net < 500; net++) {
				long gross = EnergyMath.grossFor(net, loss);
				assertEquals(net, EnergyMath.afterLoss(gross, loss), "loss " + loss + " net " + net);
				if (gross > 0) {
					assertEquals(true, EnergyMath.afterLoss(gross - 1, loss) < net, "minimal");
				}
			}
		}
		assertEquals(0, EnergyMath.grossFor(10, EnergyUnits.PPM), "nothing arrives through 100 % loss");
	}
}
