package dev.nextech.core.network.cable;

/**
 * The kind of hidden cable a cell belongs to (docs/NETWORK_SYSTEM.md §17.12). A position holds at
 * most one cell per layer. The id is stored in bits 26–28 of a version 2 cell entry; ids 3–7 are
 * reserved, and an entry that uses one is kept as damage.
 *
 * <p>Network runs never branch (two links at most) and carry links between device ports. Energy cells
 * (H4) may link through all six faces; each is one connector of the energy grid. A position holds at
 * most one energy cell, of either tier.
 */
public enum CableLayer {
	/** Network cable (the only layer of format version 1). */
	NETWORK(0),
	/** Hidden copper energy cable. */
	ENERGY_COPPER(1),
	/** Hidden reinforced energy cable. */
	ENERGY_REINFORCED(2);

	/** Number of layer ids the entry layout can hold (3 bits). */
	public static final int ID_SPACE = 8;

	private static final CableLayer[] BY_ID = values();

	private final int id;

	CableLayer(int id) {
		this.id = id;
	}

	/** @return the stored id, 0 to 2 */
	public int id() {
		return id;
	}

	/**
	 * Returns the layer with a stored id.
	 *
	 * @param id the stored id, 0 to 7
	 * @return the layer, or {@code null} for a reserved id
	 */
	public static CableLayer byId(int id) {
		return id >= 0 && id < BY_ID.length ? BY_ID[id] : null;
	}

	/** @return whether this layer carries energy */
	public boolean energy() {
		return this != NETWORK;
	}

	/** @return the name used in item data, for example {@code energy_copper} */
	public String key() {
		return name().toLowerCase();
	}

	/**
	 * Returns the layer with a name used in item data.
	 *
	 * @param key the name, for example {@code network}
	 * @return the layer, or {@code null} for an unknown or missing name
	 */
	public static CableLayer byKey(String key) {
		for (CableLayer layer : BY_ID) {
			if (layer.key().equals(key)) {
				return layer;
			}
		}
		return null;
	}

	/** @return the next layer in selection order, wrapping around */
	public CableLayer next() {
		return BY_ID[(ordinal() + 1) % BY_ID.length];
	}

	/** @return a lower-case name for diagnostics, for example {@code energy copper} */
	public String label() {
		return name().toLowerCase().replace('_', ' ');
	}
}
