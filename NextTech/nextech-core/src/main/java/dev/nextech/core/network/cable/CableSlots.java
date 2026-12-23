package dev.nextech.core.network.cable;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.zip.CRC32;

/**
 * Which kind of cable each addon layer ({@link CableLayer#addon()}) means in one world (docs/NETWORK_SYSTEM.md §17.16).
 * Cells store only the layer, so this table is what keeps a cable the same kind whatever mods are installed. It lists a
 * kind from before its first cell is stored, for good; it never forgets or moves one. Immutable.
 */
public final class CableSlots {
	/** A world without addon cables. */
	public static final CableSlots EMPTY = new CableSlots(new TreeMap<>());

	private static final String HEADER = "nextech-cable-types 1";
	private static final int MAX_ID = 64;

	private final SortedMap<Integer, String> used;

	private CableSlots(SortedMap<Integer, String> used) {
		this.used = used;
	}

	/** @return the kinds in use, by layer id */
	public Map<Integer, String> used() {
		return java.util.Collections.unmodifiableSortedMap(used);
	}

	/**
	 * Adds a kind that is about to be laid for the first time.
	 *
	 * @param layer its layer id
	 * @param kind  its id
	 * @return the new table
	 * @throws IllegalArgumentException if the layer belongs to another kind, or the kind to another layer
	 */
	public CableSlots with(int layer, String kind) {
		CableLayer slot = CableLayer.byId(layer);
		String there = used.get(layer);
		if (slot == null || !slot.addon() || !validKind(kind) || there != null && !there.equals(kind) || there == null && used.containsValue(kind)) {
			throw new IllegalArgumentException("layer " + layer + " cannot become " + kind + ": " + used);
		}
		TreeMap<Integer, String> next = new TreeMap<>(used);
		next.put(layer, kind);
		return new CableSlots(next);
	}

	/**
	 * What every layer means now: the kinds in use where they are, then installed ones not laid yet on the free layers.
	 *
	 * @param installed the installed kinds, in order
	 * @return kind ids by layer id, at most one per addon layer; kinds left out have no room in this world
	 */
	public SortedMap<Integer, String> layout(Collection<String> installed) {
		TreeMap<Integer, String> out = new TreeMap<>(used);
		for (String kind : installed) {
			if (out.containsValue(kind)) {
				continue;
			}
			for (CableLayer layer : CableLayer.values()) {
				if (layer.addon() && !out.containsKey(layer.id())) {
					out.put(layer.id(), kind);
					break;
				}
			}
		}
		return out;
	}

	private static boolean validKind(String kind) {
		return kind.length() <= MAX_ID && kind.matches("[a-z0-9_.-]+:[a-z0-9_./-]+");
	}

	/** @return the stored text: a header, a line per kind, a checksum */
	public String encode() {
		StringBuilder out = new StringBuilder(HEADER).append('\n');
		used.forEach((layer, kind) -> out.append(layer).append(' ').append(kind).append('\n'));
		return out + "crc " + crc(out.toString()) + "\n";
	}

	/**
	 * Reads a stored table. Nothing is guessed: whatever is not exactly right is refused.
	 *
	 * @param text the text
	 * @return the table, or empty if it cannot be trusted
	 */
	public static Optional<CableSlots> decode(String text) {
		int end = text.lastIndexOf("crc ");
		if (end < 0 || !text.startsWith(HEADER + "\n") || !text.substring(end).equals("crc " + crc(text.substring(0, end)) + "\n")) {
			return Optional.empty();
		}
		CableSlots out = EMPTY;
		try {
			for (String line : text.substring(HEADER.length() + 1, end).lines().toList()) {
				int space = line.indexOf(' ');
				int layer = Integer.parseInt(line.substring(0, Math.max(0, space)));
				if (out.used.containsKey(layer)) {
					return Optional.empty();
				}
				out = out.with(layer, line.substring(space + 1));
			}
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
		return Optional.of(out);
	}

	private static String crc(String text) {
		CRC32 crc = new CRC32();
		crc.update(text.getBytes(StandardCharsets.UTF_8));
		return String.format("%08x", crc.getValue());
	}

	@Override
	public boolean equals(Object o) {
		return o instanceof CableSlots s && used.equals(s.used);
	}

	@Override
	public int hashCode() {
		return used.hashCode();
	}

	@Override
	public String toString() {
		return "CableSlots" + used;
	}
}
