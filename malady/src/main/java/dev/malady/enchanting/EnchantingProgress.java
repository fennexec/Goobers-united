package dev.malady.enchanting;

/** What the enchanting table's menu tells its screen. */
public interface EnchantingProgress {
	/** The offer the table works on, 0 to 2, or -1. */
	int malady$offer();

	/** How far it is, 0 to 100. */
	int malady$percent();
}
