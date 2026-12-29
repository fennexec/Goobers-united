package dev.grimm.tides.equipment;

import dev.grimm.tides.mythic.FrameSlots;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * A live view of the Frame slots for the menu, one per registered Frame slot. It stores nothing
 * itself and is not an inventory.
 */
final class EquipmentContainer implements Container {

	private final ServerPlayer player;
	private final List<ResourceLocation> frames = FrameSlots.ids();

	EquipmentContainer(ServerPlayer player) {
		this.player = player;
	}

	@Override
	public int getContainerSize() {
		return frames.size();
	}

	@Override
	public boolean isEmpty() {
		return EquipmentService.equipment(player).frames().isEmpty();
	}

	@Override
	public ItemStack getItem(int slot) {
		return EquipmentService.equipment(player).frame(frames.get(slot));
	}

	@Override
	public void setItem(int slot, ItemStack stack) {
		EquipmentService.set(player, EquipmentService.equipment(player).withFrame(frames.get(slot), stack));
	}

	@Override
	public ItemStack removeItem(int slot, int amount) {
		ItemStack remaining = getItem(slot).copy();
		ItemStack removed = remaining.split(amount);
		if (!removed.isEmpty()) {
			setItem(slot, remaining.isEmpty() ? ItemStack.EMPTY : remaining);
		}
		return removed;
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
