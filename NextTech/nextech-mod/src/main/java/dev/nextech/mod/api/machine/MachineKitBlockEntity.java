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
	private static final Codec<List<Piece>> PIECES = Piece.CODEC.listOf();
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

	/** A piece that is in: as which part of its step, and of what it was made; nothing if it cost nothing. */
	private record Piece(String step, String part, List<ItemStack> used) {
		static final Codec<Piece> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.STRING.fieldOf("step").forGetter(Piece::step),
				Codec.STRING.fieldOf("part").forGetter(Piece::part),
				ItemStack.CODEC.listOf().optionalFieldOf("used", List.of()).forGetter(Piece::used)
		).apply(i, Piece::new));

		private boolean same(@Nullable Piece other) {
			return other != null && part.equals(other.part);
		}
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

	private final Map<String, Piece> pieces = new LinkedHashMap<>();
	/** The client was told only that everything is in; the pieces follow from the plan. */
	private boolean whole;
	private @Nullable BuildPlan plan;
	private Map<String, BuildPlan.Part> fitted = Map.of();
	/** Stats asked for since the parts changed: machines ask several times a tick. */
	private final Map<String, Integer> weakest = new java.util.HashMap<>(4);
	private final Map<String, Integer> total = new java.util.HashMap<>(4);
	private boolean finished;
	/** The step whose piece is in but does not hold yet, or "". */
	private String loose = "";
	/** At which of its spots the work is done, a bit for each. */
	private int worked;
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

	/**
	 * A player uses the finished machine with an empty hand, or with something that means nothing to it. By default its screen opens,
	 * and a sneaking player changes how it follows redstone.
	 *
	 * @param player   who
	 * @param sneaking whether they sneak
	 * @return whether that was all: nothing else happens then
	 */
	protected boolean used(Player player, boolean sneaking) {
		return false;
	}

	/** @return what falls out when it is broken, besides what is in its slots and what it was built of */
	protected List<ItemStack> contents() {
		return List.of();
	}

	/**
	 * How far the moving things of a piece have moved, for a machine whose pieces do not all run at once (client). It is asked for every picture.
	 *
	 * @param step    the id of the piece's step
	 * @param seconds how long the machine has run at full speed
	 * @param partial how much of the present tick has passed, 0 to 1
	 * @return the time to show the piece at, seconds; it rests at whole strokes
	 */
	public double movement(String step, double seconds, float partial) {
		return seconds;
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

	/** @return whether all pieces are in and hold */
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

	/** @return the step whose piece a player has put in but not fastened yet, if any (both sides) */
	public final Optional<BuildPlan.Step> loose() {
		return loose.isEmpty() ? Optional.empty() : plan().steps().stream().filter(s -> s.id().equals(loose) && fitted.containsKey(loose)).findFirst();
	}

	/**
	 * Whether the work at a spot of the loose piece is done (both sides).
	 *
	 * @param spot its number
	 * @return whether it is
	 */
	public final boolean worked(int spot) {
		return (worked & 1 << spot) != 0;
	}

	/** @return the panels that cover it (both sides) */
	public final List<Panel> panels() {
		return panels;
	}

	/** @return the first step whose piece is not in, if any */
	public final Optional<BuildPlan.Step> nextStep() {
		return plan().steps().stream().filter(s -> !s.optional() && !fitted.containsKey(s.id())).findFirst();
	}

	/** Whether everything the machine needs is in, and holds. */
	private boolean whole(BuildPlan of, Map<String, BuildPlan.Part> now) {
		return of.steps().stream().allMatch(s -> s.optional() || now.containsKey(s.id())) && !now.containsKey(loose);
	}

	/** Works out what the parts are, after they or the plan changed. */
	private void resolve() {
		Map<String, BuildPlan.Part> now = new LinkedHashMap<>();
		for (BuildPlan.Step step : plan.steps()) {
			if (whole && !step.optional()) {
				pieces.putIfAbsent(step.id(), new Piece(step.id(), step.parts().getFirst().id(), List.of()));
			}
			Piece piece = pieces.get(step.id());
			if (piece != null) {
				now.put(step.id(), step.part(piece.part()).orElse(step.parts().getFirst()));
			}
		}
		fitted = Map.copyOf(now);
		weakest.clear();
		total.clear();
		finished = whole(plan, fitted);
		relook();
		partsChanged();
	}

	// ------------------------------------------------------------------ building

	/**
	 * Adds the next piece in its simplest version, for nothing. It holds at once; only what players build by hand has to be fastened.
	 *
	 * @return whether there was one
	 */
	public final boolean addNext() {
		BuildPlan.Step next = loose().isPresent() ? null : nextStep().orElse(null);
		return next != null && change(next.id(), next.parts().getFirst().id()) != null;
	}

	/** Adds all pieces that are missing, in their simplest version, for nothing; one that is loose holds. */
	public final void complete() {
		if (level == null || level.isClientSide()) {
			return;
		}
		if (loose().isPresent()) {
			hold(null);
		}
		while (addNext()) {
			plan(); // until nothing is missing
		}
	}

	/**
	 * Adds the next piece, or makes one that is in into another version, for nothing. It holds at once.
	 *
	 * @param step the step's id: the next one, an optional one of a finished machine, or one whose piece is in
	 * @param part which version
	 * @return the materials of the piece that was there before; {@code null} if this cannot be done now
	 */
	public final @Nullable List<ItemStack> change(String step, String part) {
		BuildPlan.Step which = plan().steps().stream().filter(s -> s.id().equals(step)).findFirst().orElse(null);
		BuildPlan.Part made = which == null ? null : which.part(part).orElse(null);
		boolean can = made != null && loose().isEmpty() && level != null && !level.isClientSide()
				&& (fitted.containsKey(step) ? fitted.get(step) != made : which.optional() ? finished() : nextStep().orElse(null) == which);
		return can ? put(which, made, List.of(), false, null) : null;
	}

	private List<ItemStack> put(BuildPlan.Step step, BuildPlan.Part part, List<ItemStack> used, boolean byHand, @Nullable Player by) {
		loose = byHand && step.work() > 0 ? step.id() : "";
		worked = 0;
		Piece before = pieces.put(step.id(), new Piece(step.id(), part.id(), used));
		boolean was = finished;
		resolve();
		changedParts();
		if (level != null) {
			Vec3 middle = middle();
			level.playSound(null, middle.x, middle.y, middle.z, step.sound(), SoundSource.BLOCKS, 0.7f, 0.9f + 0.2f * level.random.nextFloat());
		}
		if (finished && !was) {
			cheer();
			completed(by);
		}
		return before == null ? List.of() : before.used();
	}

	/**
	 * The last piece was put in and holds. Not called when a finished machine is loaded, or for a better version of a piece that holds at once.
	 *
	 * @param by the player who did it, {@code null} if none did
	 */
	protected void completed(@Nullable Player by) {
	}

	private void cheer() {
		Vec3 middle = middle();
		if (level != null) {
			level.playSound(null, middle.x, middle.y, middle.z, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.5f, 1.5f);
		}
	}

	/**
	 * A player has done the work at a spot of the loose piece.
	 *
	 * @param player who
	 * @param spot   its number
	 */
	@ApiStatus.Internal
	public final void work(Player player, int spot) {
		BuildPlan.Step step = loose().orElse(null);
		if (step == null || level == null || level.isClientSide() || spot < 0 || spot >= step.work() || worked(spot)) {
			return;
		}
		worked |= 1 << spot;
		if (Integer.bitCount(worked) >= step.work()) {
			hold(player);
			if (finished) {
				tell(player, Component.empty().append(getBlockState().getBlock().getName()).append(" is finished"));
			}
		} else {
			changedParts();
		}
	}

	/** The loose piece holds now. */
	private void hold(@Nullable Player by) {
		loose = "";
		worked = 0;
		resolve();
		changedParts();
		Vec3 middle = middle();
		if (level != null) {
			level.playSound(null, middle.x, middle.y, middle.z, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.6f, 1.3f);
		}
		if (finished) {
			cheer();
			completed(by);
		}
	}

	/** The step of which an item makes a better version now, or {@code null}. */
	private BuildPlan.@Nullable Step better(ItemStack stack) {
		return plan().steps().stream().filter(s -> fitted.containsKey(s.id()) && s.better(stack).filter(p -> fitted.get(s.id()) != p).isPresent()).findFirst().orElse(null);
	}

	/**
	 * Takes the last piece out again.
	 *
	 * @return the materials it was made of; none if it cost nothing or nothing is in
	 */
	public final List<ItemStack> takeLast() {
		plan();
		String last = loose().isPresent() ? loose : plan().steps().reversed().stream().map(BuildPlan.Step::id).filter(pieces::containsKey).findFirst().orElse(null);
		if (last == null || level == null || level.isClientSide()) {
			return List.of();
		}
		Piece out = pieces.remove(last);
		loose = "";
		worked = 0;
		resolve();
		changedParts();
		return out.used();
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
		BuildPlan.Step better = loose().isPresent() ? null : better(stack);
		if (better != null) {
			if (level.isClientSide()) {
				return InteractionResult.SUCCESS;
			}
			build(better, better.better(stack).orElseThrow(), player, hit.getLocation());
			return InteractionResult.SUCCESS_SERVER;
		}
		if (stack.getItem() instanceof BlockItem && !player.isShiftKeyDown() && plan().steps().stream().filter(s -> !s.optional() && !pieces.containsKey(s.id())).flatMap(s -> s.parts().stream()).flatMap(p -> p.needs().stream())
				.anyMatch(n -> n.item().test(stack))) {
			return useHand(player, hit); // pipes, wires and redstone are materials here, also those of a later piece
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

	/**
	 * A player adds an optional piece to the finished machine, out of what they carry; then they have to fasten it. Call it from a
	 * screen of your own. Whoever lacks something is told what.
	 *
	 * @param player who
	 * @param step   the id of the optional step
	 * @return whether the piece is in now
	 */
	public final boolean mount(Player player, String step) {
		BuildPlan.Step which = plan().steps().stream().filter(s -> s.optional() && s.id().equals(step)).findFirst().orElse(null);
		if (which == null || level == null || level.isClientSide() || !finished() || fitted.containsKey(step)) {
			return false;
		}
		build(which, which.parts().getFirst(), player, middle());
		return fitted.containsKey(step);
	}

	/** A player makes a piece of what they carry. */
	private void build(BuildPlan.Step step, BuildPlan.Part part, Player player, Vec3 at) {
		if (!player.getAbilities().mayBuild) {
			return;
		}
		List<ItemStack> used = player.isCreative() ? List.of() : dev.nextech.mod.content.kit.Materials.take(player.getInventory(), part.needs());
		if (used == null) {
			tell(player, Component.empty().append(part.name()).append(" needs: ").append(dev.nextech.mod.content.kit.Materials.missing(player.getInventory(), part.needs())));
			return;
		}
		List<ItemStack> before = put(step, part, used, Assembly.byHand(player), player);
		Assembly.push(player, this, at);
		give(player, before);
		if (loose().isEmpty()) {
			tell(player, finished ? Component.empty().append(getBlockState().getBlock().getName()).append(" is finished") : unfinished());
		}
	}

	private static void give(Player player, List<ItemStack> items) {
		items.forEach(i -> player.getInventory().placeItemBackInInventory(i.copy()));
	}

	/** What to say of a machine that lacks pieces. */
	private Component unfinished() {
		if (loose().isPresent()) {
			return Component.empty().append(fitted.get(loose).name()).append(" is loose. ").append(loose().get().fasten().text());
		}
		BuildPlan.Step next = nextStep().orElse(null);
		return next == null ? Component.empty() : Component.literal("Next: ").append(next.parts().getFirst().name()).append(" (" + (fitted.size() + 1) + " of " + plan().pieces() + ")");
	}

	/** A player uses the machine with an empty hand. */
	@ApiStatus.Internal
	public final InteractionResult useHand(Player player, BlockHitResult hit) {
		if (level == null || level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (!player.isShiftKeyDown()) {
			BuildPlan.Step next = nextStep().orElse(null);
			if (finished()) {
				if (!used(player, false)) {
					player.openMenu(this);
				}
			} else if (loose().isPresent()) {
				if (!Assembly.byHand(player) && player.getAbilities().mayBuild) {
					hold(player);
				} else {
					tell(player, unfinished());
				}
			} else if (next != null) {
				build(next, next.better(player.getMainHandItem()).orElse(next.parts().getFirst()), player, hit.getLocation());
			}
		} else if (panelAt(hit) != null && player.getAbilities().mayBuild) {
			ItemStack off = setPanel(cellAt(hit), sideAt(hit), ItemStack.EMPTY);
			if (!player.isCreative()) {
				player.getInventory().placeItemBackInInventory(off);
			}
			level.playSound(null, worldPosition, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7f, 0.8f);
		} else if (finished() && used(player, true)) {
			return InteractionResult.SUCCESS_SERVER;
		} else if (finished()) {
			setRedstone(RedstoneMode.values()[(redstone.ordinal() + 1) % RedstoneMode.values().length]);
			level.playSound(null, worldPosition, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3f, 0.7f);
			tell(player, getBlockState().getBlock().getName().append(": redstone " + dev.nextech.mod.content.energy.RedstoneControl.values()[redstone.ordinal()].label()));
		} else if (player.getAbilities().mayBuild) {
			if (!pieces.isEmpty()) {
				give(player, takeLast());
				level.playSound(null, worldPosition, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.7f, 0.8f);
			}
			if (kit.framed() && pieces.isEmpty()) {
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
		Assembly.push(player, this, at);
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
			contents().forEach(i -> Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), i.copy()));
			pieces.values().forEach(p -> p.used().forEach(i -> Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), i.copy())));
			panels.forEach(p -> Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), p.item().copy()));
		}
		items.clear();
		pieces.clear();
		panels = List.of();
	}

	/** @return the middle of the whole machine, in the world */
	public final Vec3 middle() {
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
				plan().steps().stream().filter(s -> (s.parts().size() > 1 || s.optional()) && fitted.containsKey(s.id())).map(s -> fitted.get(s.id()).icon()).filter(i -> !i.isEmpty()).toList());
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
		return loose().isPresent() ? "A piece is loose" : !finished() ? "Not finished: " + fitted.size() + " of " + plan().pieces() + " pieces" : !enabled ? "Switched off" : activity();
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

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.store("pieces", PIECES, List.copyOf(pieces.values()));
		output.putString("loose", loose);
		output.putInt("worked", worked);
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
		Map<String, Piece> before = Map.copyOf(pieces);
		pieces.clear();
		input.read("pieces", PIECES).ifPresent(list -> list.forEach(p -> pieces.put(p.step(), p)));
		whole = input.getBooleanOr("whole", false);
		int workedBefore = worked;
		String looseBefore = loose;
		worked = input.getIntOr("worked", 0);
		loose = input.getStringOr("loose", "");
		List<Panel> covered = panels;
		panels = List.copyOf(input.read("panels", PANELS).orElse(List.of()));
		if (level != null && level.isClientSide()) {
			shownSpeed = input.getIntOr("speed", 0);
			enabled = input.getBooleanOr("enabled", true);
			seen(before);
			if (!same(covered, panels) || worked != workedBefore || !loose.equals(looseBefore)) {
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
		// of a finished machine only what is not of the simplest kind: it is sent whenever the machine speeds up or slows down
		out.putBoolean("whole", finished);
		out.store("pieces", PIECES, pieces.values().stream().filter(p -> !finished || plan().steps().stream().noneMatch(s -> !s.optional() && s.id().equals(p.step()) && s.parts().getFirst().id().equals(p.part())))
				.map(p -> new Piece(p.step(), p.part(), List.of())).toList());
		out.putString("loose", loose);
		out.putInt("worked", worked);
		out.store("panels", PANELS, panels);
		out.putInt("speed", told);
		out.putBoolean("enabled", enabled);
		return tag.merge(out.buildResult());
	}

	// ------------------------------------------------------------------ what players see (client)

	private static boolean same(List<Panel> a, List<Panel> b) {
		return a.size() == b.size() && IntStream.range(0, a.size()).allMatch(i -> a.get(i).at(b.get(i).cell(), b.get(i).side()) && ItemStack.isSameItem(a.get(i).item(), b.get(i).item()));
	}

	/** The server told which pieces are in: new ones slide into place. */
	private void seen(Map<String, Piece> before) {
		plan();
		if (plan != null && whole) {
			for (BuildPlan.Step step : plan.steps()) {
				if (!step.optional()) {
					pieces.putIfAbsent(step.id(), new Piece(step.id(), step.parts().getFirst().id(), List.of()));
				}
			}
		}
		boolean same = known && before.size() == pieces.size() && pieces.values().stream().allMatch(p -> p.same(before.get(p.step())));
		if (same) {
			boolean was = finished;
			if (plan != null) {
				finished = whole(plan, fitted); // fastened, perhaps
			}
			if (finished != was) {
				partsChanged();
			}
			return;
		}
		arriving.keySet().retainAll(pieces.keySet());
		if (known && level != null) {
			pieces.values().forEach(piece -> {
				if (!piece.same(before.get(piece.step()))) {
					arriving.put(piece.step(), level.getGameTime());
					settled.remove(piece.step());
				}
			});
		}
		known = true;
		if (plan != null) {
			resolve();
		}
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
				if (part.moving().isEmpty()) { // bolts and hoses in place
					for (int i = 0; i < step.spots().size(); i++) {
						if (!step.id().equals(loose) || worked(i)) {
							step.done(i).ifPresent(models::add);
						}
					}
				}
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
