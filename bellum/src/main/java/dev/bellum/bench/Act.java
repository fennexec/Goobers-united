package dev.bellum.bench;

/** One piece of work at the bench. A gun is made by all of the first job, one after another, and cleaned by all of the second. */
public enum Act {
	/** Turns the drill down into a steel bar. */
	DRILL(Gesture.CRANK, 12, Part.BARREL),
	/** Pulls a rod with a cutter through the bore, which turns as it goes. */
	RIFLE(Gesture.STROKE, 6, Part.BARREL),
	SAW(Gesture.STROKE, 7, Part.FIT),
	FILE_SLIDE(Gesture.STROKE, 9, Part.FIT),
	FILE_FRAME(Gesture.STROKE, 9, Part.FIT),
	FILE_GRIPS(Gesture.STROKE, 6, Part.FIT),
	/** Winds wire around a rod. */
	SPRING(Gesture.CRANK, 9, Part.FIT),
	TRIGGER(Gesture.PLACE, 1, null),
	TRIGGER_PIN(Gesture.TAP, 3, Part.FIT),
	HAMMER(Gesture.PLACE, 1, null),
	HAMMER_PIN(Gesture.TAP, 3, Part.FIT),
	/** Into the slide, which lies on its back. */
	FIT_BARREL(Gesture.PLACE, 1, null),
	FIT_SPRING(Gesture.PLACE, 1, null),
	/** From the front along the rails, until it clicks. */
	SLIDE_ON(Gesture.PLACE, 1, null),
	GRIPS(Gesture.PLACE, 1, null),
	SCREWS(Gesture.CRANK, 6, null),
	MAGAZINE(Gesture.PLACE, 1, null),

	// Cleaning: left out if there is no magazine in the gun
	MAGAZINE_OUT(Gesture.PLACE, 1, null),
	SLIDE_OFF(Gesture.PLACE, 1, null),
	SPRING_OUT(Gesture.PLACE, 1, null),
	BARREL_OUT(Gesture.PLACE, 1, null),
	/** A brush on a rod goes through the bore. */
	BRUSH_BARREL(Gesture.STROKE, 5, Part.CLEAN),
	BRUSH_SLIDE(Gesture.STROKE, 5, Part.CLEAN),
	BRUSH_FRAME(Gesture.STROKE, 5, Part.CLEAN),
	/** A drop on each rail. */
	OIL(Gesture.TAP, 4, Part.CLEAN),
	BARREL_IN(Gesture.PLACE, 1, null),
	SPRING_IN(Gesture.PLACE, 1, null),
	SLIDE_BACK(Gesture.PLACE, 1, null),
	MAGAZINE_IN(Gesture.PLACE, 1, null);

	/** What the mouse does. */
	public enum Gesture {
		/** Goes round and round. */
		CRANK(3),
		/** Goes back and forth. */
		STROKE(3),
		/** Carries something to its place. */
		PLACE(5),
		/** Clicks. */
		TAP(3);

		private final int ticks;

		Gesture(int ticks) {
			this.ticks = ticks;
		}
	}

	/** What the work makes better or worse. */
	public enum Part {
		BARREL, FIT, CLEAN
	}

	private static final Act[] ALL = values();

	private final Gesture gesture;
	private final int times;
	private final Part part;

	Act(Gesture gesture, int times, Part part) {
		this.gesture = gesture;
		this.times = times;
		this.part = part;
	}

	public Gesture gesture() {
		return gesture;
	}

	/** Turns, strokes or taps until it is done. */
	public int times() {
		return times;
	}

	/** Null if there is nothing to do badly. */
	public Part part() {
		return part;
	}

	/** Nobody is faster than that, in ticks. */
	public int fastest() {
		return gesture.ticks * times;
	}

	public String key() {
		return "bellum.act." + name().toLowerCase(java.util.Locale.ROOT);
	}

	/** Whether a gun is cleaned and not made. */
	public boolean cleans() {
		return ordinal() >= MAGAZINE_OUT.ordinal();
	}

	/** Null after the last of its job. */
	public Act next() {
		return this == MAGAZINE || this == MAGAZINE_IN ? null : ALL[ordinal() + 1];
	}

	/** Null before the first of its job. */
	public Act previous() {
		return this == DRILL || this == MAGAZINE_OUT ? null : ALL[ordinal() - 1];
	}

	/** From 1. */
	public int step() {
		return cleans() ? ordinal() - MAGAZINE_OUT.ordinal() + 1 : ordinal() + 1;
	}

	public int steps() {
		return (cleans() ? MAGAZINE_IN : MAGAZINE).step();
	}

	/** Null for no work. */
	public static Act of(int index) {
		return index < 0 || index >= ALL.length ? null : ALL[index];
	}
}
