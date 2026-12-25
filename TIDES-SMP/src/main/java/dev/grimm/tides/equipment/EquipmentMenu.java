package dev.grimm.tides.equipment;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.combat.CombatTracker;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.mythic.FrameItem;
import dev.grimm.tides.mythic.FrameSlots;
import dev.grimm.tides.patron.TotemItem;
import dev.grimm.tides.patron.TotemStage;
import dev.grimm.tides.patron.UpgradeItem;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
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

import java.util.List;

/**
 * The equipment screen's slots: the Totem in the middle, Frames around it, the Totem's progression
 * slots on the left and the ascension slot on the right. The server validates every click through
 * these slots.
 */
public class EquipmentMenu extends AbstractContainerMenu {

	public static final MenuType<EquipmentMenu> TYPE = Registry.register(BuiltInRegistries.MENU,
			TidesSMP.id("equipment"), new MenuType<>(EquipmentMenu::new, FeatureFlags.VANILLA_SET));

	public static final int WIDTH = 212;
	public static final int HEIGHT = 230;
	public static final int TOTEM_X = 98;
	public static final int TOTEM_Y = 70;
	public static final int SOUL_X = 170;
	public static final int SOUL_Y = 70;
	public static final int UPGRADE_X = 26;
	public static final int UPGRADE_Y = 48;
	public static final int UPGRADE_SPACING = 44;
	public static final int INVENTORY_X = 25;
	public static final int INVENTORY_Y = 148;
	/** Distance between the Totem slot and the ring of Frame slots. */
	private static final int FRAME_RADIUS = 28;

	private final Player player;
	private final int equipmentSlots;

	/** Client side: the server sends the contents. */
	public EquipmentMenu(int containerId, Inventory inventory) {
		this(containerId, inventory,
				new SimpleContainer(EquipmentContainer.FIRST_FRAME + FrameSlots.ids().size()));
	}

	private EquipmentMenu(int containerId, Inventory inventory, Container equipment) {
		super(TYPE, containerId);
		this.player = inventory.player;
		this.equipmentSlots = equipment.getContainerSize();

		addSlot(new Slot(equipment, EquipmentContainer.TOTEM, TOTEM_X, TOTEM_Y, Slot.Section.EQUIPMENT) {
			@Override
			public boolean mayPlace(ItemStack stack) {
				// Placing onto a filled slot swaps, which removes the old Totem.
				return stack.getItem() instanceof TotemItem && (!hasItem() || EquipmentService.canRemoveTotem(player));
			}

			@Override
			public boolean mayPickup(Player viewer) {
				return EquipmentService.canRemoveTotem(viewer);
			}

			@Override
			public int getMaxStackSize() {
				return 1;
			}
		});
		addSlot(new Slot(equipment, EquipmentContainer.SOUL, SOUL_X, SOUL_Y, Slot.Section.EQUIPMENT) {
			@Override
			public boolean mayPlace(ItemStack stack) {
				return stack.is(holder -> holder.value() == TidesContent.SOUL_OF_THE_END)
						&& EquipmentService.canAscend(player);
			}

			@Override
			public boolean mayPickup(Player viewer) {
				return EquipmentService.canRemoveSoul(viewer);
			}

			@Override
			public int getMaxStackSize() {
				return 1;
			}
		});

		for (int i = 0; i < EquipmentContainer.UPGRADES.size(); i++) {
			TotemStage provided = EquipmentContainer.UPGRADES.get(i);
			addSlot(new Slot(equipment, EquipmentContainer.FIRST_UPGRADE + i, UPGRADE_X, UPGRADE_Y + i * UPGRADE_SPACING,
					Slot.Section.EQUIPMENT) {
				@Override
				public boolean mayPlace(ItemStack stack) {
					ItemStack totem = EquipmentService.equipment(player).totem();
					return stack.getItem() == UpgradeItem.providing(provided)
							&& totem.getItem() instanceof TotemItem
							&& TotemItem.stageOf(totem) == UpgradeItem.providing(provided).from();
				}

				@Override
				public boolean mayPickup(Player viewer) {
					return false;
				}

				@Override
				public int getMaxStackSize() {
					return 1;
				}
			});
		}

		List<Identifier> frames = FrameSlots.ids();
		for (int i = 0; i < frames.size(); i++) {
			// Rings of eight around the Totem slot; further rings only if ever needed.
			int[] offset = FRAME_OFFSETS[i % FRAME_OFFSETS.length];
			int ring = 1 + i / FRAME_OFFSETS.length;
			addSlot(new Slot(equipment, EquipmentContainer.FIRST_FRAME + i,
					TOTEM_X + offset[0] * ring * FRAME_RADIUS, TOTEM_Y + offset[1] * ring * FRAME_RADIUS, Slot.Section.EQUIPMENT) {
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

		addStandardInventorySlots(inventory, INVENTORY_X, INVENTORY_Y);
	}

	private static final int[][] FRAME_OFFSETS = {
			{-1, 0}, {1, 0}, {0, -1}, {0, 1}, {-1, -1}, {1, -1}, {-1, 1}, {1, 1}
	};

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
		boolean moved = index < equipmentSlots
				? moveItemStackTo(moving, equipmentSlots, slots.size(), true)
				: moveItemStackTo(moving, 0, equipmentSlots, false);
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

	/** Say why something to do with the Totem was refused. */
	public static void refuseInCombat(ServerPlayer player) {
		long seconds = CombatTracker.secondsLeft(player);
		player.sendOverlayMessage(Component.translatable("message.tides.in_combat",
				String.format("%d:%02d", seconds / 60, seconds % 60)));
	}
}
