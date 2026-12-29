package dev.grimm.tides.platform;

import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Objects created up front and registered when NeoForge opens their registry. Use it for things
 * that may be constructed early (data components, sounds, particles, menus, attachments, patrons);
 * blocks and items must use DeferredRegister instead, because they need an open registry to exist.
 */
public final class Reg {

	private record Entry<T>(ResourceLocation id, T value) {}

	private static final Map<ResourceKey<? extends Registry<?>>, List<Entry<?>>> QUEUE = new LinkedHashMap<>();
	private static boolean done;

	private Reg() {}

	public static synchronized <R, T extends R> T queue(ResourceKey<? extends Registry<R>> registry, ResourceLocation id, T value) {
		if (done) {
			throw new IllegalStateException("Too late to register " + id + " in " + registry.location());
		}
		QUEUE.computeIfAbsent(registry, key -> new ArrayList<>()).add(new Entry<>(id, value));
		return value;
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	static synchronized void onRegister(RegisterEvent event) {
		List<Entry<?>> entries = QUEUE.remove(event.getRegistryKey());
		if (entries != null) {
			for (Entry<?> entry : entries) {
				event.register((ResourceKey) event.getRegistryKey(), entry.id(), () -> entry.value());
			}
		}
	}

	/** Every registry has been through its event: anything still queued names a registry that does not exist. */
	static synchronized void finish() {
		done = true;
		if (!QUEUE.isEmpty()) {
			throw new IllegalStateException("Never registered: " + QUEUE.keySet());
		}
	}
}
