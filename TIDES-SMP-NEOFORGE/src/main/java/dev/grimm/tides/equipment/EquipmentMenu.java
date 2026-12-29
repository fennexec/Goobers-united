package dev.grimm.tides.equipment;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.combat.CombatTracker;
import dev.grimm.tides.mythic.FrameItem;
import dev.grimm.tides.mythic.FrameSlots;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * The abilities menu: the table of abilities (drawn by the screen; choosing one is a request to the
 * server, see {@code TidesNetworking.ChooseAbility}), the Frame slots and the player's inventory. The
 * server validates every click on the Frame slots.
 */
public class EquipmentMenu extends AbstractContainerMenu {

	public static final MenuType<EquipmentMenu> TYPE = dev.grimm.tides.platform.Reg.queue(
			net.minecraft.core.registries.Registries.MENU, TidesSMP.id("equipment"),
			new MenuType<>(EquipmentMenu::new, FeatureFlags.VANILLA_SET));

	public static final int WIDTH = 212;
	public static final int HEIGHT = 230;
	/** The table of abilities: a column for each patron, a row for each slot. */
	public static final int GRID_X = 24;
	public static final int GRID_Y = 32;
	public static final int CELL = 20;
	public static final int CELL_SPACING = 22;
	/** The three chosen abilities. */
	public static final int LOADOUT_X = 22;
	public static final int LOADOUT_Y = 104;
	public static final int LOADOUT_SIZE = 24;
	public static final int LOADOUT_SPACING = 34;
	public static final int FRAME_X = 140;
	public static final int FRAME_Y = 106;
	public static final int FRAME_SPACING = 22;
	public static final int INVENTORY_X = 25;
	public static final int INVENTORY_Y = 148;

	private final int frameSlots;

	/** Client side: the server sends the contents. */
	public EquipmentMenu(int containerId, Inventory inventory) {
		this(containerId, inventory, new SimpleContainer(FrameSlots.ids().size()));
	}

	private EquipmentMenu(int containerId, Inventory inventory, Container frames) {
		super(TYPE, containerId);
		this.frameSlots = frames.getContainerSize();
		for (int i = 0; i < frameSlots; i++) {
			addSlot(new Slot(frames, i, FRAME_X + i * FRAME_SPACING, FRAME_Y) {
				@Override
				public boolean mayPlace(ItemStack stack) {
					return stack.getItem() instanceof FrameItem || stack.getItem() instanceof dev.grimm.tides.frame.EffectFrameItem;
				}

				@Override
				public int getMaxStackSize() {
					return 1;
				}
			});
		}
		// The player's inventory, then the hotbar a little apart: the vanilla layout.
		for (int row = 0; row < 3; row++) {
			for (int column = 0; column < 9; column++) {
				addSlot(new Slot(inventory, column + row * 9 + 9, INVENTORY_X + column * 18, INVENTORY_Y + row * 18));
			}
		}
		for (int column = 0; column < 9; column++) {
			addSlot(new Slot(inventory, column, INVENTORY_X + column * 18, INVENTORY_Y + 58));
		}
	}

	/** The menu is closed to anyone in combat. */
	public static void open(ServerPlayer player) {
		if (CombatTracker.inCombat(player)) {
			refuseInCombat(player);
			return;
		}
		player.openMenu(new SimpleMenuProvider(
				(id, inventory, viewer) -> new EquipmentMenu(id, inventory, new EquipmentContainer(player)),
				Component.translatable("screen.tides.equipment")));
	}

	@Override
	public ItemStack quickMoveStack(Player viewer, int index) {
		Slot slot = slots.get(index);
		if (!slot.hasItem() || !slot.mayPickup(viewer)) {
			return ItemStack.EMPTY;
		}
		ItemStack original = slot.getItem().copy();
		ItemStack moving = original.copy();
		boolean moved = index < frameSlots
				? moveItemStackTo(moving, frameSlots, slots.size(), true)
				: moveItemStackTo(moving, 0, frameSlots, false);
		if (!moved) {
			return ItemStack.EMPTY;
		}
		// Written back as a whole: equipment stacks must not be changed in place.
		slot.setByPlayer(moving.isEmpty() ? ItemStack.EMPTY : moving);
		return original;
	}

	@Override
	public boolean stillValid(Player viewer) {
		// Being drawn into a fight closes an open menu.
		return viewer.isAlive() && !CombatTracker.inCombat(viewer);
	}

	/** Say why the menu, or a change of abilities, was refused. */
	public static void refuseInCombat(ServerPlayer player) {
		long seconds = CombatTracker.secondsLeft(player);
		player.displayClientMessage(Component.translatable("message.tides.in_combat",
				String.format("%d:%02d", seconds / 60, seconds % 60)), true);
	}
}
