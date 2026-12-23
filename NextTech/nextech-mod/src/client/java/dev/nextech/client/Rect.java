package dev.nextech.client;

/**
 * A screen rectangle in GUI pixels, corners inclusive-exclusive.
 *
 * @param x0 left
 * @param y0 top
 * @param x1 right (exclusive)
 * @param y1 bottom (exclusive)
 */
record Rect(int x0, int y0, int x1, int y1) {
	int width() {
		return x1 - x0;
	}

	int height() {
		return y1 - y0;
	}

	Rect grow(int by) {
		return new Rect(x0 - by, y0 - by, x1 + by, y1 + by);
	}

	boolean contains(double x, double y) {
		return x >= x0 && x < x1 && y >= y0 && y < y1;
	}
}
