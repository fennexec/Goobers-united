package dev.bellum.gun;

import net.minecraft.world.item.Item;

public final class CartridgeItem extends Item {
	private final Cartridge cartridge;

	public CartridgeItem(Cartridge cartridge, Properties properties) {
		super(properties);
		this.cartridge = cartridge;
	}

	public Cartridge cartridge() {
		return cartridge;
	}
}
