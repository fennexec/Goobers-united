package dev.nextech.mod.api;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;

/**
 * NexTech's creative tab. Add your items with Fabric's own event:
 * {@code ItemGroupEvents.modifyEntriesEvent(NexTechTab.KEY).register(entries -> entries.accept(MY_ITEM))}.
 */
public final class NexTechTab {
	/** The tab. */
	public static final ResourceKey<CreativeModeTab> KEY = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
			ResourceLocation.fromNamespaceAndPath("nextech", "main"));

	private NexTechTab() {
	}
}
