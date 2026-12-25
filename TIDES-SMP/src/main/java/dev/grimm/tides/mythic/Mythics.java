package dev.grimm.tides.mythic;

import dev.grimm.tides.TidesSMP;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Which items are Mythics: every Frame, and everything in the {@code tides:mythics} item tag. */
public final class Mythics {

	public static final TagKey<Item> TAG = TagKey.create(Registries.ITEM, TidesSMP.id("mythics"));

	private Mythics() {}

	public static boolean isMythic(ItemStack stack) {
		return stack.getItem() instanceof FrameItem || stack.is(holder -> holder.is(TAG));
	}

	/**
	 * True if the stack is a Mythic or carries one inside, so it may not enter restricted storage.
	 * A filled bundle or shulker box obtained elsewhere would otherwise smuggle one in.
	 */
	public static boolean containsMythic(ItemStack stack) {
		if (isMythic(stack)) {
			return true;
		}
		var container = stack.get(DataComponents.CONTAINER);
		if (container != null && container.nonEmptyItemCopyStream().anyMatch(Mythics::containsMythic)) {
			return true;
		}
		var bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
		return bundle != null && bundle.itemCopies().anyMatch(Mythics::containsMythic);
	}
}
