package dev.nextech.api;

/**
 * Version of the public API contract, following semantic versioning rules described in
 * {@code docs/DEVICE_API.md}: a MAJOR change breaks binary compatibility for addons, a MINOR
 * change only adds things.
 */
public final class ApiVersion {
	/** Major version: breaking changes. */
	public static final int MAJOR = 1;
	/** Minor version: backwards-compatible additions. */
	public static final int MINOR = 2;

	private ApiVersion() {
	}

	/**
	 * Returns {@code MAJOR.MINOR}.
	 *
	 * @return the version string
	 */
	public static String string() {
		return MAJOR + "." + MINOR;
	}
}
