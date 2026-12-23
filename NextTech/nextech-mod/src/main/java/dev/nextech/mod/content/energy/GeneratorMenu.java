package dev.nextech.mod.content.energy;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * The generator's screen, server side: a fuel slot whose items turn into fuel at once (what does not
 * fit waits there and goes back to the player on closing), its state, and two buttons. The slot is
 * the screen's own: the generator stores energy, never items.
 */
public final class GeneratorMenu extends AbstractContainerMenu {
	/** Button: enable or disable. */
	public static final int TOGGLE = 0;
	/** Button: the next redstone mode. */
	public static final int REDSTONE = 1;
	/** Fuel slot position. */
	public static final int SLOT_X = 17;
	/** Fuel slot position. */
	public static final int SLOT_Y = 54;
	/** Inventory position. */
	public static final int INVENTORY_X = 8;
	/** Inventory position. */
	public static final int INVENTORY_Y = 104;
	private static final int DATA = 5;

	private final SimpleContainer slot = new SimpleContainer(1);
	private final ContainerLevelAccess access;
	private final Level level;
	private final @Nullable GeneratorBlockEntity generator;
	private final ContainerData data;

	/**
	 * Client side.
	 *
	 * @param id        the window id
	 * @param inventory the player's inventory
	 */
	public GeneratorMenu(int id, Inventory inventory) {
		this(id, inventory, null, new SimpleContainerData(DATA), ContainerLevelAccess.NULL);
	}

	GeneratorMenu(int id, Inventory inventory, GeneratorBlockEntity generator) {
		this(id, inventory, generator, new ContainerData() {
			@Override
			public int get(int index) {
				return switch (index) { // values travel as shorts: fuel in furnace ticks is at most 32,000
					case 0 -> (int) ((generator.fuel() + GeneratorBlockEntity.FE_PER_BURN_TICK - 1) / GeneratorBlockEntity.FE_PER_BURN_TICK);
					case 1 -> (int) generator.produced();
					case 2 -> generator.isEnabled() ? 1 : 0;
					case 3 -> generator.getBlockState().getValue(RedstoneControl.PROPERTY).ordinal();
					default -> generator.getBlockState().getValue(GeneratorBlock.POWERED) ? 1 : 0;
				};
			}

			@Override
			public void set(int index, int value) {
			}

			@Override
			public int getCount() {
				return DATA;
			}
		}, ContainerLevelAccess.create(inventory.player.level(), generator.getBlockPos()));
	}

	private GeneratorMenu(int id, Inventory inventory, @Nullable GeneratorBlockEntity generator, ContainerData data, ContainerLevelAccess access) {
		super(EnergyContent.GENERATOR_MENU, id);
		this.generator = generator;
		this.data = data;
		this.access = access;
		this.level = inventory.player.level();
		addSlot(new Slot(slot, 0, SLOT_X, SLOT_Y) {
			@Override
			public boolean mayPlace(ItemStack stack) {
				return level.fuelValues().isFuel(stack);
			}
		});
		addStandardInventorySlots(inventory, INVENTORY_X, INVENTORY_Y);
		addDataSlots(data);
	}

	@Override
	public void broadcastChanges() {
		burn();
		super.broadcastChanges();
	}

	/** Turns what fits of the slot's items into fuel. */
	private void burn() {
		ItemStack stack = slot.getItem(0);
		if (generator == null || generator.isRemoved() || stack.isEmpty()) {
			return;
		}
		int fit = Math.min(generator.room(stack), stack.getCount());
		ItemStack left = stack.getItem().getCraftingRemainder();
		if (!left.isEmpty() && stack.getCount() > 1) {
			return; // only a single bucket leaves room for the empty one
		}
		if (fit <= 0) {
			return;
		}
		generator.addFuel(fit * generator.fuelValue(stack));
		stack.shrink(fit);
		slot.setItem(0, stack.isEmpty() ? left.copy() : stack);
		level.playSound(null, generator.getBlockPos(), SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.4f, 1.2f);
	}

	@Override
	public boolean clickMenuButton(Player player, int button) {
		if (generator == null || generator.isRemoved() || !stillValid(player)) {
			return false;
		}
		switch (button) {
			case TOGGLE -> generator.setEnabled(!generator.isEnabled());
			case REDSTONE -> GeneratorBlock.setRedstone(level, generator.getBlockPos(), generator.getBlockState().getValue(RedstoneControl.PROPERTY).next());
			default -> {
				return false;
			}
		}
		level.playSound(null, generator.getBlockPos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3f, 0.7f);
		return true;
	}

	@Override
	public ItemStack quickMoveStack(Player player, int index) {
		Slot from = slots.get(index);
		if (!from.hasItem()) {
			return ItemStack.EMPTY;
		}
		ItemStack stack = from.getItem();
		ItemStack before = stack.copy();
		boolean moved = index == 0 ? moveItemStackTo(stack, 1, slots.size(), true) : moveItemStackTo(stack, 0, 1, false);
		if (!moved) {
			return ItemStack.EMPTY;
		}
		if (stack.isEmpty()) {
			from.setByPlayer(ItemStack.EMPTY);
		} else {
			from.setChanged();
		}
		return index == 0 ? before : ItemStack.EMPTY; // one stack a click: the slot empties itself, so repeating would take all fuel
	}

	@Override
	public boolean stillValid(Player player) {
		return stillValid(access, player, EnergyContent.GENERATOR);
	}

	@Override
	public void removed(Player player) {
		super.removed(player);
		access.execute((l, pos) -> clearContainer(player, slot));
	}

	/** @return fuel, FE */
	public long fuel() {
		return data.get(0) * GeneratorBlockEntity.FE_PER_BURN_TICK;
	}

	/** @return what the grid took last tick, FE */
	public int produced() {
		return data.get(1);
	}

	/** @return whether it may run */
	public boolean enabled() {
		return data.get(2) != 0;
	}

	/** @return how it follows redstone */
	public RedstoneControl redstone() {
		return RedstoneControl.values()[Math.floorMod(data.get(3), RedstoneControl.values().length)];
	}

	/** @return its redstone input */
	public boolean powered() {
		return data.get(4) != 0;
	}
}
