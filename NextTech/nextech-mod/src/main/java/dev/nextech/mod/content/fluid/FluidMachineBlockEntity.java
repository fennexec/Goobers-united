package dev.nextech.mod.content.fluid;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.api.device.DeviceType;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.EnergyDeviceBlock;
import dev.nextech.mod.content.fluid.FluidMachineBlock.Kind;
import dev.nextech.mod.content.machine.MachineBlock;
import dev.nextech.mod.content.machine.MachineBlockEntity;
import dev.nextech.mod.content.machine.ProcessorBlockEntity.State;
import dev.nextech.mod.fluid.FluidData;
import dev.nextech.mod.fluid.FluidHost;
import dev.nextech.mod.fluid.FluidWorld;
import dev.nextech.mod.fluid.Beside;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributes;
import net.fabricmc.fabric.api.transfer.v1.fluid.base.SingleFluidStorage;
import net.fabricmc.fabric.api.transfer.v1.item.InventoryStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageUtil;
import net.fabricmc.fabric.api.transfer.v1.storage.base.CombinedStorage;
import net.fabricmc.fabric.api.transfer.v1.storage.base.InsertionOnlyStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;

/**
 * Host of melter, mixer and bottler. A recipe costs energy, as in the crusher. Items and fluids go in at the top, the
 * left and the right, and come out at the back and below. What it made leaves by itself: a fluid into a pipe, a tank or a
 * machine, an item into a chest or anything else that takes items. The front is only a window.
 */
public final class FluidMachineBlockEntity extends MachineBlockEntity implements FluidHost {
	/** The item worked on. */
	public static final int INPUT = 0;
	/** The item made. */
	public static final int OUTPUT = 1;
	/** What each tank holds, millibuckets. */
	public static final int TANK_MB = 8_000;
	/** The tanks: two for what goes in, one for what comes out. */
	public static final int TANKS = 3;
	/** The tank of what comes out. */
	public static final int OUT = 2;
	private static final long DRAIN = 100 * FluidData.MB;
	private static final int ITEM_TICKS = 8;
	private static final int TELL_TICKS = 10;
	/** How finely clients are told what is in a tank; they draw the change smoothly. */
	private static final int LEVELS = 32;
	private static final int[] NONE = {};
	private static final int[] INPUTS = {INPUT};
	private static final int[] OUTPUTS = {OUTPUT};

	/** One tank. */
	private final class Tank extends SingleFluidStorage {
		private final int index;
		private @Nullable FluidVariant searched;
		private long searchedAmount;

		private Tank(int index) {
			this.index = index;
		}

		/** Whether it holds what it held at the last {@link #remember()}. */
		private boolean same() {
			return amount == searchedAmount && variant == searched;
		}

		private void remember() {
			searched = variant;
			searchedAmount = amount;
		}

		@Override
		protected long getCapacity(FluidVariant fluid) {
			return TANK_MB * FluidData.MB;
		}

		@Override
		protected boolean canInsert(FluidVariant fluid) {
			return index != OUT && takes(index, fluid);
		}

		@Override
		public boolean supportsInsertion() {
			return index != OUT;
		}

		@Override
		protected void onFinalCommit() {
			setChanged();
		}
	}

	private final Tank[] tanks = {new Tank(0), new Tank(1), new Tank(OUT)};
	private final FluidData.Unknown[] unknown = {new FluidData.Unknown(), new FluidData.Unknown(), new FluidData.Unknown()};
	/** What pipes see at the top and the sides. */
	private final InsertionOnlyStorage<FluidVariant> inlet = (fluid, max, transaction) -> {
		long in = 0;
		for (int i = 0; i < OUT && in == 0; i++) {
			in = tanks[i].insert(fluid, max, transaction);
		}
		return in;
	};
	private final Storage<FluidVariant> everything = new CombinedStorage<>(List.of(tanks[OUT], tanks[0], tanks[1]));
	private @Nullable Beside beside;
	private @Nullable Kind kind;
	private long progress;
	private @Nullable FluidRecipe job;
	/** The last answer of {@link #find()}, and what was in the machine then. */
	private @Nullable FluidRecipe found;
	private @Nullable Collection<RecipeHolder<FluidRecipe>> foundIn;
	private @Nullable ItemStack foundFor;
	private int foundCount;
	/** A recipe was finished since clients were last told. */
	private boolean finished;
	private View view = View.NOTHING;
	private int toldLevels = -1;
	private long toldAt;
	/** Client only: when {@link #view} came. */
	private double viewAt = Double.NaN;
	/** Client only: the renderer's memory of this machine. */
	public @Nullable Object drawn;

	public FluidMachineBlockEntity(BlockPos pos, BlockState state) {
		super(FluidContent.FLUID_MACHINE_BLOCK_ENTITY, pos, state, 2);
	}

	/** @return which machine it is */
	public Kind kind() {
		Kind known = kind;
		if (known == null) {
			known = getBlockState().getBlock() instanceof FluidMachineBlock block ? block.kind() : Kind.MELTER;
			kind = known;
		}
		return known;
	}

	@Override
	public DeviceType deviceType() {
		return switch (kind()) {
			case MELTER -> FluidContent.MELTER_TYPE;
			case MIXER -> FluidContent.MIXER_TYPE;
			case BOTTLER -> FluidContent.BOTTLER_TYPE;
		};
	}

	@Override
	public long rate() {
		return kind().rate();
	}

	/**
	 * Its storage at a side.
	 *
	 * @param side the side
	 * @return the inlet above, left and right, the outlet at the back and below, or {@code null}
	 */
	public @Nullable Storage<FluidVariant> storage(@Nullable Direction side) {
		return out(side) ? kind() == Kind.BOTTLER ? null : tanks[OUT] : kind() == Kind.MELTER || side == front() ? null : inlet;
	}

	private Direction front() {
		return getBlockState().getValue(MachineBlock.FACING);
	}

	/** Whether things come out at a side. */
	private boolean out(@Nullable Direction side) {
		return side == Direction.DOWN || side == front().getOpposite();
	}

	/** @return all its tanks, for a player with a bucket */
	Storage<FluidVariant> everything() {
		return everything;
	}

	/**
	 * One of its tanks, to look at.
	 *
	 * @param index 0, 1 or {@link #OUT}
	 * @return the tank
	 */
	public SingleFluidStorage tank(int index) {
		return tanks[index];
	}

	@Override
	@SuppressWarnings("deprecation") // vanilla's own hook for a new state
	public void setBlockState(BlockState state) {
		super.setBlockState(state);
		kind = null;
	}

	// ------------------------------------------------------------------ recipes

	private Collection<RecipeHolder<FluidRecipe>> recipes() {
		return level instanceof ServerLevel server ? server.recipeAccess().getAllOfType(kind().recipes()) : List.of();
	}

	/** Whether a fluid may go into an input tank: a recipe uses it, together with what the other tank holds. */
	private boolean takes(int index, FluidVariant fluid) {
		if (kind() == Kind.MELTER || kind() == Kind.BOTTLER && index > 0) {
			return false;
		}
		FluidVariant other = tanks[1 - index].variant;
		if (other.equals(fluid)) {
			return false;
		}
		return recipes().stream().map(RecipeHolder::value).anyMatch(r -> r.uses(fluid) && (other.isBlank() || r.uses(other)));
	}

	/** Whether it can do something with an item. */
	public boolean accepts(ItemStack stack) {
		return kind() != Kind.MIXER && (!(level instanceof ServerLevel)
				|| recipes().stream().map(RecipeHolder::value).anyMatch(r -> r.ingredient().map(i -> i.test(stack)).orElse(false)));
	}

	private @Nullable Tank holding(FluidRecipe.Amount amount) {
		for (int i = 0; i < OUT; i++) {
			if (tanks[i].variant.equals(amount.variant()) && tanks[i].amount >= amount.droplets()) {
				return tanks[i];
			}
		}
		return null;
	}

	/** The recipe for what it holds. One that uses the item in the slot goes before one that needs none. */
	private @Nullable FluidRecipe find() {
		// asked several times a tick by every machine, and mostly nothing has changed since
		Collection<RecipeHolder<FluidRecipe>> recipes = recipes();
		ItemStack input = getItem(INPUT);
		if (recipes != foundIn || input != foundFor || input.getCount() != foundCount || !tanks[0].same() || !tanks[1].same()) {
			found = search(recipes, input);
			foundIn = recipes;
			foundFor = input;
			foundCount = input.getCount();
			tanks[0].remember();
			tanks[1].remember();
		}
		return found;
	}

	private @Nullable FluidRecipe search(Collection<RecipeHolder<FluidRecipe>> recipes, ItemStack input) {
		if (level == null || isEmptyInside()) {
			return null;
		}
		FluidRecipe found = null;
		for (RecipeHolder<FluidRecipe> holder : recipes) {
			FluidRecipe r = holder.value();
			if (holdsAll(r) && (r.ingredient().isEmpty() || r.ingredient().get().test(input))) {
				if (r.ingredient().isPresent()) {
					return r;
				}
				found = found == null ? r : found;
			}
		}
		return found;
	}

	private boolean holdsAll(FluidRecipe r) { // asked several times a tick by every machine: no streams
		for (FluidRecipe.Amount fluid : r.fluids()) {
			if (holding(fluid) == null) {
				return false;
			}
		}
		return true;
	}

	private boolean isEmptyInside() {
		return getItem(INPUT).isEmpty() && tanks[0].amount == 0 && tanks[1].amount == 0;
	}

	private boolean fits(FluidRecipe r) {
		if (r.fluid().isPresent()) {
			FluidRecipe.Amount made = r.fluid().get();
			return tanks[OUT].amount == 0 || tanks[OUT].variant.equals(made.variant()) && tanks[OUT].amount + made.droplets() <= tanks[OUT].getCapacity();
		}
		ItemStack made = r.item().orElse(ItemStack.EMPTY);
		ItemStack out = getItem(OUTPUT);
		return out.isEmpty() || ItemStack.isSameItemSameComponents(out, made) && out.getCount() + made.getCount() <= getMaxStackSize(out);
	}

	@Override
	protected long wanted() {
		FluidRecipe found = find();
		if (found != job) {
			progress = job == null ? progress : 0; // another recipe starts from the beginning; after loading it goes on
		}
		job = found;
		return found == null || !fits(found) ? 0 : Math.max(1, found.energy() - progress);
	}

	@Override
	protected void work(long fe) {
		FluidRecipe now = job;
		if (now == null) {
			return;
		}
		progress += fe;
		if (progress >= now.energy()) {
			progress = 0;
			finished = true;
			now.ingredient().ifPresent(i -> removeItem(INPUT, 1));
			for (FluidRecipe.Amount used : now.fluids()) {
				Tank tank = holding(used);
				if (tank != null) {
					tank.amount -= used.droplets();
					if (tank.amount == 0) {
						tank.variant = FluidVariant.blank();
					}
				}
			}
			now.fluid().ifPresent(made -> {
				tanks[OUT].variant = made.variant();
				tanks[OUT].amount += made.droplets();
			});
			now.item().ifPresent(made -> {
				if (getItem(OUTPUT).isEmpty()) {
					setItem(OUTPUT, made.copy());
				} else {
					getItem(OUTPUT).grow(made.getCount());
				}
			});
		}
		setChanged();
	}

	/** What is around it, found when first asked. */
	private @Nullable Beside beside(ServerLevel server) {
		if (beside == null) {
			beside = NexTechRuntime.fluids().map(f -> new Beside(f.of(server), getBlockPos())).orElse(null);
		}
		return beside;
	}

	@Override
	public void tickFluid() {
		if (!(level instanceof ServerLevel server)) {
			return;
		}
		Beside around = beside(server);
		boolean items = !getItem(OUTPUT).isEmpty() && server.getGameTime() % ITEM_TICKS == 0;
		for (int i = 0; i < 2; i++) {
			Direction side = i == 0 ? front().getOpposite() : Direction.DOWN;
			if (around != null && tanks[OUT].amount > 0) {
				Storage<FluidVariant> next = around.storage(side);
				if (next != null && next.supportsInsertion()) {
					FluidWorld.move(tanks[OUT], next, tanks[OUT].variant, DRAIN);
				}
			}
			if (around != null && items && around.fluids().loaded(getBlockPos().relative(side)) != null) {
				Storage<ItemVariant> next = ItemStorage.SIDED.find(server, getBlockPos().relative(side), side.getOpposite());
				if (next != null && next.supportsInsertion()) {
					StorageUtil.move(InventoryStorage.of(this, side), next, v -> true, 1, null);
				}
			}
		}
		if (finished || (server.getGameTime() + getBlockPos().asLong()) % TELL_TICKS == 0) {
			tell();
		}
	}

	// ------------------------------------------------------------------ what clients draw

	/**
	 * What a client needs to draw what goes on inside.
	 *
	 * @param item     the item worked on, or the one that lies ready
	 * @param result   the item being made, empty if none
	 * @param made     the fluid being made, blank if none
	 * @param permille how far it is
	 * @param speed    how much that grows per tick, 1/1000; 0 while it stands still
	 */
	public record View(ItemStack item, ItemStack result, FluidVariant made, int permille, int speed) {
		/** Nothing going on. */
		static final View NOTHING = new View(ItemStack.EMPTY, ItemStack.EMPTY, FluidVariant.blank(), 0, 0);
		/** How far off a client may be, 1/1000. */
		private static final int CLOSE = 60;
		static final Codec<View> CODEC = RecordCodecBuilder.create(i -> i.group(
				ItemStack.OPTIONAL_CODEC.fieldOf("item").forGetter(View::item),
				ItemStack.OPTIONAL_CODEC.fieldOf("result").forGetter(View::result),
				FluidVariant.CODEC.fieldOf("made").forGetter(View::made),
				Codec.INT.fieldOf("permille").forGetter(View::permille),
				Codec.INT.fieldOf("speed").forGetter(View::speed)
		).apply(i, View::new));

		/** Whether a client that was told this so many ticks ago shows nearly what is so now, as it goes on by itself. */
		private boolean leadsTo(View o, long ticks) {
			return Math.abs(Math.min(1000, permille + speed * ticks) - o.permille) <= CLOSE && speed > 0 == o.speed > 0 && made.equals(o.made) && ItemStack.isSameItemSameComponents(item, o.item)
					&& ItemStack.isSameItemSameComponents(result, o.result);
		}
	}

	private View now() {
		FluidRecipe r = find();
		ItemStack item = getItem(kind() == Kind.BOTTLER ? OUTPUT : INPUT);
		boolean runs = r != null && working() && received() > 0 && fits(r);
		return new View(item.copyWithCount(item.isEmpty() ? 0 : 1), r == null ? ItemStack.EMPTY : r.item().orElse(ItemStack.EMPTY),
				r == null ? FluidVariant.blank() : r.fluid().map(FluidRecipe.Amount::variant).orElse(FluidVariant.blank()),
				r == null ? 0 : (int) Math.min(1000, progress * 1000 / r.energy()), runs ? (int) Math.max(1, received() * 1000 / r.energy()) : 0);
	}

	/** Sends clients what they draw, unless they get there by themselves. */
	private void tell() {
		finished = false;
		View now = now();
		int levels = 0;
		for (Tank tank : tanks) {
			levels = levels * (LEVELS + 1) + (int) Math.ceilDiv(tank.amount * LEVELS, tank.getCapacity());
		}
		if (!view.leadsTo(now, level.getGameTime() - toldAt) || levels != toldLevels) {
			toldAt = level.getGameTime();
			view = now;
			toldLevels = levels;
			syncToClients();
		}
	}

	/** @return what goes on inside, as last told (client) */
	public View view() {
		return view;
	}

	/**
	 * How far the current recipe is, going on between two messages (client).
	 *
	 * @param time the level's time, with the part of the tick
	 * @return 0 to 1
	 */
	public float shownProgress(double time) {
		if (Double.isNaN(viewAt)) {
			viewAt = time;
		}
		return (float) Math.clamp((view.permille + view.speed * (time - viewAt)) / 1000, 0, 1);
	}

	@Override
	public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
		TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries);
		saveTanks(output);
		output.store("view", View.CODEC, view);
		return super.getUpdateTag(registries).merge(output.buildResult());
	}

	@Override
	public void setLevel(Level level) {
		super.setLevel(level);
		NexTechRuntime.fluids().ifPresent(f -> f.host(this));
	}

	@Override
	public void clearRemoved() {
		super.clearRemoved();
		NexTechRuntime.fluids().ifPresent(f -> f.host(this));
	}

	// ------------------------------------------------------------------ what it shows

	/** @return how far the current recipe is, 0 to 1000 */
	public int permille() {
		FluidRecipe now = progress <= 0 ? null : find();
		return now == null ? 0 : (int) Math.min(1000, progress * 1000 / now.energy());
	}

	/** @return what it is up to */
	public State state() {
		FluidRecipe now = find();
		return !isEnabled() ? State.OFF : now == null ? State.IDLE : !fits(now) ? State.FULL : working() ? State.WORKING : State.NO_POWER;
	}

	@Override
	public String status() {
		FluidRecipe now = find();
		return switch (state()) {
			case OFF -> "off";
			case IDLE -> isEmptyInside() ? "idle" : "needs more";
			case FULL -> "output full";
			case NO_POWER -> "NO POWER";
			case WORKING -> "making " + (now == null ? "" : now.fluid().map(f -> FluidVariantAttributes.getName(f.variant()).getString())
					.orElseGet(() -> now.item().map(i -> i.getHoverName().getString()).orElse(""))) + ", " + permille() / 10 + "%";
		};
	}

	@Override
	public int signal() {
		return kind() == Kind.BOTTLER ? net.minecraft.world.inventory.AbstractContainerMenu.getRedstoneSignalFromContainer(this)
				: EnergyDeviceBlock.comparatorSignal(tanks[OUT].amount, tanks[OUT].getCapacity());
	}

	// ------------------------------------------------------------------ items

	@Override
	public boolean canPlaceItem(int slot, ItemStack stack) {
		return slot == INPUT && accepts(stack);
	}

	@Override
	public int[] getSlotsForFace(Direction side) {
		return kind() == Kind.MIXER || side == front() ? NONE : !out(side) ? INPUTS : kind() == Kind.BOTTLER ? OUTPUTS : NONE;
	}

	@Override
	public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction side) {
		return canPlaceItem(slot, stack);
	}

	@Override
	public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
		return slot == OUTPUT;
	}

	// ------------------------------------------------------------------ saving

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		progress = Math.max(0, input.getLongOr("progress", 0));
		input.read("view", View.CODEC).ifPresent(v -> { // only in what clients are sent
			view = v;
			viewAt = Double.NaN;
		});
		for (int i = 0; i < TANKS; i++) {
			unknown[i].load(tanks[i], input.childOrEmpty("tank" + i));
		}
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putLong("progress", progress);
		saveTanks(output);
	}

	private void saveTanks(ValueOutput output) {
		for (int i = 0; i < TANKS; i++) {
			unknown[i].save(tanks[i], output.child("tank" + i));
		}
	}
}
