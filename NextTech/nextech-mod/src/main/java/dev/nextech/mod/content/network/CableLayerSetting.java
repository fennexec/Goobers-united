package dev.nextech.mod.content.network;

import com.mojang.serialization.Codec;
import dev.nextech.mod.NexTechLog;

import java.util.function.Consumer;

/**
 * The stored form of the cable tool's {@code nextech:cable_layer} item component (H2,
 * docs/NETWORK_SYSTEM.md §17.13): a layer name as text. Any text is kept as it is, so a setting a later
 * build writes survives this one; a value that is not text at all is read as {@link #INVALID}, so a
 * bad value never makes the whole item unreadable.
 */
public final class CableLayerSetting {
	/** Read in place of a value that is not text. */
	public static final String INVALID = "invalid";

	/** The persistent codec. */
	public static final Codec<String> CODEC = Codec.STRING.orElse(
			(Consumer<String>) error -> NexTechLog.MAIN.warn("Cable tool layer setting is not text ({}); read as \"{}\"", error, INVALID), INVALID);

	private CableLayerSetting() {
	}
}
