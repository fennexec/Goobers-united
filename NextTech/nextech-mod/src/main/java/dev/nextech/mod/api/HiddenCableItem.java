package dev.nextech.mod.api;

import dev.nextech.api.energy.EnergyCableType;
import dev.nextech.mod.cable.CableTypes;
import dev.nextech.mod.content.energy.EnergyCableItem;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/**
 * The item of an {@link EnergyCableType}. Register it under the type's id. Used on a block it lays one hidden cable; the
 * cable tool lays whole routes with it. Sneak-use takes a cable out.
 */
public class HiddenCableItem extends Item {
	private final EnergyCableType type;

	/**
	 * Creates the item.
	 *
	 * @param type       the cable it lays, registered in your plugin
	 * @param properties the item's properties, with its id set
	 */
	@SuppressWarnings("this-escape") // only noted here, used once the game runs
	public HiddenCableItem(EnergyCableType type, Properties properties) {
		super(properties);
		this.type = type;
		CableTypes.item(type, this);
	}

	/**
	 * The cable it lays.
	 *
	 * @return the type
	 */
	public final EnergyCableType type() {
		return type;
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		return EnergyCableItem.lay(context, CableTypes.layer(type.id().toString()));
	}
}
