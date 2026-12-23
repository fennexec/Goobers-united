package dev.nextech.core.network.cable;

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
	public static final int MAX_KEY_LENGTH = 32;

	/**
	 * Resolves the layer.
	 *
	 * @param offhand the layer of the cable item in the off hand, or {@code null}
	 * @param stored  the tool's stored setting, or {@code null}
	 * @return the selection
	 */
	public static CableToolSelection resolve(CableLayer offhand, String stored) {
		if (offhand != null) {
			return new CableToolSelection(offhand, Source.OFFHAND, null);
		}
		if (stored == null) {
			return new CableToolSelection(CableLayer.NETWORK, Source.DEFAULT, null);
		}
		CableLayer layer = stored.length() <= MAX_KEY_LENGTH ? CableLayer.byKey(stored) : null;
		return layer != null ? new CableToolSelection(layer, Source.TOOL, null) : new CableToolSelection(CableLayer.NETWORK, Source.DEFAULT, stored);
	}

	/**
	 * The setting to store when the player cycles the tool: the next layer, or network again after an
	 * unknown setting. Cycling is not possible while an off-hand cable selects the layer.
	 *
	 * @return the next stored setting
	 */
	public CableLayer cycled() {
		return unknown != null ? CableLayer.NETWORK : layer.next();
	}
}
