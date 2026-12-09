package dev.nextech.api.plugin;

/**
 * Entry point for mods that extend NexTech.
 *
 * <p>Declare implementations under the {@code "nextech"} entrypoint in {@code fabric.mod.json}.
 * NexTech calls every plugin once during its own initialisation, after its built-in
 * registrations and before the registries freeze. This avoids depending on mod
 * initialisation order.
 *
 * <pre>{@code
 * "entrypoints": { "nextech": [ "com.example.MyNexTechPlugin" ] }
 * }</pre>
 */
@FunctionalInterface
public interface NexTechPlugin {
	/**
	 * Registers content.
	 *
	 * @param registrar the registrar; do not keep it after this call returns
	 */
	void register(NexTechRegistrar registrar);
}
