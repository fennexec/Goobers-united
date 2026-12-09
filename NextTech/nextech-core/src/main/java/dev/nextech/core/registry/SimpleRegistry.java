package dev.nextech.core.registry;

import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.registry.Keyed;
import dev.nextech.api.registry.Registry;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Registry backed by an insertion-ordered map. Not thread-safe: register from the main
 * initialisation thread only.
 *
 * @param <T> entry type
 */
public final class SimpleRegistry<T extends Keyed> implements Registry<T> {
	private final String name;
	private final Map<NamespacedId, T> entries = new LinkedHashMap<>();
	private boolean frozen;

	/**
	 * Creates a registry.
	 *
	 * @param name a human-readable name used in error messages
	 */
	public SimpleRegistry(String name) {
		this.name = Objects.requireNonNull(name, "name");
	}

	@Override
	public <E extends T> E register(E entry) {
		Objects.requireNonNull(entry, "entry");
		if (frozen) {
			throw new IllegalStateException("Registry '" + name + "' is frozen; cannot register " + entry.id());
		}
		T existing = entries.putIfAbsent(entry.id(), entry);
		if (existing != null) {
			throw new IllegalArgumentException("Duplicate id '" + entry.id() + "' in registry '" + name + "'");
		}
		return entry;
	}

	@Override
	public Optional<T> get(NamespacedId id) {
		return Optional.ofNullable(entries.get(id));
	}

	@Override
	public boolean contains(NamespacedId id) {
		return entries.containsKey(id);
	}

	@Override
	public Collection<T> entries() {
		return Collections.unmodifiableCollection(entries.values());
	}

	@Override
	public boolean isFrozen() {
		return frozen;
	}

	/** Closes registration. Calling it again has no effect. */
	public void freeze() {
		frozen = true;
	}

	/**
	 * Returns the registry name.
	 *
	 * @return the name
	 */
	public String name() {
		return name;
	}
}
