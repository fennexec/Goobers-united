package dev.nextech.mod.content.kit;

import dev.nextech.api.machine.RedstoneMode;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.stream.IntStream;

/** The screen of every machine of the kit: its slots, and a {@link View} the server sends when it changes. */
public final class MachineKitMenu extends AbstractContainerMenu {
	/** Button: on or off. */
	public static final int TOGGLE = 0;
	/** Button: the next redstone mode. */
	public static final int REDSTONE = 1;
	/** Inventory position. */
	public static final int INVENTORY_Y = 112;
	private static final int TELL_TICKS = 4;

	/**
	 * A tank on the screen.
	 *
	 * @param fluid    what is in it
	 * @param amount   droplets
	 * @param capacity droplets
	 */
	public record Tank(FluidVariant fluid, long amount, long capacity) {
		static final StreamCodec<RegistryFriendlyByteBuf, Tank> CODEC = StreamCodec.composite(FluidVariant.PACKET_CODEC, Tank::fluid,
				ByteBufCodecs.VAR_LONG, Tank::amount, ByteBufCodecs.VAR_LONG, Tank::capacity, Tank::new);
	}

	/**
	 * What the screen shows.
	 *
	 * @param text      what the machine is up to
	 * @param running   whether it runs
	 * @param enabled   whether it is on
	 * @param redstone  how it follows redstone, a {@link RedstoneMode}'s number
	 * @param powered   its redstone input
	 * @param energy    energy of the last tick, FE
	 * @param maxEnergy the most, FE/t; 0 for a machine without energy
	 * @param progress  0 to 1, negative for none
	 * @param tanks     its tanks
	 * @param parts     its parts
	 */
	public record View(String text, boolean running, boolean enabled, int redstone, boolean powered, long energy, long maxEnergy, float progress, List<Tank> tanks, List<ItemStack> parts) {
		static final StreamCodec<RegistryFriendlyByteBuf, View> CODEC = StreamCodec.ofMember(View::write, View::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(text.length() > 100 ? text.substring(0, 100) : text, 100);
			buf.writeByte((running ? 1 : 0) | (enabled ? 2 : 0) | (powered ? 4 : 0) | redstone << 3);
			buf.writeVarLong(energy);
			buf.writeVarLong(maxEnergy);
			buf.writeFloat(progress);
			Tank.CODEC.apply(ByteBufCodecs.list(16)).encode(buf, tanks);
			ItemStack.STREAM_CODEC.apply(ByteBufCodecs.list(16)).encode(buf, parts);
		}

		private static View read(RegistryFriendlyByteBuf buf) {
			String text = buf.readUtf(100);
			int bits = buf.readByte();
			return new View(text, (bits & 1) != 0, (bits & 2) != 0, bits >> 3 & 3, (bits & 4) != 0, buf.readVarLong(), buf.readVarLong(), buf.readFloat(),
					Tank.CODEC.apply(ByteBufCodecs.list(16)).decode(buf), ItemStack.STREAM_CODEC.apply(ByteBufCodecs.list(16)).decode(buf));
		}

		private boolean same(View other) {
			return text.equals(other.text) && running == other.running && enabled == other.enabled && redstone == other.redstone && powered == other.powered
					&& energy == other.energy && maxEnergy == other.maxEnergy && Math.abs(progress - other.progress) < 0.004f && tanks.equals(other.tanks)
					&& MachineKitMenu.same(parts, other.parts);
		}
	}

	private static boolean same(List<ItemStack> a, List<ItemStack> b) {
		return a.size() == b.size() && IntStream.range(0, a.size()).allMatch(i -> ItemStack.matches(a.get(i), b.get(i)));
	}

	/**
	 * Where a slot is.
	 *
	 * @param x  place on the screen
	 * @param y  place on the screen
	 * @param in whether players put items in
	 */
	public record Place(int x, int y, boolean in) {
		static final StreamCodec<RegistryFriendlyByteBuf, Place> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Place::x, ByteBufCodecs.VAR_INT, Place::y,
				ByteBufCodecs.BOOL, Place::in, Place::new);
	}

	/**
	 * What the client needs to open the screen.
	 *
	 * @param slots its slots
	 * @param view  what it shows at first
	 */
	public record Opening(List<Place> slots, View view) {
		static final StreamCodec<RegistryFriendlyByteBuf, Opening> CODEC = StreamCodec.composite(Place.CODEC.apply(ByteBufCodecs.list(64)), Opening::slots,
				View.CODEC, Opening::view, Opening::new);
	}

	/**
	 * Server → client: an open screen shows something else now.
	 *
	 * @param menu the window id
	 * @param view what it shows
	 */
	public record Payload(int menu, View view) implements CustomPacketPayload {
		/** Payload type id. */
		public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("nextech", "machine_kit"));
		/** Stream codec. */
		public static final StreamCodec<RegistryFriendlyByteBuf, Payload> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Payload::menu, View.CODEC, Payload::view, Payload::new);

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	private final @Nullable MachineKitBlockEntity machine;
	private final Player player;
	private final Container container;
	private final int own;
	private View view;
	private int ticks;

	/** Client side. */
	MachineKitMenu(int id, Inventory inventory, Opening opening) {
		this(id, inventory, opening, new SimpleContainer(opening.slots().size()), null);
	}

	/**
	 * Both sides.
	 *
	 * @param id        the window id
	 * @param inventory the player's inventory
	 * @param opening   its slots and what it shows at first
	 * @param container the machine's items
	 * @param machine   the machine, on the server
	 */
	public MachineKitMenu(int id, Inventory inventory, Opening opening, Container container, @Nullable MachineKitBlockEntity machine) {
		super(KitContent.MENU, id);
		this.machine = machine;
		this.player = inventory.player;
		this.container = container;
		this.view = opening.view();
		for (int i = 0; i < opening.slots().size(); i++) {
			Place place = opening.slots().get(i);
			addSlot(new Slot(container, i, place.x(), place.y()) {
				@Override
				public boolean mayPlace(ItemStack stack) {
					return place.in() && container.canPlaceItem(getContainerSlot(), stack);
				}
			});
		}
		own = slots.size();
		addStandardInventorySlots(inventory, 8, INVENTORY_Y);
	}

	@Override
	public void broadcastChanges() {
		super.broadcastChanges();
		if (machine != null && player instanceof ServerPlayer to && ticks++ % TELL_TICKS == 0 && !machine.isRemoved()) {
			View now = machine.view();
			if (!now.same(view)) {
				view = now;
				ServerPlayNetworking.send(to, new Payload(containerId, now));
			}
		}
	}

	/** @return what the screen shows */
	public View view() {
		return view;
	}

	/** The server told what to show (client). */
	public void show(View now) {
		view = now;
	}

	@Override
	public boolean clickMenuButton(Player who, int button) {
		if (machine == null || !stillValid(who) || machine.getLevel() == null) {
			return false;
		}
		switch (button) {
			case TOGGLE -> machine.setEnabled(!machine.isEnabled());
			case REDSTONE -> machine.setRedstone(RedstoneMode.values()[(machine.redstone().ordinal() + 1) % RedstoneMode.values().length]);
			default -> {
				return false;
			}
		}
		machine.getLevel().playSound(null, machine.getBlockPos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3f, 0.7f);
		return true;
	}

	@Override
	public ItemStack quickMoveStack(Player who, int index) {
		Slot from = slots.get(index);
		if (!from.hasItem()) {
			return ItemStack.EMPTY;
		}
		ItemStack stack = from.getItem();
		ItemStack before = stack.copy();
		if (!(index < own ? moveItemStackTo(stack, own, slots.size(), true) : own > 0 && moveItemStackTo(stack, 0, own, false))) {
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
		from.onTake(who, stack);
		return before;
	}

	@Override
	public boolean stillValid(Player who) {
		return container.stillValid(who);
	}
}
