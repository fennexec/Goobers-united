package dev.nextech.mod.content.fluid;

import dev.nextech.mod.content.energy.RedstoneControl;
import dev.nextech.mod.content.fluid.FluidMachineBlock.Kind;
import dev.nextech.mod.content.machine.MachineBlock;
import dev.nextech.mod.content.machine.ProcessorBlockEntity.State;
import dev.nextech.mod.fluid.FluidData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/** The screen of melter, mixer and bottler: slots, tanks, progress, power, and the two buttons every machine has. */
public final class FluidMachineMenu extends AbstractContainerMenu {
	/** Button: on or off. */
	public static final int TOGGLE = 0;
	/** Button: the next redstone mode. */
	public static final int REDSTONE = 1;
	/** Inventory position. */
	public static final int INVENTORY_X = 8;
	/** Inventory position. */
	public static final int INVENTORY_Y = 112;
	/** Both slots. */
	public static final int SLOT_Y = 36;
	private static final int FIXED = 6;
	private static final int DATA = FIXED + 2 * FluidMachineBlockEntity.TANKS;

	private final Kind kind;
	private final @Nullable FluidMachineBlockEntity machine;
	private final Container container;
	private final ContainerData data;
	private final int own;

	/**
	 * Client side.
	 *
	 * @param kind      which machine
	 * @param id        the window id
	 * @param inventory the player's inventory
	 */
	public FluidMachineMenu(Kind kind, int id, Inventory inventory) {
		this(kind, id, inventory, null, new SimpleContainer(2), new SimpleContainerData(DATA));
	}

	FluidMachineMenu(Kind kind, int id, Inventory inventory, FluidMachineBlockEntity machine) {
		this(kind, id, inventory, machine, machine, new ContainerData() {
			@Override
			public int get(int index) {
				return switch (index) {
					case 0 -> machine.permille();
					case 1 -> (int) machine.received();
					case 2 -> machine.state().ordinal();
					case 3 -> machine.isEnabled() ? 1 : 0;
					case 4 -> machine.redstone().ordinal();
					case 5 -> machine.getBlockState().getValue(MachineBlock.POWERED) ? 1 : 0;
					default -> {
						var tank = machine.tank((index - FIXED) / 2);
						yield (index - FIXED) % 2 == 0 ? BuiltInRegistries.FLUID.getId(tank.variant.getFluid()) : (int) Math.ceilDiv(tank.amount, FluidData.MB);
					}
				};
			}

			@Override
			public void set(int index, int value) {
			}

			@Override
			public int getCount() {
				return DATA;
			}
		});
	}

	private FluidMachineMenu(Kind kind, int id, Inventory inventory, @Nullable FluidMachineBlockEntity machine, Container container, ContainerData data) {
		super(switch (kind) {
			case MELTER -> FluidContent.MELTER_MENU;
			case MIXER -> FluidContent.MIXER_MENU;
			case BOTTLER -> FluidContent.BOTTLER_MENU;
		}, id);
		this.kind = kind;
		this.machine = machine;
		this.container = container;
		this.data = data;
		if (kind != Kind.MIXER) {
			addSlot(new Slot(container, FluidMachineBlockEntity.INPUT, kind == Kind.MELTER ? 26 : 50, SLOT_Y));
		}
		if (kind == Kind.BOTTLER) {
			addSlot(new Slot(container, FluidMachineBlockEntity.OUTPUT, 140, SLOT_Y) {
				@Override
				public boolean mayPlace(ItemStack stack) {
					return false;
				}
			});
		}
		own = slots.size();
		addStandardInventorySlots(inventory, INVENTORY_X, INVENTORY_Y);
		addDataSlots(data);
	}

	@Override
	public boolean clickMenuButton(Player player, int button) {
		if (machine == null || machine.isRemoved() || !stillValid(player) || machine.getLevel() == null) {
			return false;
		}
		switch (button) {
			case TOGGLE -> machine.setEnabled(!machine.isEnabled());
			case REDSTONE -> machine.setRedstone(dev.nextech.api.machine.RedstoneMode.values()[machine.getBlockState().getValue(RedstoneControl.PROPERTY).next().ordinal()]);
			default -> {
				return false;
			}
		}
		machine.getLevel().playSound(null, machine.getBlockPos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3f, 0.7f);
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
		boolean moved = index < own ? moveItemStackTo(stack, own, slots.size(), true)
				: kind != Kind.MIXER && (machine == null || machine.accepts(stack)) && moveItemStackTo(stack, 0, 1, false);
		if (!moved) {
			return ItemStack.EMPTY;
		}
		if (stack.isEmpty()) {
			from.setByPlayer(ItemStack.EMPTY);
		} else {
			from.setChanged();
		}
		if (stack.getCount() == before.getCount()) {
			return ItemStack.EMPTY;
		}
		from.onTake(player, stack);
		return before;
	}

	@Override
	public boolean stillValid(Player player) {
		return container.stillValid(player);
	}

	/** @return which machine */
	public Kind kind() {
		return kind;
	}

	/** @return how far the current recipe is, 0 to 1000 */
	public int permille() {
		return data.get(0);
	}

	/** @return energy of the last tick, FE */
	public int received() {
		return data.get(1);
	}

	/** @return what it is up to */
	public State state() {
		return State.values()[Math.floorMod(data.get(2), State.values().length)];
	}

	/** @return whether it may run */
	public boolean enabled() {
		return data.get(3) != 0;
	}

	/** @return how it follows redstone */
	public RedstoneControl redstone() {
		return RedstoneControl.values()[Math.floorMod(data.get(4), RedstoneControl.values().length)];
	}

	/** @return its redstone input */
	public boolean powered() {
		return data.get(5) != 0;
	}

	/**
	 * The fluid in a tank.
	 *
	 * @param tank 0 to 2
	 * @return the fluid
	 */
	public Fluid fluid(int tank) {
		return BuiltInRegistries.FLUID.byId(data.get(FIXED + 2 * tank));
	}

	/**
	 * How much is in a tank.
	 *
	 * @param tank 0 to 2
	 * @return millibuckets
	 */
	public int amount(int tank) {
		return data.get(FIXED + 2 * tank + 1);
	}
}
