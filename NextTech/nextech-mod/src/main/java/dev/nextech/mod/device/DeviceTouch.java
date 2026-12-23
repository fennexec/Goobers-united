package dev.nextech.mod.device;

import net.minecraft.core.BlockPos;

/**
 * Tells the client that its player's hand moves a part of a device, so that it can show the arm. Set
 * by the client entrypoint; does nothing on a server.
 */
public final class DeviceTouch {
	/** Hears about a touch. */
	public interface Listener {
		/** @param pos the device whose lid or lever the player moves */
		void touched(BlockPos pos);
	}

	/** The client's listener. */
	public static Listener listener = pos -> {
	};

	private DeviceTouch() {
	}
}
