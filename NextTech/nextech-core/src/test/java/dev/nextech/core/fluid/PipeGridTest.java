package dev.nextech.core.fluid;

import dev.nextech.core.fluid.PipeGrid.Cell;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PipeGridTest {
	private static final int CAP = PipeGrid.CAPACITY;

	private static PipeGrid<String> grid() {
		return new PipeGrid<>(f -> f.equals("lava") ? 0.24 : 0.04);
	}

	/** A straight run towards the east. */
	private static List<Cell<String>> line(PipeGrid<String> grid, int length) {
		List<Cell<String>> out = new ArrayList<>();
		for (int i = 0; i < length; i++) {
			Cell<String> cell = new Cell<>(i);
			grid.add(cell);
			if (i > 0) {
				grid.join(out.get(i - 1), 5, cell);
			}
			out.add(cell);
		}
		return out;
	}

	private static long total(List<Cell<String>> cells, String fluid) {
		return cells.stream().filter(c -> fluid.equals(c.fluid())).mapToLong(Cell::amount).sum();
	}

	/** What arrives per tick at the far end once the flow is steady: fed full at one end, emptied at the other. */
	private static double throughput(int length, String fluid) {
		PipeGrid<String> grid = grid();
		List<Cell<String>> line = line(grid, length);
		long got = 0;
		int settle = 6000;
		for (int t = 0; t < settle + 1000; t++) {
			grid.set(line.getFirst(), fluid, CAP);
			grid.tick();
			got += t >= settle ? line.getLast().amount() : 0;
			grid.set(line.getLast(), null, 0);
		}
		return got / 1000.0 / PipeGrid.MB;
	}

	@Test
	void fluidTravelsAlongThePipeAndComesToRestLevel() {
		PipeGrid<String> grid = grid();
		List<Cell<String>> line = line(grid, 20);
		grid.set(line.getFirst(), "water", CAP);
		int reached = -1;
		for (int t = 1; t <= 4000 && grid.busy() > 0; t++) {
			grid.tick();
			if (t == 3) {
				assertEquals(0, line.get(10).amount(), "it needs time to get there");
			}
			if (reached < 0 && line.get(10).amount() > 0) {
				reached = t;
			}
			assertEquals(CAP, total(line, "water"));
		}
		assertTrue(reached >= 10 && reached < 80, "reached the middle after " + reached);
		assertEquals(0, grid.busy(), "at rest it costs nothing");
		for (Cell<String> cell : line) {
			assertEquals(CAP / 20.0, cell.amount(), 45, "level");
		}
	}

	@Test
	void differentFluidsStopAtEachOther() {
		PipeGrid<String> grid = grid();
		List<Cell<String>> line = line(grid, 9);
		for (int t = 0; t < 600; t++) {
			grid.set(line.getFirst(), "water", CAP);
			grid.set(line.getLast(), "lava", CAP);
			grid.tick();
		}
		boolean lava = false;
		for (Cell<String> cell : line) {
			lava |= "lava".equals(cell.fluid());
			assertEquals(lava ? "lava" : "water", cell.fluid());
			assertTrue(cell.amount() > CAP * 9 / 10, "full");
		}
	}

	@Test
	void aRestIsWashedAwayButNoMore() {
		PipeGrid<String> grid = grid();
		List<Cell<String>> line = line(grid, 2);
		grid.set(line.get(1), "lava", PipeGrid.TRACE);
		grid.set(line.get(0), "water", CAP);
		grid.tick();
		assertEquals("water", line.get(1).fluid());
		grid.set(line.get(1), "lava", PipeGrid.TRACE + 1);
		grid.set(line.get(0), "water", CAP);
		grid.tick();
		assertEquals("lava", line.get(1).fluid());
		assertEquals(PipeGrid.TRACE + 1, line.get(1).amount());
	}

	@Test
	void longPipesCarryLessAndThickFluidsMuchLess() {
		double near = throughput(10, "water");
		double far = throughput(100, "water");
		double lava = throughput(100, "lava");
		assertTrue(near >= 60, "10 pipes of water: " + near);
		assertTrue(far >= 20 && far < near, "100 pipes of water: " + far);
		assertTrue(lava >= 3 && lava < far / 3, "100 pipes of lava: " + lava);
	}

	@Test
	void takingAPipeOutPartsItsNeighbours() {
		PipeGrid<String> grid = grid();
		List<Cell<String>> line = line(grid, 3);
		grid.set(line.get(0), "water", CAP);
		grid.remove(1);
		assertNull(line.get(0).link(5));
		assertNull(line.get(2).link(4));
		for (int t = 0; t < 50; t++) {
			grid.tick();
		}
		assertEquals(CAP, line.get(0).amount());
		assertEquals(0, line.get(2).amount());
		assertEquals(0, grid.busy());
	}

	/** Random blobs with three fluids, fed, emptied and cut at random: nothing appears, only washed-away rests vanish, nothing overflows. */
	@Test
	void nothingIsCreatedOrLostInAnyShape() {
		for (int seed = 0; seed < 40; seed++) {
			Random random = new Random(seed);
			PipeGrid<String> grid = grid();
			Map<Long, Cell<String>> cells = new HashMap<>();
			int[] step = {-64, 64, -8, 8, -1, 1};
			for (int i = 0; i < 150; i++) {
				long pos = random.nextInt(6) + 1 + 8 * (random.nextInt(6) + 1) + 64 * (random.nextInt(6) + 1);
				if (!cells.containsKey(pos)) {
					Cell<String> cell = new Cell<>(pos);
					grid.add(cell);
					cells.put(pos, cell);
					for (int d = 0; d < 6; d++) {
						if (cells.containsKey(pos + step[d])) {
							grid.join(cell, d, cells.get(pos + step[d]));
						}
					}
				}
			}
			List<Cell<String>> all = new ArrayList<>(cells.values());
			String[] fluids = {"water", "lava", "slime"};
			for (int i = 0; i < 30; i++) {
				grid.set(all.get(random.nextInt(all.size())), fluids[random.nextInt(3)], random.nextInt(CAP + 1));
			}
			long before = all.stream().mapToLong(Cell::amount).sum();
			for (int t = 0; t < 400; t++) {
				grid.tick();
				long after = 0;
				for (Cell<String> cell : all) {
					assertTrue(cell.amount() >= 0 && cell.amount() <= CAP, "holds " + cell.amount());
					assertEquals(cell.amount() == 0, cell.fluid() == null);
					after += cell.amount();
				}
				assertTrue(after <= before && before - after <= (long) all.size() * PipeGrid.TRACE, "from " + before + " to " + after);
				before = after;
			}
		}
	}

	@Test
	void theOrderOfBuildingDoesNotMatter() {
		int[][] results = new int[2][];
		for (int run = 0; run < 2; run++) {
			PipeGrid<String> grid = grid();
			List<Cell<String>> cells = new ArrayList<>();
			for (int i = 0; i < 25; i++) {
				cells.add(new Cell<>(i));
			}
			List<Integer> order = new ArrayList<>();
			for (int i = 0; i < 25; i++) {
				order.add(i);
			}
			Collections.shuffle(order, new Random(run));
			for (int i : order) {
				grid.add(cells.get(i));
			}
			for (int i : order) {
				if (i % 5 < 4) {
					grid.join(cells.get(i), 5, cells.get(i + 1));
				}
				if (i < 20) {
					grid.join(cells.get(i), 3, cells.get(i + 5));
				}
			}
			grid.set(cells.get(7), "water", CAP);
			grid.set(cells.get(12), "water", CAP / 2);
			for (int t = 0; t < 60; t++) {
				grid.tick();
			}
			results[run] = cells.stream().mapToInt(Cell::amount).toArray();
		}
		org.junit.jupiter.api.Assertions.assertArrayEquals(results[0], results[1]);
	}
}
