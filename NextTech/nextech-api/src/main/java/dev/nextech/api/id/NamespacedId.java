package dev.nextech.api.id;

import java.util.Objects;

/**
 * A loader-independent namespaced identifier such as {@code nextech:diagnostic_device}.
 *
 * <p>The character rules match Minecraft resource locations, so a {@code NamespacedId}
 * converts to a {@code ResourceLocation} and back without loss. The API uses this type
 * so that {@code nextech-api} and {@code nextech-core} stay free of Minecraft classes.
 *
 * @param namespace lowercase namespace, usually a mod id
 * @param path      lowercase path
 */
public record NamespacedId(String namespace, String path) implements Comparable<NamespacedId> {

	/**
	 * Validates both parts.
	 *
	 * @throws IllegalArgumentException if either part contains invalid characters or is empty
	 */
	public NamespacedId {
		Objects.requireNonNull(namespace, "namespace");
		Objects.requireNonNull(path, "path");
		if (namespace.isEmpty() || !namespace.chars().allMatch(NamespacedId::isValidNamespaceChar)) {
			throw new IllegalArgumentException("Invalid namespace: '" + namespace + "'");
		}
		if (path.isEmpty() || !path.chars().allMatch(NamespacedId::isValidPathChar)) {
			throw new IllegalArgumentException("Invalid path: '" + path + "'");
		}
	}

	/**
	 * Creates an identifier from its two parts.
	 *
	 * @param namespace the namespace
	 * @param path      the path
	 * @return the identifier
	 */
	public static NamespacedId of(String namespace, String path) {
		return new NamespacedId(namespace, path);
	}

	/**
	 * Parses {@code namespace:path}. A missing namespace is rejected rather than defaulted,
	 * so that persisted data never changes meaning silently.
	 *
	 * @param text the text to parse
	 * @return the identifier
	 * @throws IllegalArgumentException if the text is not a valid namespaced id
	 */
	public static NamespacedId parse(String text) {
		Objects.requireNonNull(text, "text");
		int colon = text.indexOf(':');
		if (colon <= 0 || colon != text.lastIndexOf(':')) {
			throw new IllegalArgumentException("Expected 'namespace:path' but got '" + text + "'");
		}
		return new NamespacedId(text.substring(0, colon), text.substring(colon + 1));
	}

	private static boolean isValidNamespaceChar(int c) {
		return c == '_' || c == '-' || c == '.' || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
	}

	private static boolean isValidPathChar(int c) {
		return c == '/' || isValidNamespaceChar(c);
	}

	@Override
	public int compareTo(NamespacedId other) {
		int result = namespace.compareTo(other.namespace);
		return result != 0 ? result : path.compareTo(other.path);
	}

	@Override
	public String toString() {
		return namespace + ':' + path;
	}
}
