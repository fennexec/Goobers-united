package dev.nextech.mod.content.machine;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.energy.EnergyConsumer;
import dev.nextech.api.machine.Machine;
import dev.nextech.api.machine.RedstoneMode;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import dev.nextech.core.energy.NodeStatus;
import dev.nextech.mod.content.energy.ComparatorOutput;
import dev.nextech.mod.content.energy.EnergyDeviceBlockEntity;
import dev.nextech.mod.energy.EnergyMirrorHost;
import dev.nextech.mod.energy.EnergyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * Base host of the machines: an energy consumer that holds items and is a {@link Machine}. Items, progress and the
 * switch are saved with the block (one place, so a crash never keeps one without the other). Nothing here loads a chunk.
 */
public abstract class MachineBlockEntity extends EnergyDeviceBlockEntity implements EnergyMirrorHost, WorldlyContainer, Machine {
	/** The working light stays on this long after the last energy, so that a trickle does not make it flicker. */
	private static final int AFTERGLOW = 10;

	private final NonNullList<ItemStack> items;
	private final ComparatorOutput comparators = new ComparatorOutput();
	private boolean enabled = true;
	private long received;
	private long workedAt = Long.MIN_VALUE / 2;

	protected MachineBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state, int slots) {
		super(type, pos, state);
		this.items = NonNullList.withSize(slots, ItemStack.EMPTY);
	}

	/** @return the most it takes, FE/t */
	public abstract long rate();

	/** What it could use now, FE, if it is on; 0 without work. Asked every tick in the POWER phase. */
	protected abstract long wanted();

	/** Energy for what {@link #wanted} said, in the same tick. */
	protected abstract void work(long fe);

	@Override
	protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
		builder.add(NexTechCapabilities.MACHINE, this);
		builder.add(NexTechCapabilities.ENERGY_CONSUMER, new EnergyConsumer() {
			@Override
			public long maxConsumption() {
				return rate();
			}

			@Override
			public long request() {
				return enabled ? Math.min(rate(), wanted()) : 0;
			}

			@Override
			public void onReceived(long got, long requested) {
				received = got;
				if (got > 0 && level != null) {
					workedAt = level.getGameTime();
					work(got);
				}
			}
		});
	}

	@Override
	public BlockState mirror(BlockState current, NodeStatus status, EnergyWorld world) {
		if (status.received() == 0) {
			received = 0;
		}
		comparators.update(this, signal());
		return current.setValue(MachineBlock.ACTIVE, working());
	}

	/** @return whether it got energy just now */
	public boolean working() {
		return enabled && level != null && level.getGameTime() - workedAt <= AFTERGLOW;
	}

	/** @return energy of the last tick, FE */
	public long received() {
		return received;
	}

	/** @return a comparator's reading, 0 to 15 */
	public abstract int signal();

	// ------------------------------------------------------------------ Machine

	@Override
	public boolean isEnabled() {
		return enabled;
	}

	@Override
	public boolean setEnabled(boolean value) {
		if (enabled == value) {
			return false;
		}
		enabled = value;
		setChanged();
		return true;
	}

	@Override
	public RedstoneMode redstone() {
		return MachineBlock.mode(getBlockState());
	}

	@Override
	public boolean setRedstone(RedstoneMode mode) {
		return level != null && MachineBlock.setRedstone(level, getBlockPos(), MachineBlock.control(mode));
	}

	// ------------------------------------------------------------------ saving

	/** Marks the chunk for saving, without vanilla's comparator update (it can load the chunk next door; {@link #mirror} tells them). */
	@Override
	public void setChanged() {
		if (level != null) {
			level.blockEntityChanged(worldPosition);
		}
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		items.clear();
		ContainerHelper.loadAllItems(input, items);
		enabled = input.getBooleanOr("enabled", true);
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		ContainerHelper.saveAllItems(output, items);
		output.putBoolean("enabled", enabled);
	}

	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		super.preRemoveSideEffects(pos, state);
		if (level != null && !level.isClientSide()) {
			Containers.dropContents(level, pos, this);
		}
	}

	// ------------------------------------------------------------------ container

	@Override
	public int getContainerSize() {
		return items.size();
	}

	@Override
	public boolean isEmpty() {
		return items.stream().allMatch(ItemStack::isEmpty);
	}

	@Override
	public ItemStack getItem(int slot) {
		return items.get(slot);
	}

	@Override
	public ItemStack removeItem(int slot, int count) {
		ItemStack taken = ContainerHelper.removeItem(items, slot, count);
		if (!taken.isEmpty()) {
			changed(slot);
		}
		return taken;
	}

	@Override
	public ItemStack removeItemNoUpdate(int slot) {
		return ContainerHelper.takeItem(items, slot);
	}

	@Override
	public void setItem(int slot, ItemStack stack) {
		items.set(slot, stack);
		stack.limitSize(getMaxStackSize(stack));
		changed(slot);
	}

	/** A slot's content changed. */
	protected void changed(int slot) {
		setChanged();
	}

	@Override
	public boolean stillValid(Player player) {
		return Container.stillValidBlockEntity(this, player);
	}

	@Override
	public void clearContent() {
		items.clear();
		setChanged();
	}
}
