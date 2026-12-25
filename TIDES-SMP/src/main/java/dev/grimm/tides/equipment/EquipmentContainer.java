package dev.grimm.tides.equipment;

import dev.grimm.tides.mythic.FrameSlots;
import dev.grimm.tides.patron.TotemItem;
import dev.grimm.tides.patron.TotemStage;
import dev.grimm.tides.patron.UpgradeItem;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * A live view of the equipment for the menu: slot 0 is the Totem, slot 1 the Soul, slots 2 and 3
 * the Totem's progression slots, then one per registered Frame slot. It stores nothing itself and
 * is not an inventory.
 */
final class EquipmentContainer implements Container {

	static final int TOTEM = 0;
	static final int SOUL = 1;
	static final int FIRST_UPGRADE = 2;
	/** The stage each progression slot provides, in slot order. */
	static final List<TotemStage> UPGRADES = List.of(TotemStage.UTILITY, TotemStage.ACTIVE);
	static final int FIRST_FRAME = FIRST_UPGRADE + 2;

	private final ServerPlayer player;
	private final List<Identifier> frames = FrameSlots.ids();

	EquipmentContainer(ServerPlayer player) {
		this.player = player;
	}

	@Override
	public int getContainerSize() {
		return FIRST_FRAME + frames.size();
	}

	@Override
	public boolean isEmpty() {
		for (int slot = 0; slot < getContainerSize(); slot++) {
			if (!getItem(slot).isEmpty()) {
				return false;
			}
		}
		return true;
	}

	@Override
	public ItemStack getItem(int slot) {
		TidesEquipment equipment = EquipmentService.equipment(player);
		return switch (slot) {
			case TOTEM -> equipment.totem();
			case SOUL -> equipment.soul();
			case FIRST_UPGRADE, FIRST_UPGRADE + 1 -> installed(equipment.totem(), UPGRADES.get(slot - FIRST_UPGRADE));
			default -> equipment.frame(frames.get(slot - FIRST_FRAME));
		};
	}

	@Override
	public void setItem(int slot, ItemStack stack) {
		TidesEquipment equipment = EquipmentService.equipment(player);
		switch (slot) {
			case TOTEM -> EquipmentService.setTotem(player, stack);
			case SOUL -> EquipmentService.set(player, equipment.withSoul(stack));
			// Installing only: a progression item leaves its slot through degradation alone.
			case FIRST_UPGRADE, FIRST_UPGRADE + 1 -> {
				if (stack.getItem() instanceof UpgradeItem upgrade) {
					EquipmentService.upgradeTotem(player, upgrade.from(), upgrade.to());
				}
			}
			default -> EquipmentService.set(player, equipment.withFrame(frames.get(slot - FIRST_FRAME), stack));
		}
	}

	@Override
	public ItemStack removeItem(int slot, int amount) {
		if (slot >= FIRST_UPGRADE && slot < FIRST_FRAME) {
			return ItemStack.EMPTY;
		}
		ItemStack remaining = getItem(slot).copy();
		ItemStack removed = remaining.split(amount);
		if (!removed.isEmpty()) {
			setItem(slot, remaining.isEmpty() ? ItemStack.EMPTY : remaining);
		}
		return removed;
	}

	/** The upgrade item in a progression slot, as recorded by the Totem's stage. */
	private static ItemStack installed(ItemStack totem, TotemStage provided) {
		return totem.getItem() instanceof TotemItem && TotemItem.stageOf(totem).atLeast(provided)
				? UpgradeItem.providing(provided).getDefaultInstance() : ItemStack.EMPTY;
	}

	@Override
	public ItemStack removeItemNoUpdate(int slot) {
		return removeItem(slot, getItem(slot).getCount());
	}

	@Override
	public void setChanged() {
		// Changes are written through immediately.
	}

	@Override
	public boolean stillValid(Player viewer) {
		return viewer == player && player.isAlive();
	}

	@Override
	public void clearContent() {
		EquipmentService.set(player, TidesEquipment.EMPTY);
	}
}
