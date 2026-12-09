package dev.nextech.core.energy;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Push-relabel and Dinic must agree, including when capacities are raised between calls. */
class FlowNetworkTest {
	private static FlowNetwork build(long seed, boolean pushRelabel, int[][] arcsOut) {
		Random rnd = new Random(seed);
		FlowNetwork f = new FlowNetwork();
		int n = 4 + rnd.nextInt(40);
		for (int i = 0; i < n; i++) {
			f.addVertex();
		}
		f.setTerminals(0, 1);
		int m = n * (1 + rnd.nextInt(4));
		int[] src = new int[6];
		for (int i = 0; i < m; i++) {
			int a = 2 + rnd.nextInt(n - 2);
			int b = 2 + rnd.nextInt(n - 2);
			if (a != b) {
				f.addArc(a, b, rnd.nextInt(5) == 0 ? FlowNetwork.INF : rnd.nextInt(100));
			}
		}
		for (int i = 0; i < src.length; i++) {
			src[i] = i % 2 == 0 ? f.addArc(0, 2 + rnd.nextInt(n - 2), 0) : f.addArc(2 + rnd.nextInt(n - 2), 1, 0);
		}
		arcsOut[0] = src;
		f.seal();
		f.usePushRelabel(pushRelabel);
		return f;
	}

	@Test
	void algorithmsAgreeUnderIncrementalCapacityChanges() {
		for (long seed = 0; seed < 300; seed++) {
			int[][] arcsA = new int[1][];
			int[][] arcsB = new int[1][];
			FlowNetwork pr = build(seed, true, arcsA);
			FlowNetwork dn = build(seed, false, arcsB);
			Random rnd = new Random(seed * 31 + 7);
			long totalPr = 0;
			long totalDn = 0;
			long[] capacity = new long[arcsA[0].length];
			for (int step = 0; step < 8; step++) {
				int i = rnd.nextInt(arcsA[0].length);
				capacity[i] += rnd.nextInt(200);
				pr.setTotalCapacity(arcsA[0][i], capacity[i]);
				dn.setTotalCapacity(arcsB[0][i], capacity[i]);
				totalPr += pr.augment();
				totalDn += dn.augment();
				assertEquals(totalDn, totalPr, "seed " + seed + " step " + step);
				long in = 0;
				long out = 0;
				for (int j = 0; j < arcsA[0].length; j++) {
					if (j % 2 == 0) {
						in += pr.flow(arcsA[0][j]);
					} else {
						out += pr.flow(arcsA[0][j]);
					}
				}
				assertEquals(in, out, "push-relabel leaves no excess");
				assertTrue(in == totalPr);
				assertTrue(pr.residualPathForDebug() == null, "push-relabel result is maximal");
				assertTrue(dn.residualPathForDebug() == null, "Dinic result is maximal");
			}
		}
	}
}
