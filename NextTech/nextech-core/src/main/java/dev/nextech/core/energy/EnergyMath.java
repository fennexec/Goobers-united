package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyUnits;

import java.math.BigInteger;

/** Overflow-safe integer helpers used by the energy engine. All results round towards zero. */
public final class EnergyMath {
	private EnergyMath() {
	}

	/**
	 * Computes {@code floor(a * b / c)} for non-negative arguments without overflow.
	 *
	 * @param a first factor, {@code >= 0}
	 * @param b second factor, {@code >= 0}
	 * @param c divisor, {@code > 0}
	 * @return the floored quotient, saturated at {@link Long#MAX_VALUE}
	 */
	public static long mulDivFloor(long a, long b, long c) {
		if (a < 0 || b < 0 || c <= 0) {
			throw new IllegalArgumentException("mulDivFloor(" + a + ", " + b + ", " + c + ")");
		}
		long hi = Math.multiplyHigh(a, b);
		if (hi == 0 && a * b >= 0) {
			return a * b / c;
		}
		BigInteger r = BigInteger.valueOf(a).multiply(BigInteger.valueOf(b)).divide(BigInteger.valueOf(c));
		return r.bitLength() < 63 ? r.longValue() : Long.MAX_VALUE;
	}

	/**
	 * Quotient and remainder of a division.
	 *
	 * @param quotient  {@code floor(a * b / c)}
	 * @param remainder {@code a * b - quotient * c}, in {@code [0, c)}
	 */
	public record QuotientRemainder(long quotient, long remainder) {
	}

	/**
	 * Computes {@code floor(a * b / c)} and its remainder for non-negative arguments without overflow
	 * (docs/BATTERY_BANKS.md §6.3): {@code a * b = quotient * c + remainder}, {@code 0 <= remainder < c}.
	 * Unlike {@link #mulDivFloor} it never saturates: a quotient that does not fit in a {@code long}
	 * is an error.
	 *
	 * @param a first factor, {@code >= 0}
	 * @param b second factor, {@code >= 0}
	 * @param c divisor, {@code > 0}
	 * @return quotient and remainder
	 * @throws ArithmeticException if the quotient does not fit in a {@code long}
	 */
	public static QuotientRemainder mulDivFloorRem(long a, long b, long c) {
		if (a < 0 || b < 0 || c <= 0) {
			throw new IllegalArgumentException("mulDivFloorRem(" + a + ", " + b + ", " + c + ")");
		}
		long hi = Math.multiplyHigh(a, b);
		if (hi == 0 && a * b >= 0) {
			long p = a * b;
			return new QuotientRemainder(p / c, p % c);
		}
		BigInteger[] qr = BigInteger.valueOf(a).multiply(BigInteger.valueOf(b)).divideAndRemainder(BigInteger.valueOf(c));
		if (qr[0].bitLength() > 63) {
			throw new ArithmeticException("mulDivFloorRem(" + a + ", " + b + ", " + c + "): quotient overflows a long");
		}
		return new QuotientRemainder(qr[0].longValueExact(), qr[1].longValueExact());
	}

	/**
	 * Computes {@code ceil(a * b / c)} for non-negative arguments without overflow.
	 *
	 * @param a first factor, {@code >= 0}
	 * @param b second factor, {@code >= 0}
	 * @param c divisor, {@code > 0}
	 * @return the ceiled quotient, saturated at {@link Long#MAX_VALUE}
	 */
	public static long mulDivCeil(long a, long b, long c) {
		if (a < 0 || b < 0 || c <= 0) {
			throw new IllegalArgumentException("mulDivCeil(" + a + ", " + b + ", " + c + ")");
		}
		long hi = Math.multiplyHigh(a, b);
		if (hi == 0 && a * b >= 0) {
			long p = a * b;
			return p / c + (p % c == 0 ? 0 : 1);
		}
		BigInteger[] qr = BigInteger.valueOf(a).multiply(BigInteger.valueOf(b)).divideAndRemainder(BigInteger.valueOf(c));
		BigInteger r = qr[1].signum() == 0 ? qr[0] : qr[0].add(BigInteger.ONE);
		return r.bitLength() < 63 ? r.longValue() : Long.MAX_VALUE;
	}

	/**
	 * Adds two non-negative values, saturating at {@link Long#MAX_VALUE}.
	 *
	 * @param a first value
	 * @param b second value
	 * @return the sum
	 */
	public static long saturatedAdd(long a, long b) {
		long r = a + b;
		return ((a ^ r) & (b ^ r)) < 0 ? Long.MAX_VALUE : r;
	}

	/**
	 * Energy that arrives after a transfer loss: {@code floor(gross * (1 - loss))}.
	 *
	 * @param gross   energy sent, {@code >= 0}
	 * @param lossPpm loss in ppm, between 0 and {@link EnergyUnits#PPM}
	 * @return energy delivered
	 */
	public static long afterLoss(long gross, int lossPpm) {
		return lossPpm == 0 ? gross : mulDivFloor(gross, EnergyUnits.PPM - lossPpm, EnergyUnits.PPM);
	}

	/**
	 * Smallest amount to send so that {@link #afterLoss} yields exactly {@code net}.
	 * Returns 0 when nothing can arrive (loss of 100 %).
	 *
	 * @param net     energy that must arrive, {@code >= 0}
	 * @param lossPpm loss in ppm, between 0 and {@link EnergyUnits#PPM}
	 * @return energy to send
	 */
	public static long grossFor(long net, int lossPpm) {
		if (lossPpm == 0) {
			return net;
		}
		if (lossPpm >= EnergyUnits.PPM) {
			return 0;
		}
		return mulDivCeil(net, EnergyUnits.PPM, EnergyUnits.PPM - lossPpm);
	}
}
