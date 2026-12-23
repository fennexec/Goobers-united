package dev.nextech.mod.content.machine;

import dev.nextech.mod.content.energy.RedstoneControl;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** The electric furnace's and the crusher's screen: input, output, progress, power, and the two buttons every machine has. */
public final class ProcessorMenu extends AbstractContainerMenu {
	/** Button: on or off. */
	public static final int TOGGLE = 0;
	/** Button: the next redstone mode. */
	public static final int REDSTONE = 1;
	/** Input slot. */
	public static final int INPUT_X = 26;
	/** Output slot. */
	public static final int OUTPUT_X = 134;
	/** Both slots. */
	public static final int SLOT_Y = 32;
	/** Inventory position. */
	public static final int INVENTORY_X = 8;
	/** Inventory position. */
	public static final int INVENTORY_Y = 104;
	private static final int DATA = 6;

	private final ProcessorBlock.Kind kind;
	private final @Nullable ProcessorBlockEntity machine;
	private final Container container;
	private final ContainerData data;

	/**
	 * Client side.
	 *
	 * @param kind      which machine
	 * @param id        the window id
	 * @param inventory the player's inventory
	 */
	public ProcessorMenu(ProcessorBlock.Kind kind, int id, Inventory inventory) {
		this(kind, id, inventory, null, new SimpleContainer(2), new SimpleContainerData(DATA));
	}

	ProcessorMenu(ProcessorBlock.Kind kind, int id, Inventory inventory, ProcessorBlockEntity machine) {
		this(kind, id, inventory, machine, machine, new ContainerData() {
			@Override
			public int get(int index) {
				return switch (index) {
					case 0 -> machine.permille();
					case 1 -> (int) machine.received();
					case 2 -> machine.state().ordinal();
					case 3 -> machine.isEnabled() ? 1 : 0;
					case 4 -> machine.redstone().ordinal();
					default -> machine.getBlockState().getValue(MachineBlock.POWERED) ? 1 : 0;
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

	private ProcessorMenu(ProcessorBlock.Kind kind, int id, Inventory inventory, @Nullable ProcessorBlockEntity machine, Container container, ContainerData data) {
		super(kind == ProcessorBlock.Kind.FURNACE ? MachineContent.ELECTRIC_FURNACE_MENU : MachineContent.CRUSHER_MENU, id);
		this.kind = kind;
		this.machine = machine;
		this.container = container;
		this.data = data;
		addSlot(new Slot(container, ProcessorBlockEntity.INPUT, INPUT_X, SLOT_Y));
		addSlot(new Slot(container, ProcessorBlockEntity.OUTPUT, OUTPUT_X, SLOT_Y) {
			@Override
			public boolean mayPlace(ItemStack stack) {
				return false;
			}

			@Override
			public void onTake(Player player, ItemStack stack) {
				if (machine != null && player instanceof ServerPlayer p) {
					award(p.level(), p.position(), machine.takeXp());
				}
				super.onTake(player, stack);
			}
		});
		addStandardInventorySlots(inventory, INVENTORY_X, INVENTORY_Y);
		addDataSlots(data);
	}

	/** Experience orbs for a smelted amount; the fraction is a chance, as in a furnace. */
	static void award(ServerLevel level, Vec3 at, float xp) {
		int whole = Mth.floor(xp);
		if (level.getRandom().nextFloat() < Mth.frac(xp)) {
			whole++;
		}
		if (whole > 0) {
			ExperienceOrb.award(level, at, whole);
		}
	}

	@Override
	public boolean clickMenuButton(Player player, int button) {
		if (machine == null || machine.isRemoved() || !stillValid(player) || machine.getLevel() == null) {
			return false;
		}
		switch (button) {
			case TOGGLE -> machine.setEnabled(!machine.isEnabled());
			case REDSTONE -> MachineBlock.setRedstone(machine.getLevel(), machine.getBlockPos(), machine.getBlockState().getValue(RedstoneControl.PROPERTY).next());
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
		boolean moved = index < 2 ? moveItemStackTo(stack, 2, slots.size(), true)
				: (machine == null || machine.accepts(stack)) && moveItemStackTo(stack, ProcessorBlockEntity.INPUT, ProcessorBlockEntity.INPUT + 1, false);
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
	public ProcessorBlock.Kind kind() {
		return kind;
	}

	/** @return how far the current item is, 0 to 1000 */
	public int permille() {
		return data.get(0);
	}

	/** @return energy of the last tick, FE */
	public int received() {
		return data.get(1);
	}

	/** @return the most it takes, FE/t */
	public long rate() {
		return kind == ProcessorBlock.Kind.FURNACE ? ElectricFurnaceBlockEntity.RATE : CrusherBlockEntity.RATE;
	}

	/** @return what it is up to */
	public ProcessorBlockEntity.State state() {
		return ProcessorBlockEntity.State.values()[Math.floorMod(data.get(2), ProcessorBlockEntity.State.values().length)];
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
}
