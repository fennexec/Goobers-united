package dev.nextech.mod.fluid;

/** A block entity that moves fluid by itself, without power: called every tick while its chunk is loaded. */
public interface FluidHost {
	/** Moves fluid (server, after the energy of the same tick). */
	void tickFluid();
}
