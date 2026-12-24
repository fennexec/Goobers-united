package dev.malady.device;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.List;
import java.util.stream.IntStream;

/** A device with things in it, seen by everyone. Hoppers work with it. */
public abstract class StockedDevice extends DeviceBlockEntity implements WorldlyContainer {
	private final NonNullList<ItemStack> items;
	private final int[] slots;

	protected StockedDevice(BlockEntityType<?> type, BlockPos pos, BlockState state, int size) {
		super(type, pos, state);
		items = NonNullList.withSize(size, ItemStack.EMPTY);
		slots = IntStream.range(0, size).toArray();
	}

	public final List<ItemStack> items() {
		return items;
	}

	@Override
	protected void write(ValueOutput output) {
		ContainerHelper.saveAllItems(output, items);
	}

	@Override
	protected void read(ValueInput input) {
		items.clear();
		ContainerHelper.loadAllItems(input, items);
	}

	/** Its contents are others now. */
	protected void stockChanged() {
		changed();
		if (level != null) {
			level.updateNeighbourForOutputSignal(worldPosition, getBlockState().getBlock());
		}
	}

	@Override
	public final int getContainerSize() {
		return items.size();
	}

	@Override
	public final boolean isEmpty() {
		return items.stream().allMatch(ItemStack::isEmpty);
	}

	@Override
	public final ItemStack getItem(int slot) {
		return items.get(slot);
	}

	@Override
	public final ItemStack removeItem(int slot, int count) {
		ItemStack taken = ContainerHelper.removeItem(items, slot, count);
		if (!taken.isEmpty()) {
			stockChanged();
		}
		return taken;
	}

	@Override
	public final ItemStack removeItemNoUpdate(int slot) {
		return ContainerHelper.takeItem(items, slot);
	}

	@Override
	public final void setItem(int slot, ItemStack stack) {
		items.set(slot, stack);
		stack.limitSize(getMaxStackSize(stack));
		stockChanged();
	}

	@Override
	public final boolean stillValid(Player player) {
		return Container.stillValidBlockEntity(this, player);
	}

	@Override
	public final void clearContent() {
		items.clear();
		stockChanged();
	}

	@Override
	public final int[] getSlotsForFace(Direction side) {
		return slots;
	}

	@Override
	public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction side) {
		return side != Direction.DOWN && canPlaceItem(slot, stack);
	}

	@Override
	public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
		return true;
	}

	@Override
	protected int signal() {
		return net.minecraft.world.inventory.AbstractContainerMenu.getRedstoneSignalFromContainer(this);
	}
}
