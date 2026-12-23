package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyUnits;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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

	@Test
	void mulDivFloorRemIsExactAgainstBigInteger() {
		java.util.Random random = new java.util.Random(42);
		long[] edges = {0, 1, 2, 511, 512, EnergyUnits.MAX_RATE - 1, EnergyUnits.MAX_RATE, EnergyUnits.MAX_ENERGY - 1, EnergyUnits.MAX_ENERGY,
				Long.MAX_VALUE / 2, Long.MAX_VALUE};
		for (int i = 0; i < 20_000; i++) {
			long a = i < 121 ? edges[i / 11] : random.nextLong() & Long.MAX_VALUE;
			long c = 1 + (random.nextLong() & (EnergyUnits.MAX_ENERGY - 1));
			long b = i < 121 ? Math.min(edges[i % 11], c) : random.nextLong(c + 1); // b <= c: the quotient fits
			java.math.BigInteger p = java.math.BigInteger.valueOf(a).multiply(java.math.BigInteger.valueOf(b));
			java.math.BigInteger[] ref = p.divideAndRemainder(java.math.BigInteger.valueOf(c));
			EnergyMath.QuotientRemainder qr = EnergyMath.mulDivFloorRem(a, b, c);
			assertEquals(ref[0].longValueExact(), qr.quotient(), a + "*" + b + "/" + c);
			assertEquals(ref[1].longValueExact(), qr.remainder(), a + "*" + b + "%" + c);
		}
		assertThrows(ArithmeticException.class, () -> EnergyMath.mulDivFloorRem(Long.MAX_VALUE, Long.MAX_VALUE, 1), "never saturates");
		assertThrows(IllegalArgumentException.class, () -> EnergyMath.mulDivFloorRem(-1, 1, 1));
		assertThrows(IllegalArgumentException.class, () -> EnergyMath.mulDivFloorRem(1, 1, 0));
	}
}
