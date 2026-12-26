package dev.nextech.mod.api.machine;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.energy.EnergyConsumer;
import dev.nextech.api.energy.EnergyProducer;
import dev.nextech.api.machine.Machine;
import dev.nextech.api.machine.RedstoneMode;
import dev.nextech.mod.content.energy.ComparatorOutput;
import dev.nextech.mod.content.kit.Assembly;
import dev.nextech.mod.content.kit.KitContent;
import dev.nextech.mod.content.kit.MachineKitMenu;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorageUtil;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.base.CombinedStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.IntStream;

/**
 * What a machine does. Extend it, give it tanks and slots in the constructor, and answer the few questions below; building,
 * saving, the screen, redstone, the laptop, pipes, hoppers and cables are taken care of.
 *
 * <ul>
 * <li>A machine that makes energy answers {@link #maxOutput()} and {@link #output()}, and uses up its fuel in {@link #delivered}.
 *     Its device type has the capability {@code ENERGY_PRODUCER}.</li>
 * <li>A machine that needs energy answers {@link #maxInput()} and {@link #input()}, and does its work in {@link #powered}.
 *     Its device type has {@code ENERGY_CONSUMER}.</li>
 * <li>Anything else happens in {@link #work()}, once a tick.</li>
 * </ul>
 *
 * <p>None of them is asked while the machine is unfinished; while it is switched off, only {@link #work()} is not called
 * and energy neither made nor taken. Everything here runs on the server thread unless it says otherwise.
 */
public abstract class MachineKitBlockEntity extends DeviceHostBlockEntity implements WorldlyContainer, Machine, ExtendedScreenHandlerFactory<MachineKitMenu.Opening> {
	private static final Codec<List<Fitted>> PARTS = Fitted.CODEC.listOf();
	/** Fewest ticks between two messages to the players about how fast it runs. */
	private static final int TELL_TICKS = 10;
	/** It counts as running this long after it last worked, so that a trickle of energy does not make it stutter. */
	private static final int AFTERGLOW = 20;
	private static final int[] NONE = {};
	private static final Codec<List<Panel>> PANELS = Panel.CODEC.listOf();
	private static final int MAX_TANKS = 16;
	private static final int MAX_SLOTS = 54;
	/** How long a part takes to its place. */
	@ApiStatus.Internal
	public static final int SLIDE_TICKS = 14;

	/**
	 * A panel on the outside of a machine.
	 *
	 * @param cell the cell it covers, see {@link MachineSize}
	 * @param side the side of the cell, as if the machine's front faced north
	 * @param item the panel, an item of the class {@link MachinePanelItem}
	 */
	public record Panel(BlockPos cell, Direction side, ItemStack item) {
		static final Codec<Panel> CODEC = RecordCodecBuilder.create(i -> i.group(
				BlockPos.CODEC.fieldOf("cell").forGetter(Panel::cell),
				Direction.CODEC.fieldOf("side").forGetter(Panel::side),
				ItemStack.CODEC.fieldOf("item").forGetter(Panel::item)
		).apply(i, Panel::new));

		private boolean at(BlockPos where, Direction which) {
			return cell.equals(where) && side == which;
		}
	}

	private record Fitted(String step, ItemStack item) {
		static final Codec<Fitted> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.STRING.fieldOf("step").forGetter(Fitted::step),
				ItemStack.CODEC.fieldOf("item").forGetter(Fitted::item)
		).apply(i, Fitted::new));
	}

	/**
	 * A slot of the machine.
	 *
	 * @param x     its place on the screen
	 * @param y     its place on the screen
	 * @param items what belongs in it
	 * @param in    whether players and hoppers put items in
	 * @param out   whether hoppers take items out (players always may)
	 */
	private record SlotPlan(int x, int y, Predicate<ItemStack> items, boolean in, boolean out) {
	}

	private final MachineKit<?> kit;
	private final List<MachineTank> tanks = new ArrayList<>();
	private final List<SlotPlan> slots = new ArrayList<>();
	private NonNullList<ItemStack> items = NonNullList.create();
	private int[] slotNumbers = NONE;
	private @Nullable Storage<FluidVariant> allTanks;

	private final Map<String, ItemStack> parts = new LinkedHashMap<>();
	private @Nullable BuildPlan plan;
	private Map<String, BuildPlan.Part> fitted = Map.of();
	/** Stats asked for since the parts changed: machines ask several times a tick. */
	private final Map<String, Integer> weakest = new java.util.HashMap<>(4);
	private final Map<String, Integer> total = new java.util.HashMap<>(4);
	private boolean finished;
	/** The step whose part is in but does not hold yet, or "". */
	private String loose = "";
	private List<Panel> panels = List.of();
	private boolean keepNothing;
	/** What {@link #push} found, by place. */
	private final Map<BlockPos, net.fabricmc.fabric.api.lookup.v1.block.BlockApiCache<Storage<FluidVariant>, @Nullable Direction>> beside = new java.util.HashMap<>(4);

	private boolean enabled = true;
	private RedstoneMode redstone = RedstoneMode.IGNORE;
	private boolean powered;
	private long energy;
	private long energyNow;
	private long workedAt = Long.MIN_VALUE / 2;
	private int told;
	private long toldAt = Long.MIN_VALUE / 2;
	private final ComparatorOutput comparators = new ComparatorOutput();

	private int shownSpeed;
	private boolean known;
	private final Map<String, Long> arriving = new LinkedHashMap<>();
	private final java.util.Set<String> settled = new java.util.HashSet<>();
	private volatile Look look = new Look(MachineSize.ONE, Direction.NORTH, List.of(), List.of());
	/** What the renderer remembers of this machine from one picture to the next (client). */
	@ApiStatus.Internal
	public @Nullable Object drawn;

	/**
	 * What stands still of a machine, for the block model; read by the threads that build chunks.
	 *
	 * @param size   the machine's size
	 * @param facing where its front faces
	 * @param models the models
	 * @param panels what covers it
	 */
	@ApiStatus.Internal
	public record Look(MachineSize size, Direction facing, List<BuildPlan.Model> models, List<Panel> panels) {
	}

	/**
	 * Made by Minecraft; pass both on from your own constructor.
	 *
	 * @param pos   where
	 * @param state the control block's state
	 */
	protected MachineKitBlockEntity(BlockPos pos, BlockState state) {
		super(((MachineKitBlock) state.getBlock()).kit().blockEntityType(), pos, state);
		this.kit = ((MachineKitBlock) state.getBlock()).kit();
	}

	// ------------------------------------------------------------------ what it has: call these in your constructor

	/**
	 * Gives the machine a tank. The screen shows up to three.
	 *
	 * @param id       its permanent name; the content is saved with it
	 * @param capacity how much fits, millibuckets
	 * @param fluids   what may be put in
	 * @param flow     whether pipes and buckets fill it, empty it, or both
	 * @return the tank
	 */
	protected final MachineTank addTank(String id, int capacity, Predicate<FluidVariant> fluids, MachineTank.Flow flow) {
		if (capacity < 1 || tanks.size() >= MAX_TANKS || tanks.stream().anyMatch(t -> t.id().equals(id))) {
			throw new IllegalArgumentException("tank " + id + ": its name is taken, nothing fits in it, or there are " + MAX_TANKS + " already");
		}
		MachineTank tank = new MachineTank(this, id, capacity, fluids, flow);
		tanks.add(tank);
		allTanks = new CombinedStorage<>(tanks.stream().map(MachineTank::outside).toList());
		return tank;
	}

	/**
	 * Gives the machine an item slot. Slots are numbered from 0 in the order they are added; never change that order.
	 *
	 * @param x     its place on the screen: 14 to 150
	 * @param y     its place on the screen: 21 to 45
	 * @param items what may be put in
	 * @param in    whether players and hoppers may put items in
	 * @param out   whether hoppers may take items out; players always may
	 * @return the slot's number
	 */
	protected final int addSlot(int x, int y, Predicate<ItemStack> items, boolean in, boolean out) {
		if (slots.size() >= MAX_SLOTS) {
			throw new IllegalStateException("a machine has at most " + MAX_SLOTS + " slots");
		}
		slots.add(new SlotPlan(x, y, items, in, out));
		this.items = NonNullList.withSize(slots.size(), ItemStack.EMPTY);
		slotNumbers = IntStream.range(0, slots.size()).toArray();
		return slots.size() - 1;
	}

	// ------------------------------------------------------------------ what it does: override what you need

	/** @return the most energy it makes, FE/t; asked every tick, so it may follow the parts */
	protected long maxOutput() {
		return 0;
	}

	/** @return how much it could make now, FE; 0 without fuel */
	protected long output() {
		return 0;
	}

	/**
	 * The grid took energy: use up the fuel for it. Not called when it took none.
	 *
	 * @param fe how much, at most what {@link #output()} said
	 */
	protected void delivered(long fe) {
	}

	/** @return the most energy it takes, FE/t */
	protected long maxInput() {
		return 0;
	}

	/** @return how much it can use now, FE; 0 when there is nothing to do */
	protected long input() {
		return 0;
	}

	/**
	 * The grid gave energy: do that much work. Not called when it gave none.
	 *
	 * @param fe how much, at most what {@link #input()} said; less when power is short
	 */
	protected void powered(long fe) {
	}

	/** Once a tick while the machine is finished and on. */
	protected void work() {
	}

	/**
	 * How fast the machine runs, for players to see and hear: things turn, smoke rises. By default 100 while it gives or gets
	 * energy, slower when it gets less than it asked for.
	 *
	 * @return 0 (stands still) to 100
	 */
	protected int speed() {
		if (level == null || level.getGameTime() - workedAt > AFTERGLOW) {
			return 0;
		}
		long most = Math.max(maxOutput(), maxInput());
		return most <= 0 ? 100 : Math.clamp(energy * 100 / most, 10, 100);
	}

	/** @return how far the work in hand is, 0 to 1; negative for a machine that has no such thing (no bar is shown) */
	protected float progress() {
		return -1;
	}

	/** @return what it is up to, a few words for the screen and the laptop, while it is finished and on */
	protected String activity() {
		return running() ? "Running" : "Waiting";
	}

	/** @return a comparator's reading at the control block, 0 to 15; by default how full its first tank is */
	protected int signal() {
		if (tanks.isEmpty()) {
			return 0;
		}
		MachineTank tank = tanks.getFirst();
		return dev.nextech.mod.content.energy.EnergyDeviceBlock.comparatorSignal(tank.amount(), tank.capacity());
	}

	/** Its parts changed, or it was loaded: a good time to work out what depends on them. Called on both sides. */
	protected void partsChanged() {
	}

	/**
	 * What pipes and other mods reach at a side of one of its cells. By default all tanks, everywhere.
	 *
	 * @param cell the cell, see {@link MachineSize}
	 * @param side the side of that cell, in the world; {@code null} if unknown
	 * @return the storage, or {@code null} for none
	 */
	protected @Nullable Storage<FluidVariant> fluids(BlockPos cell, @Nullable Direction side) {
		return allTanks;
	}

	/**
	 * Presses fluid out of a tank into what is beside the machine: a pipe, also a hidden one, a tank, another machine. Without this,
	 * a pump has to take it out. Call it from {@link #work()}; it is cheap enough for every tick.
	 *
	 * @param tank from which tank
	 * @param cell at which cell, see {@link MachineSize}
	 * @param side at which side of it, for a machine that faces north
	 * @param most how much at most, droplets
	 * @return how much went out, droplets
	 */
	protected final long push(MachineTank tank, BlockPos cell, Direction side, long most) {
		if (tank.amount() <= 0 || !(level instanceof net.minecraft.server.level.ServerLevel server)) {
			return 0;
		}
		BlockPos away = MachineSize.place(BlockPos.ZERO, facing(), new BlockPos(side.getUnitVec3i()));
		Direction out = Direction.getApproximateNearest(away.getX(), away.getY(), away.getZ());
		BlockPos to = MachineSize.place(worldPosition, facing(), cell).relative(out);
		if (!server.isLoaded(to)) {
			return 0;
		}
		Storage<FluidVariant> there = beside.computeIfAbsent(to, p -> net.fabricmc.fabric.api.lookup.v1.block.BlockApiCache.create(FluidStorage.SIDED, server, p)).find(out.getOpposite());
		return there == null || !there.supportsInsertion() ? 0 : dev.nextech.mod.fluid.FluidWorld.move(tank.inside(), there, tank.fluid(), most);
	}

	// ------------------------------------------------------------------ what you may ask

	/** @return the kind of machine */
	public final MachineKit<?> kit() {
		return kit;
	}

	/** @return where its front faces */
	public final Direction facing() {
		return getBlockState().getValue(MachineKitBlock.FACING);
	}

	/** @return its tanks */
	public final List<MachineTank> tanks() {
		return List.copyOf(tanks);
	}

	/** @return whether all parts are in and hold */
	public final boolean finished() {
		plan();
		return finished;
	}

	/** @return whether it runs, as players see it (both sides) */
	public final boolean running() {
		return shownSpeed() > 0;
	}

	/** @return how fast it runs as players see it, 0 to 100 (both sides) */
	public final int shownSpeed() {
		return level != null && level.isClientSide() ? shownSpeed : told;
	}

	/**
	 * A part that is in.
	 *
	 * @param step the step's id
	 * @return the part
	 */
	public final Optional<BuildPlan.Part> part(String step) {
		plan();
		return Optional.ofNullable(fitted.get(step));
	}

	/**
	 * The smallest value of a stat among the parts that have it: what the weakest part allows.
	 *
	 * @param stat its name
	 * @return the value, 0 if no part has it
	 */
	public final int weakest(String stat) {
		plan();
		return weakest.computeIfAbsent(stat, name -> fitted.values().stream().map(p -> p.stats().get(name)).filter(Objects::nonNull).mapToInt(Integer::intValue).min().orElse(0));
	}

	/**
	 * The sum of a stat over all parts.
	 *
	 * @param stat its name
	 * @return the sum
	 */
	public final int total(String stat) {
		plan();
		return total.computeIfAbsent(stat, name -> fitted.values().stream().mapToInt(p -> p.stats().getOrDefault(name, 0)).sum());
	}

	/** @return how it is built */
	public final BuildPlan plan() {
		if (plan == null) {
			if (level == null) {
				return BuildPlan.NONE;
			}
			plan = level.registryAccess().lookup(BuildPlan.KEY).map(r -> r.getValue(kit.id())).orElse(BuildPlan.NONE);
			resolve();
		}
		return plan;
	}

	/** @return the step whose part a player has put in but not fastened yet, if any (both sides) */
	public final Optional<BuildPlan.Step> loose() {
		return loose.isEmpty() ? Optional.empty() : plan().steps().stream().filter(s -> s.id().equals(loose) && fitted.containsKey(loose)).findFirst();
	}

	/** @return the panels that cover it (both sides) */
	public final List<Panel> panels() {
		return panels;
	}

	/** @return the first step without a part, if any */
	public final Optional<BuildPlan.Step> nextStep() {
		return plan().steps().stream().filter(s -> !fitted.containsKey(s.id())).findFirst();
	}

	/** Works out what the parts are, after they or the plan changed. */
	private void resolve() {
		Map<String, BuildPlan.Part> now = new LinkedHashMap<>();
		for (BuildPlan.Step step : plan.steps()) {
			step.part(parts.getOrDefault(step.id(), ItemStack.EMPTY)).ifPresent(p -> now.put(step.id(), p));
		}
		fitted = Map.copyOf(now);
		weakest.clear();
		total.clear();
		finished = now.size() == plan.steps().size() && !now.containsKey(loose);
		relook();
		partsChanged();
	}

	// ------------------------------------------------------------------ building

	/**
	 * Fits a part, or swaps it for the one that is in its place. It holds at once; only what players put in by hand has to be fastened.
	 *
	 * @param stack the item; one is taken from it if it fits
	 * @return the part that was there before, empty for a new one; or {@code null} if it does not fit now
	 */
	public final @Nullable ItemStack fit(ItemStack stack) {
		return put(stack, false);
	}

	private @Nullable ItemStack put(ItemStack stack, boolean byHand) {
		BuildPlan.Step step = loose().isPresent() ? null : place(stack);
		if (step == null || level == null || level.isClientSide()) {
			return null;
		}
		loose = byHand && step.fasten() != Fastening.NONE ? step.id() : "";
		ItemStack before = parts.getOrDefault(step.id(), ItemStack.EMPTY);
		parts.put(step.id(), stack.split(1));
		boolean was = finished;
		resolve();
		changedParts();
		Vec3 middle = middle();
		level.playSound(null, middle.x, middle.y, middle.z, step.sound(), SoundSource.BLOCKS, 0.8f, 0.9f + 0.2f * level.random.nextFloat());
		if (finished && !was) {
			cheer();
		}
		return before;
	}

	private void cheer() {
		Vec3 middle = middle();
		if (level != null) {
			level.playSound(null, middle.x, middle.y, middle.z, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.5f, 1.5f);
		}
	}

	/** A player stops before the loose part holds. */
	@ApiStatus.Internal
	public final void leftLoose(Player player) {
		if (loose().isPresent()) {
			tell(player, unfinished());
		}
	}

	/** A player has fastened the loose part. */
	@ApiStatus.Internal
	public final void fastened(Player player) {
		BuildPlan.Step step = loose().orElse(null);
		if (step == null || level == null || level.isClientSide()) {
			return;
		}
		loose = "";
		resolve();
		changedParts();
		Vec3 middle = middle();
		level.playSound(null, middle.x, middle.y, middle.z, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.6f, 1.3f);
		if (finished) {
			cheer();
		}
		tell(player, finished ? Component.empty().append(getBlockState().getBlock().getName()).append(" is finished") : unfinished());
	}

	/** The step an item can go to now: the next open one, or one whose part it replaces. */
	private BuildPlan.@Nullable Step place(ItemStack stack) {
		BuildPlan.Step next = nextStep().orElse(null);
		if (next != null && next.part(stack).isPresent()) {
			return next;
		}
		for (BuildPlan.Step step : plan().steps()) {
			BuildPlan.Part part = step.part(stack).orElse(null);
			if (part != null && fitted.containsKey(step.id()) && fitted.get(step.id()) != part) {
				return step;
			}
		}
		return null;
	}

	/**
	 * Takes the last part out again.
	 *
	 * @return the part, empty if none is in
	 */
	public final ItemStack takeLast() {
		plan();
		String last = loose().isPresent() ? loose : plan().steps().reversed().stream().map(BuildPlan.Step::id).filter(parts::containsKey).findFirst().orElse(null);
		if (last == null || level == null || level.isClientSide()) {
			return ItemStack.EMPTY;
		}
		ItemStack out = parts.remove(last);
		loose = "";
		resolve();
		changedParts();
		return out;
	}

	private void changedParts() {
		setChanged();
		tellSpeed();
		syncToClients();
	}

	/** A player uses the machine with something in hand. */
	@ApiStatus.Internal
	public final InteractionResult useItem(ItemStack stack, Player player, InteractionHand hand, BlockHitResult hit) {
		if (level == null || stack.isEmpty()) {
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}
		BuildPlan.Step known = plan().steps().stream().filter(s -> s.part(stack).isPresent()).findFirst().orElse(null);
		if (known != null) {
			if (level.isClientSide()) {
				return InteractionResult.SUCCESS;
			}
			usePart(stack, player, hit.getLocation());
			return InteractionResult.SUCCESS_SERVER;
		}
		if (stack.getItem() instanceof MachinePanelItem && kit.framed()) {
			if (level.isClientSide()) {
				return InteractionResult.SUCCESS;
			}
			usePanel(stack, player, hit);
			return InteractionResult.SUCCESS_SERVER;
		}
		if (!tanks.isEmpty() && ContainerItemContext.withConstant(stack).find(FluidStorage.ITEM) != null) {
			if (level.isClientSide()) {
				return InteractionResult.SUCCESS;
			}
			Storage<FluidVariant> storage = finished() ? fluids(BlockPos.ZERO, null) : null;
			if (storage == null) {
				tell(player, unfinished());
			} else {
				FluidStorageUtil.interactWithFluidStorage(storage, player, hand);
			}
			return InteractionResult.SUCCESS_SERVER; // also when nothing fits: the bucket is not poured out beside it
		}
		return stack.getItem() instanceof BlockItem ? InteractionResult.PASS : InteractionResult.TRY_WITH_EMPTY_HAND; // blocks go beside it without sneaking
	}

	private void usePart(ItemStack stack, Player player, Vec3 at) {
		if (!player.getAbilities().mayBuild) {
			return;
		}
		BuildPlan.Step still = loose().orElse(null);
		if (still != null) { // first things first
			Assembly.begin(player, this, at, still.fasten());
			return;
		}
		Component name = stack.getHoverName();
		ItemStack before = put(player.isCreative() ? stack.copyWithCount(1) : stack, Assembly.byHand(player));
		if (before != null) {
			Assembly.begin(player, this, at, loose().map(BuildPlan.Step::fasten).orElse(Fastening.NONE));
		}
		if (before == null) {
			BuildPlan.Step next = nextStep().orElse(null);
			boolean there = plan().steps().stream().anyMatch(s -> fitted.containsKey(s.id()) && s.part(stack).orElse(null) == fitted.get(s.id()));
			tell(player, there || next == null ? Component.empty().append(name).append(" is already in") : unfinished());
			return;
		}
		if (loose().isEmpty() || !Assembly.byHand(player)) { // else the board says enough
			tell(player, !before.isEmpty() ? Component.empty().append(before.getHoverName()).append(" swapped for ").append(name)
					: finished ? Component.empty().append(getBlockState().getBlock().getName()).append(" is finished") : unfinished());
		}
		if (!before.isEmpty() && !player.isCreative()) {
			player.getInventory().placeItemBackInInventory(before);
		}
	}

	/** What to say of a machine that lacks parts. */
	private Component unfinished() {
		if (loose().isPresent()) {
			return Component.empty().append(parts.get(loose).getHoverName()).append(" is loose: use the machine with an empty hand to fasten it");
		}
		BuildPlan.Step next = nextStep().orElse(null);
		return next == null ? Component.empty() : Component.literal("Next: ").append(next.parts().getFirst().item().getName(new ItemStack(next.parts().getFirst().item())))
				.append(" (" + (fitted.size() + 1) + " of " + plan().steps().size() + ")");
	}

	/** A player uses the machine with an empty hand. */
	@ApiStatus.Internal
	public final InteractionResult useHand(Player player, BlockHitResult hit) {
		if (level == null || level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (!player.isShiftKeyDown()) {
			if (loose().isPresent() && player.getAbilities().mayBuild) {
				if (Assembly.byHand(player)) {
					Assembly.begin(player, this, hit.getLocation(), loose().get().fasten());
				} else {
					fastened(player);
				}
			} else if (finished()) {
				player.openMenu(this);
			} else {
				tell(player, unfinished());
			}
		} else if (panelAt(hit) != null && player.getAbilities().mayBuild) {
			ItemStack off = setPanel(cellAt(hit), sideAt(hit), ItemStack.EMPTY);
			if (!player.isCreative()) {
				player.getInventory().placeItemBackInInventory(off);
			}
			level.playSound(null, worldPosition, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7f, 0.8f);
		} else if (finished()) {
			setRedstone(RedstoneMode.values()[(redstone.ordinal() + 1) % RedstoneMode.values().length]);
			level.playSound(null, worldPosition, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3f, 0.7f);
			tell(player, getBlockState().getBlock().getName().append(": redstone " + dev.nextech.mod.content.energy.RedstoneControl.values()[redstone.ordinal()].label()));
		} else if (player.getAbilities().mayBuild) {
			ItemStack out = takeLast();
			if (!out.isEmpty()) {
				if (!player.isCreative()) {
					player.getInventory().placeItemBackInInventory(out);
				}
				level.playSound(null, worldPosition, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7f, 0.8f);
			}
			if (kit.framed() && parts.isEmpty()) {
				dev.nextech.mod.content.kit.FrameSite.takeDown(level, this);
			} else {
				tell(player, unfinished());
			}
		}
		return InteractionResult.SUCCESS_SERVER;
	}

	// ------------------------------------------------------------------ panels

	/**
	 * Which cell a player aims at.
	 *
	 * @param hit where the machine is hit
	 * @return the cell
	 */
	public final BlockPos cellAt(BlockHitResult hit) {
		Vec3 at = hit.getLocation().subtract(Vec3.atLowerCornerOf(worldPosition)).subtract(Vec3.atLowerCornerOf(hit.getDirection().getUnitVec3i()).scale(0.01)).subtract(0.5, 0, 0.5);
		double x = switch (facing()) {
			case EAST -> at.z;
			case SOUTH -> -at.x;
			case WEST -> -at.z;
			default -> at.x;
		};
		double z = switch (facing()) {
			case EAST -> -at.x;
			case SOUTH -> -at.z;
			case WEST -> at.x;
			default -> at.z;
		};
		MachineSize size = kit.size();
		return new BlockPos(Math.clamp((int) Math.floor(x + 0.5), 0, size.width() - 1), Math.clamp((int) Math.floor(at.y), 0, size.height() - 1), Math.clamp((int) Math.floor(z + 0.5), 0, size.depth() - 1));
	}

	/**
	 * Which side of the machine a player aims at.
	 *
	 * @param hit where the machine is hit
	 * @return the side, as if the front faced north
	 */
	public final Direction sideAt(BlockHitResult hit) {
		Direction side = hit.getDirection();
		return side.getAxis() == Direction.Axis.Y ? side : Direction.from2DDataValue(Math.floorMod(side.get2DDataValue() - facing().get2DDataValue() + Direction.NORTH.get2DDataValue(), 4));
	}

	/**
	 * The panel a player aims at.
	 *
	 * @param hit where the machine is hit
	 * @return the panel, or {@code null}
	 */
	public final @Nullable Panel panelAt(BlockHitResult hit) {
		BlockPos cell = cellAt(hit);
		Direction side = sideAt(hit);
		return panels.stream().filter(p -> p.at(cell, side)).findFirst().orElse(null);
	}

	/**
	 * Covers one block from one side, or uncovers it.
	 *
	 * @param cell the cell
	 * @param side its side, as if the front faced north: an outer one, not the lower
	 * @param item the panel, one of it is used; empty to take the one that is there off
	 * @return the panel that was there before, empty for none
	 */
	public final ItemStack setPanel(BlockPos cell, Direction side, ItemStack item) {
		if (!item.isEmpty() && (!(item.getItem() instanceof MachinePanelItem) || side == Direction.DOWN || kit.size().contains(cell.relative(side)) || !kit.size().contains(cell))) {
			throw new IllegalArgumentException(item + " cannot cover the side " + side + " of " + cell.toShortString());
		}
		List<Panel> now = new ArrayList<>(panels);
		Panel before = now.stream().filter(p -> p.at(cell, side)).findFirst().orElse(null);
		now.remove(before);
		if (!item.isEmpty()) {
			now.add(new Panel(cell, side, item.split(1)));
		}
		panels = List.copyOf(now);
		setChanged();
		syncToClients();
		return before == null ? ItemStack.EMPTY : before.item();
	}

	private void usePanel(ItemStack stack, Player player, BlockHitResult hit) {
		if (!player.getAbilities().mayBuild || level == null) {
			return;
		}
		if (!finished()) {
			tell(player, loose().isPresent() ? unfinished() : Component.literal("Panels come last. ").append(unfinished()));
			return;
		}
		Panel there = panelAt(hit);
		if (sideAt(hit) == Direction.DOWN || there != null && there.item().is(stack.getItem())) {
			return;
		}
		ItemStack before = setPanel(cellAt(hit), sideAt(hit), player.isCreative() ? stack.copyWithCount(1) : stack);
		if (!before.isEmpty() && !player.isCreative()) {
			player.getInventory().placeItemBackInInventory(before);
		}
		Vec3 at = hit.getLocation();
		level.playSound(null, at.x, at.y, at.z, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.5f, 0.9f);
		Assembly.begin(player, this, at, Fastening.NONE);
	}

	private static void tell(Player player, Component text) {
		player.displayClientMessage(text, true);
	}

	/** Its parts and items are not dropped: a player in creative mode breaks it. */
	@ApiStatus.Internal
	public final void keepNothing() {
		keepNothing = true;
	}

	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		super.preRemoveSideEffects(pos, state);
		if (level != null && !level.isClientSide() && !keepNothing) {
			Containers.dropContents(level, pos, this);
			parts.values().forEach(p -> Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), p));
			panels.forEach(p -> Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), p.item().copy()));
		}
		items.clear();
		parts.clear();
		panels = List.of();
	}

	private Vec3 middle() {
		MachineSize size = kit.size();
		BlockPos far = MachineSize.place(worldPosition, facing(), new BlockPos(size.width() - 1, size.height() - 1, size.depth() - 1));
		return Vec3.atCenterOf(worldPosition).add(Vec3.atCenterOf(far)).scale(0.5);
	}

	// ------------------------------------------------------------------ running

	/** A tick on the server, before the grid's. */
	@ApiStatus.Internal
	public final void serverTick() {
		if (plan == null) {
			plan();
		}
		energy = energyNow; // what the grid moved since the last tick
		energyNow = 0;
		if (finished && enabled) {
			work();
		}
		int now = finished && enabled ? Math.clamp(speed(), 0, 100) : 0;
		now = now == 0 ? 0 : Math.max(1, Math.ceilDiv(now, 20)) * 20; // a fifth is as fine as anybody sees
		if (now != told && level != null && (now == 0 != (told == 0) || level.getGameTime() - toldAt >= TELL_TICKS)) {
			told = now;
			toldAt = level.getGameTime();
			syncToClients();
		}
		comparators.update(this, Math.clamp(signal(), 0, 15));
	}

	private void tellSpeed() {
		if (!finished || !enabled) {
			told = 0;
		}
	}

	private boolean works() {
		return enabled && finished && !isRemoved();
	}

	/** Which capabilities it has follows from its device type; override it, and call this, to add {@code FEATURES}. */
	@Override
	protected void buildCapabilities(CapabilityContainer.Builder builder) {
		builder.add(NexTechCapabilities.MACHINE, this);
		if (deviceType().declares(NexTechCapabilities.ENERGY_PRODUCER)) {
			builder.add(NexTechCapabilities.ENERGY_PRODUCER, new EnergyProducer() {
				@Override
				public long maxProduction() {
					return finished ? maxOutput() : 0;
				}

				@Override
				public long offer() {
					return works() ? Math.clamp(output(), 0, maxOutput()) : 0;
				}

				@Override
				public void onProduced(long accepted) {
					moved(accepted);
					if (accepted > 0) {
						delivered(accepted);
					}
				}
			});
		}
		if (deviceType().declares(NexTechCapabilities.ENERGY_CONSUMER)) {
			builder.add(NexTechCapabilities.ENERGY_CONSUMER, new EnergyConsumer() {
				@Override
				public long maxConsumption() {
					return finished ? maxInput() : 0;
				}

				@Override
				public long request() {
					return works() ? Math.clamp(input(), 0, maxInput()) : 0;
				}

				@Override
				public void onReceived(long received, long requested) {
					moved(received);
					if (received > 0) {
						powered(received);
					}
				}
			});
		}
	}

	private void moved(long fe) {
		if (fe > 0 && level != null) {
			energyNow += fe;
			workedAt = level.getGameTime();
		}
	}

	@Override
	public final DeviceType deviceType() {
		return kit.deviceType();
	}

	/** @return the energy it made or got in the last tick, FE */
	public final long energy() {
		return energy;
	}

	/** @return its screen's content now */
	@ApiStatus.Internal
	public final MachineKitMenu.View view() {
		return new MachineKitMenu.View(status(), running(), enabled, redstone.ordinal(), powered, energy, Math.max(maxOutput(), maxInput()), Math.min(progress(), 1),
				tanks.stream().map(t -> new MachineKitMenu.Tank(t.fluid(), t.amount(), t.capacity())).toList(),
				plan().steps().stream().map(s -> parts.getOrDefault(s.id(), ItemStack.EMPTY).copy()).filter(i -> !i.isEmpty()).toList());
	}

	// ------------------------------------------------------------------ switch and redstone

	@Override
	public final boolean isEnabled() {
		return enabled;
	}

	@Override
	public final boolean setEnabled(boolean on) {
		if (enabled == on) {
			return false;
		}
		enabled = on;
		setChanged();
		return true;
	}

	@Override
	public final RedstoneMode redstone() {
		return redstone;
	}

	@Override
	public final boolean setRedstone(RedstoneMode mode) {
		if (redstone == mode || level == null) {
			return false;
		}
		redstone = mode;
		powered = hasSignal();
		if (mode != RedstoneMode.IGNORE) {
			setEnabled(wanted());
		}
		setChanged();
		return true;
	}

	private boolean wanted() {
		return dev.nextech.mod.content.energy.RedstoneControl.values()[redstone.ordinal()].wants(powered);
	}

	/** A signal at any of its blocks counts. */
	private boolean hasSignal() {
		for (BlockPos cell : kit.size().cells()) {
			BlockPos pos = MachineSize.place(worldPosition, facing(), cell);
			if (level != null && level.isLoaded(pos) && level.hasNeighborSignal(pos)) {
				return true;
			}
		}
		return false;
	}

	/** Something beside it changed. */
	@ApiStatus.Internal
	public final void followRedstone() {
		if (redstone == RedstoneMode.IGNORE) {
			return;
		}
		boolean now = hasSignal();
		if (now != powered) {
			powered = now;
			setEnabled(wanted());
			setChanged();
		}
	}

	@Override
	public final String status() {
		return loose().isPresent() ? "A part is loose" : !finished() ? "Not finished: " + fitted.size() + " of " + plan().steps().size() + " parts" : !enabled ? "Switched off" : activity();
	}

	// ------------------------------------------------------------------ pipes

	/** What is reached at a side of a cell. */
	@ApiStatus.Internal
	public final @Nullable Storage<FluidVariant> pipes(BlockPos cell, @Nullable Direction side) {
		return tanks.isEmpty() ? null : fluids(cell, side);
	}

	// ------------------------------------------------------------------ saving

	/** Marks the chunk for saving, without vanilla's comparator update (it can load the chunk next door). */
	@Override
	public void setChanged() {
		if (level != null) {
			level.blockEntityChanged(worldPosition);
		}
	}

	private List<Fitted> fittedList() {
		return parts.entrySet().stream().map(e -> new Fitted(e.getKey(), e.getValue())).toList();
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.store("parts", PARTS, fittedList());
		output.putString("loose", loose);
		output.store("panels", PANELS, panels);
		output.putBoolean("enabled", enabled);
		output.putInt("redstone", redstone.ordinal());
		output.putBoolean("powered", powered);
		ContainerHelper.saveAllItems(output, items);
		for (MachineTank tank : tanks) {
			tank.save(output.child("tank_" + tank.id()));
		}
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		Map<String, ItemStack> before = Map.copyOf(parts);
		parts.clear();
		input.read("parts", PARTS).ifPresent(list -> list.forEach(f -> parts.put(f.step(), f.item())));
		loose = input.getStringOr("loose", "");
		List<Panel> covered = panels;
		panels = List.copyOf(input.read("panels", PANELS).orElse(List.of()));
		if (level != null && level.isClientSide()) {
			shownSpeed = input.getIntOr("speed", 0);
			enabled = input.getBooleanOr("enabled", true);
			seen(before);
			if (!same(covered, panels)) {
				relook();
			}
			return;
		}
		enabled = input.getBooleanOr("enabled", true);
		redstone = RedstoneMode.values()[Math.floorMod(input.getIntOr("redstone", 0), RedstoneMode.values().length)];
		powered = input.getBooleanOr("powered", false);
		items.clear();
		ContainerHelper.loadAllItems(input, items);
		for (MachineTank tank : tanks) {
			tank.load(input.childOrEmpty("tank_" + tank.id()));
		}
		plan = null; // looked up again when it is needed: the level may not be known yet
	}

	@Override
	public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
		CompoundTag tag = super.getUpdateTag(registries);
		TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries);
		out.store("parts", PARTS, fittedList());
		out.putString("loose", loose);
		out.store("panels", PANELS, panels);
		out.putInt("speed", told);
		out.putBoolean("enabled", enabled);
		return tag.merge(out.buildResult());
	}

	// ------------------------------------------------------------------ what players see (client)

	private static boolean same(List<Panel> a, List<Panel> b) {
		return a.size() == b.size() && IntStream.range(0, a.size()).allMatch(i -> a.get(i).at(b.get(i).cell(), b.get(i).side()) && ItemStack.isSameItem(a.get(i).item(), b.get(i).item()));
	}

	/** The server told which parts are in: new ones slide into place. */
	private void seen(Map<String, ItemStack> before) {
		boolean same = known && before.size() == parts.size() && parts.entrySet().stream().allMatch(e -> before.containsKey(e.getKey()) && ItemStack.isSameItem(before.get(e.getKey()), e.getValue()));
		if (same) {
			if (plan != null) {
				finished = fitted.size() == plan.steps().size() && !fitted.containsKey(loose); // fastened, perhaps
			}
			return;
		}
		arriving.keySet().retainAll(parts.keySet());
		if (known && level != null) {
			parts.forEach((step, item) -> {
				if (!before.containsKey(step) || !ItemStack.isSameItem(before.get(step), item)) {
					arriving.put(step, level.getGameTime());
					settled.remove(step);
				}
			});
		}
		known = true;
		plan();
		resolve();
	}

	/** The parts on their way, by step, and since when (client). */
	@ApiStatus.Internal
	public final Map<String, Long> arriving() {
		return arriving;
	}

	/** Parts that have arrived become part of the world; until that is drawn they are still shown as arriving (client). */
	@ApiStatus.Internal
	public final void arrive() {
		if (arriving.isEmpty() || level == null) {
			return;
		}
		long now = level.getGameTime();
		if (arriving.entrySet().stream().anyMatch(e -> now - e.getValue() >= SLIDE_TICKS && settled.add(e.getKey()))) {
			relook();
		}
		arriving.values().removeIf(since -> now - since >= SLIDE_TICKS + 10);
		settled.retainAll(arriving.keySet());
	}

	private void relook() {
		if (level == null || !level.isClientSide() || plan == null) {
			return;
		}
		List<BuildPlan.Model> models = new ArrayList<>(plan.frame());
		for (BuildPlan.Step step : plan.steps()) {
			BuildPlan.Part part = fitted.get(step.id());
			if (part != null && (!arriving.containsKey(step.id()) || settled.contains(step.id()))) {
				models.addAll(part.models());
			}
		}
		look = new Look(kit.size(), facing(), List.copyOf(models), panels);
		KitContent.clientLook.accept(this);
	}

	/** Read by the block model of every cell. */
	@Override
	public Object getRenderData() {
		return look;
	}

	// ------------------------------------------------------------------ screen

	@Override
	public Component getDisplayName() {
		return getBlockState().getBlock().getName();
	}

	@Override
	public MachineKitMenu.Opening getScreenOpeningData(net.minecraft.server.level.ServerPlayer player) {
		return new MachineKitMenu.Opening(slots.stream().map(s -> new MachineKitMenu.Place(s.x(), s.y(), s.in())).toList(), view());
	}

	@Override
	public MachineKitMenu createMenu(int id, net.minecraft.world.entity.player.Inventory inventory, Player player) {
		return new MachineKitMenu(id, inventory, getScreenOpeningData(null), this, this);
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
			setChanged();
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
		setChanged();
	}

	@Override
	public boolean canPlaceItem(int slot, ItemStack stack) {
		SlotPlan plan = slots.get(slot);
		return plan.in() && finished() && plan.items().test(stack);
	}

	@Override
	public int[] getSlotsForFace(Direction side) {
		return slotNumbers;
	}

	@Override
	public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction side) {
		return canPlaceItem(slot, stack);
	}

	@Override
	public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
		return slots.get(slot).out();
	}

	/** Near any of its blocks, not only the control block. */
	@Override
	public boolean stillValid(Player player) {
		Level here = level;
		if (here == null || isRemoved() || player.level() != here) {
			return false;
		}
		return kit.size().cells().stream().anyMatch(c -> player.canInteractWithBlock(MachineSize.place(worldPosition, facing(), c), Container.DEFAULT_DISTANCE_BUFFER));
	}

	@Override
	public void clearContent() {
		items.clear();
		setChanged();
	}
}
