package dev.nextech.core.network.cable;

import java.util.List;
import java.util.function.Function;

/**
 * Which layer the cable tool works on (docs/NETWORK_SYSTEM.md §17.13): a cable item in the off hand
 * selects its layer; otherwise the tool's own setting (item component {@code nextech:cable_layer}),
 * read on the server only. A missing setting means network; a setting this build does not know is
 * reported and treated as network until the player changes the layer, never written over silently.
 *
 * @param layer   the layer to work on
 * @param source  where the layer came from
 * @param unknown the unknown stored setting, or {@code null}
 */
public record CableToolSelection(CableLayer layer, Source source, String unknown) {
	/** Where the selected layer came from. */
	public enum Source {
		/** A cable item in the off hand. */
		OFFHAND,
		/** The tool's stored setting. */
		TOOL,
		/** The default: no setting, or one that is not known. */
		DEFAULT
	}

	/** Longest stored setting accepted from item data (longer values are unknown). */
	public static final int MAX_KEY_LENGTH = 64;

	/**
	 * Resolves the layer.
	 *
	 * @param offhand the layer of the cable item in the off hand, or {@code null}
	 * @param stored  the tool's stored setting, or {@code null}
	 * @return the selection
	 */
	public static CableToolSelection resolve(CableLayer offhand, String stored) {
		return resolve(offhand, stored, CableLayer::byKey);
	}

	/**
	 * Resolves the layer where other mods' cables have settings too.
	 *
	 * @param offhand the layer of the cable item in the off hand, or {@code null}
	 * @param stored  the tool's stored setting, or {@code null}
	 * @param byKey   the layer of a setting, {@code null} if it is not known
	 * @return the selection
	 */
	public static CableToolSelection resolve(CableLayer offhand, String stored, Function<String, CableLayer> byKey) {
		if (offhand != null) {
			return new CableToolSelection(offhand, Source.OFFHAND, null);
		}
		if (stored == null) {
			return new CableToolSelection(CableLayer.NETWORK, Source.DEFAULT, null);
		}
		CableLayer layer = stored.length() <= MAX_KEY_LENGTH ? byKey.apply(stored) : null;
		return layer != null ? new CableToolSelection(layer, Source.TOOL, null) : new CableToolSelection(CableLayer.NETWORK, Source.DEFAULT, stored);
	}

	/**
	 * The setting to store when the player cycles the tool: the next layer, or network again after an
	 * unknown setting. Cycling is not possible while an off-hand cable selects the layer.
	 *
	 * @param choices the layers there are, in order, network among them
	 * @return the next stored setting
	 */
	public CableLayer cycled(List<CableLayer> choices) {
		return unknown != null ? CableLayer.NETWORK : choices.get((choices.indexOf(layer) + 1) % choices.size());
	}
}
