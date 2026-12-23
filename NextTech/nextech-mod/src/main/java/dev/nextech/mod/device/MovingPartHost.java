package dev.nextech.mod.device;

/** A block entity whose device has a part that swings: a laptop's lid, a switch's or breaker's lever. */
public interface MovingPartHost {
	/** @return the part's movement (used by the client only) */
	Swing swing();
}
