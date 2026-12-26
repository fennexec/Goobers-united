package dev.nextech.mod.content.workbench;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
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

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/** The workbench's screen: its slots, what it can make, and a {@link View} the server sends when it changes. */
public final class WorkbenchMenu extends AbstractContainerMenu {
	/** Button: on or off. */
	public static final int TOGGLE = 0;
	/** Button: give up what lies ahead. */
	public static final int CANCEL = 2;
	/** Buttons from here on add the optional piece of that number. */
	public static final int MOUNT = 10;
	/** Buttons from here on make something: {@code ORDER + recipe * STEP + runs}. */
	public static final int ORDER = 100_000;
	/** Buttons from here on have the motor make something again and again; the same one again stops it. */
	public static final int REPEAT = 50_000;
	/** See {@link #ORDER}. */
	public static final int STEP = 1000;
	/** Inventory position. */
	public static final int INVENTORY_X = 43;
	/** Inventory position. */
	public static final int INVENTORY_Y = 146;
	private static final int TELL_TICKS = 4;
	private static final int SLOTS = WorkbenchBlockEntity.ALL_STOCK + WorkbenchBlockEntity.OUT;

	/**
	 * Something that will be made.
	 *
	 * @param item  what
	 * @param count how many
	 * @param out   whether it was asked for, or is used up in something else
	 */
	public record Queued(ItemStack item, int count, boolean out) {
		static final StreamCodec<RegistryFriendlyByteBuf, Queued> CODEC = StreamCodec.composite(ItemStack.STREAM_CODEC, Queued::item, ByteBufCodecs.VAR_INT, Queued::count,
				ByteBufCodecs.BOOL, Queued::out, Queued::new);

		private boolean same(Queued other) {
			return count == other.count && out == other.out && ItemStack.matches(item, other.item);
		}
	}

	/**
	 * What the screen shows.
	 *
	 * @param text      what it is up to
	 * @param enabled   whether it is on
	 * @param working   whether something is being made
	 * @param energy    energy of the last tick, FE
	 * @param maxEnergy the most its motor takes, FE/t; 0 without
	 * @param progress  of the work in hand, 0 to 1
	 * @param ahead     what will be made, in order
	 * @param repeat    the recipe the motor repeats, or ""
	 * @param upgrades  the upgrades it has
	 */
	public record View(String text, boolean enabled, boolean working, long energy, long maxEnergy, float progress, List<Queued> ahead, String repeat, List<String> upgrades) {
		static final StreamCodec<RegistryFriendlyByteBuf, View> CODEC = StreamCodec.ofMember(View::write, View::read);

		private void write(RegistryFriendlyByteBuf buf) {
			buf.writeUtf(text, 200);
			buf.writeBoolean(enabled);
			buf.writeBoolean(working);
			buf.writeVarLong(energy);
			buf.writeVarLong(maxEnergy);
			buf.writeFloat(progress);
			Queued.CODEC.apply(ByteBufCodecs.list()).encode(buf, ahead);
			buf.writeUtf(repeat);
			ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()).encode(buf, upgrades);
		}

		private static View read(RegistryFriendlyByteBuf buf) {
			return new View(buf.readUtf(200), buf.readBoolean(), buf.readBoolean(), buf.readVarLong(), buf.readVarLong(), buf.readFloat(),
					Queued.CODEC.apply(ByteBufCodecs.list()).decode(buf), buf.readUtf(), ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()).decode(buf));
		}

		private boolean same(View o) {
			return text.equals(o.text) && enabled == o.enabled && working == o.working && energy == o.energy && maxEnergy == o.maxEnergy
					&& progress == o.progress && repeat.equals(o.repeat) && upgrades.equals(o.upgrades) && ahead.size() == o.ahead.size()
					&& IntStream.range(0, ahead.size()).allMatch(i -> ahead.get(i).same(o.ahead.get(i)));
		}
	}

	/**
	 * What the client needs to open the screen.
	 *
	 * @param recipes what a workbench can make
	 * @param view    what is shown at first
	 */
	public record Opening(List<BenchRecipe.Entry> recipes, View view) {
		static final StreamCodec<RegistryFriendlyByteBuf, Opening> CODEC = StreamCodec.composite(BenchRecipe.Entry.CODEC.apply(ByteBufCodecs.list()), Opening::recipes,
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
		public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("nextech", "workbench"));
		/** Stream codec. */
		public static final StreamCodec<RegistryFriendlyByteBuf, Payload> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Payload::menu, View.CODEC, Payload::view, Payload::new);

		@Override
		public Type<Payload> type() {
			return TYPE;
		}
	}

	private final @Nullable WorkbenchBlockEntity bench;
	private final Player player;
	private final Container container;
	private final List<BenchRecipe.Entry> recipes;
	private View view;
	private int ticks;

	/** Client side. */
	WorkbenchMenu(int id, Inventory inventory, Opening opening) {
		this(id, inventory, opening, new SimpleContainer(SLOTS), null);
	}

	WorkbenchMenu(int id, Inventory inventory, Opening opening, Container container, @Nullable WorkbenchBlockEntity bench) {
		super(WorkbenchContent.MENU, id);
		this.bench = bench;
		this.player = inventory.player;
		this.container = container;
		this.recipes = opening.recipes();
		this.view = opening.view();
		for (int i = 0; i < SLOTS; i++) {
			boolean stock = i < WorkbenchBlockEntity.ALL_STOCK;
			int x = stock ? 9 + 18 * (i % WorkbenchBlockEntity.STOCK) : 187 + 18 * (i - WorkbenchBlockEntity.ALL_STOCK);
			boolean drawer = stock && i >= WorkbenchBlockEntity.STOCK;
			addSlot(new Slot(container, i, x, drawer ? 116 : 98) {
				@Override
				public boolean mayPlace(ItemStack stack) {
					return stock && isActive() && container.canPlaceItem(getContainerSlot(), stack);
				}

				@Override
				public boolean isActive() {
					return !drawer || hasItem() || view.upgrades().contains(WorkbenchBlockEntity.DRAWERS);
				}
			});
		}
		addStandardInventorySlots(inventory, INVENTORY_X, INVENTORY_Y);
	}

	@Override
	public void broadcastChanges() {
		super.broadcastChanges();
		if (bench != null && player instanceof ServerPlayer to && ticks++ % TELL_TICKS == 0 && !bench.isRemoved()) {
			View now = bench.benchView();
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

	/** @return what a workbench can make */
	public List<BenchRecipe.Entry> recipes() {
		return recipes;
	}

	/** What there is to make things of: the stock, then what the player carries. */
	private List<ItemStack> have() {
		List<ItemStack> out = new ArrayList<>();
		for (int i = 0; i < WorkbenchBlockEntity.ALL_STOCK; i++) {
			out.add(container.getItem(i));
		}
		for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
			out.add(player.getInventory().getItem(i));
		}
		return out;
	}

	/**
	 * How something would be made now (both sides).
	 *
	 * @param recipe what
	 * @param runs   how many times
	 * @return the plan
	 */
	public BenchPlanner.Plan plan(BenchRecipe.Entry recipe, int runs) {
		return BenchPlanner.plan(recipes, view.upgrades()::contains, have(), recipe, runs);
	}

	@Override
	public boolean clickMenuButton(Player who, int button) {
		if (bench == null || !stillValid(who) || bench.getLevel() == null || who.isSpectator()) {
			return false;
		}
		if (button >= ORDER) {
			int recipe = (button - ORDER) / STEP;
			return recipe < recipes.size() && bench.order(who, recipes.get(recipe).id(), (button - ORDER) % STEP);
		}
		if (button >= REPEAT) {
			int recipe = button - REPEAT;
			if (recipe >= recipes.size() || !bench.has(WorkbenchBlockEntity.MOTOR)) {
				return false;
			}
			String id = recipes.get(recipe).id().toString();
			bench.repeat(bench.repeats().equals(id) ? "" : id);
			return true;
		}
		if (button >= MOUNT) {
			var optional = bench.plan().steps().stream().filter(s -> s.optional()).toList();
			if (button - MOUNT >= optional.size() || !bench.mount(who, optional.get(button - MOUNT).id())) {
				return false;
			}
			if (who instanceof ServerPlayer server) {
				server.closeContainer(); // it is to be fastened now
			}
			return true;
		}
		switch (button) {
			case TOGGLE -> bench.setEnabled(!bench.isEnabled());
			case CANCEL -> bench.cancel(who);
			default -> {
				return false;
			}
		}
		bench.getLevel().playSound(null, bench.getBlockPos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3f, 0.7f);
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
		if (!(index < SLOTS ? moveItemStackTo(stack, SLOTS, slots.size(), true) : moveItemStackTo(stack, 0, view.upgrades().contains(WorkbenchBlockEntity.DRAWERS)
				? WorkbenchBlockEntity.ALL_STOCK : WorkbenchBlockEntity.STOCK, false))) {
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
