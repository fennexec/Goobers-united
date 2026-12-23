package dev.nextech.core.network.cable;

/**
 * The kind of hidden cable a cell belongs to (docs/NETWORK_SYSTEM.md §17.12). A position holds at
 * most one cell per layer. The id is stored in bits 26–28 of a version 2 cell entry; ids 3–7 are
 * for cables of other mods: which kind each means is written down in every world ({@link CableSlots}).
 *
 * <p>Network runs never branch (two links at most) and carry links between device ports. Energy cells
 * (H4) may link through all six faces; each is one connector of the energy grid. A position holds at
 * most one energy cell, of any kind.
 */
public enum CableLayer {
	/** Network cable (the only layer of format version 1). */
	NETWORK(0),
	/** Hidden copper energy cable. */
	ENERGY_COPPER(1),
	/** Hidden reinforced energy cable. */
	ENERGY_REINFORCED(2),
	/** The first kind of another mod's energy cable in a world. */
	ADDON_3(3),
	/** The second. */
	ADDON_4(4),
	/** The third. */
	ADDON_5(5),
	/** The fourth. */
	ADDON_6(6),
	/** The fifth. */
	ADDON_7(7);

	/** Number of layer ids the entry layout can hold (3 bits). */
	public static final int ID_SPACE = 8;

	private static final CableLayer[] BY_ID = values();

	private final int id;

	CableLayer(int id) {
		this.id = id;
	}

	/** @return the stored id, 0 to 7 */
	public int id() {
		return id;
	}

	/**
	 * Returns the layer with a stored id.
	 *
	 * @param id the stored id, 0 to 7
	 * @return the layer, or {@code null} if there is no such id
	 */
	public static CableLayer byId(int id) {
		return id >= 0 && id < BY_ID.length ? BY_ID[id] : null;
	}

	/** @return whether this layer carries energy */
	public boolean energy() {
		return this != NETWORK;
	}

	/** @return whether the world decides what kind of cable this is ({@link CableSlots}) */
	public boolean addon() {
		return id > ENERGY_REINFORCED.id;
	}

	/** @return the name used in item data, for example {@code energy_copper} */
	public String key() {
		return name().toLowerCase();
	}

	/**
	 * Returns the layer with a name used in item data.
	 *
	 * @param key the name, for example {@code network}
	 * @return the layer, or {@code null} for an unknown or missing name, and for addon layers, whose number means nothing elsewhere
	 */
	public static CableLayer byKey(String key) {
		for (CableLayer layer : BY_ID) {
			if (!layer.addon() && layer.key().equals(key)) {
				return layer;
			}
		}
		return null;
	}

	/** @return a lower-case name for diagnostics, for example {@code energy copper} */
	public String label() {
		return name().toLowerCase().replace('_', ' ');
	}
}
