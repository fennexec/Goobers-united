package dev.malady.client.wear;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.malady.wear.WearSlot;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * Draws something that is worn. Other mods register theirs with {@link #register}; what only has a texture around the body needs none, see
 * {@link dev.malady.wear.Wearable}. {@link ItemOnBody} draws the item's own model.
 */
@FunctionalInterface
public interface WearRenderer {
	/**
	 * @param slim        the player has thin arms: 3 pixels, not 4
	 * @param firstPerson on one's own arm, seen from one's own eyes
	 */
	record View(Player player, WearSlot slot, ItemStack stack, boolean slim, boolean firstPerson, float partialTick) {
	}

	/** @param poses at the joint of the first part of the slot, moving with it. As in all models of players y goes down, and -z is the front */
	void render(View view, PoseStack poses, SubmitNodeCollector collector, int light);

	Map<Item, WearRenderer> REGISTERED = new HashMap<>();

	static void register(Item item, WearRenderer renderer) {
		REGISTERED.put(item, renderer);
	}
}
