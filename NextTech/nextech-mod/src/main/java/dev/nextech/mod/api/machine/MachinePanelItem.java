package dev.nextech.mod.api.machine;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

/**
 * A panel that covers one block of a finished machine from outside. Register an item of this class for a kind of your own; it fits every
 * machine that is built in frames. Its model is described in docs/MACHINE_KIT.md §4.
 */
public class MachinePanelItem extends Item {
	private final ResourceLocation model;

	/**
	 * A kind of panel.
	 *
	 * @param model      its model, such as {@code mymod:machine_part/glass_panel}
	 * @param properties the item's properties
	 */
	public MachinePanelItem(ResourceLocation model, Properties properties) {
		super(properties);
		this.model = model;
	}

	/** @return its model */
	public final ResourceLocation model() {
		return model;
	}
}
