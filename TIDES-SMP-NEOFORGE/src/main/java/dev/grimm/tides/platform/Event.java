package dev.grimm.tides.platform;

import net.minecraft.resources.ResourceLocation;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A list of listeners with one {@link #invoker()} that calls them all. This is the shape the
 * game code was written against; NeoForge events feed into it (see {@link Platform}).
 *
 * <p>Listeners may be registered in named phases; {@link #addPhaseOrdering} says which phase runs
 * first. Phases without an ordering run in the order they were first used.</p>
 */
public final class Event<T> {

	public static final ResourceLocation DEFAULT_PHASE = ResourceLocation.fromNamespaceAndPath("tides", "default");

	private final Class<T> type;
	private final Function<T[], T> invokerFactory;
	private final Map<ResourceLocation, List<T>> phases = new LinkedHashMap<>();
	private final List<ResourceLocation[]> orderings = new ArrayList<>();
	private volatile T invoker;

	Event(Class<T> type, Function<T[], T> invokerFactory) {
		this.type = type;
		this.invokerFactory = invokerFactory;
		phases.put(DEFAULT_PHASE, new ArrayList<>());
		rebuild();
	}

	public T invoker() {
		return invoker;
	}

	public synchronized void register(T listener) {
		register(DEFAULT_PHASE, listener);
	}

	public synchronized void register(ResourceLocation phase, T listener) {
		phases.computeIfAbsent(phase, p -> new ArrayList<>()).add(listener);
		rebuild();
	}

	/** Listeners of {@code first} run before those of {@code second}. */
	public synchronized void addPhaseOrdering(ResourceLocation first, ResourceLocation second) {
		phases.computeIfAbsent(first, p -> new ArrayList<>());
		phases.computeIfAbsent(second, p -> new ArrayList<>());
		orderings.add(new ResourceLocation[] {first, second});
		rebuild();
	}

	private void rebuild() {
		List<ResourceLocation> order = new ArrayList<>(phases.keySet());
		// A few orderings at most: repeat until stable.
		boolean changed = true;
		for (int pass = 0; changed && pass < 64; pass++) {
			changed = false;
			for (ResourceLocation[] pair : orderings) {
				int a = order.indexOf(pair[0]);
				int b = order.indexOf(pair[1]);
				if (a > b) {
					order.remove(a);
					order.add(b, pair[0]);
					changed = true;
				}
			}
		}
		List<T> all = new ArrayList<>();
		for (ResourceLocation phase : order) {
			all.addAll(phases.get(phase));
		}
		@SuppressWarnings("unchecked")
		T[] array = all.toArray((T[]) Array.newInstance(type, 0));
		invoker = invokerFactory.apply(array);
	}
}
