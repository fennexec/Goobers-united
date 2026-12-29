package dev.grimm.tides.mythic;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;

/**
 * A unique Frame: a physical, globally unique Mythic for a Frame slot. Each is its own registered
 * item; subclass this to give one behaviour.
 */
public class FrameItem extends Item {
	public FrameItem(Properties properties) {
		// There is only one of each, so fire and lava must not take it.
		super(properties.stacksTo(1).rarity(Rarity.EPIC).fireResistant());
	}
}
