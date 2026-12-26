package dev.malady.treatment;

import net.minecraft.server.level.ServerPlayer;

/** For tests in other packages. */
public final class PulseAccess {
	private PulseAccess() {
	}

	public static Pulse feel(ServerPlayer patient, float well) {
		return Pulse.feel(patient, Pulse.arm(patient), well);
	}
}
