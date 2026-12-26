package dev.nextech.mod.content.workbench;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.Fastening;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.content.kit.Assembly;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The workbench: makes the parts of machines out of materials, by hand or with its motor. What was asked for is worked out at once and its
 * materials are taken ({@link BenchPlanner}); from then on they lie in the bag, are used up by one piece of work after the other, and whatever
 * happens, what is in the bag comes back. Upgrades are optional pieces of its build plan.
 */
public final class WorkbenchBlockEntity extends MachineKitBlockEntity {
	/** Upgrade: runs by itself with power. */
	public static final String MOTOR = "motor";
	/** Upgrade: twice as many slots. */
	public static final String DRAWERS = "drawers";
	/** Slots for materials without drawers, and with them. */
	public static final int STOCK = 6;
	/** Slots for materials, with drawers. */
	public static final int ALL_STOCK = 12;
	/** Slots for what is finished. */
	public static final int OUT = 3;
	/** The most that can be asked for at once. */
	public static final int MOST = 256;
	/** Stands for the bench in {@link Assembly.Work#spot()}. */
	public static final int HANDS = Assembly.AT_BENCH;
	/** Holding the use key says so every four ticks. */
	private static final int HAND_TICKS = 7;
	/** For so long after the last work a click does not open the screen. */
	private static final int REST_TICKS = 15;
	private static final int REPEAT_TICKS = 20;
	private static final int RECIPE_TICKS = 100;
	private static final int MAX_STAGES = 64;

	/**
	 * What lies on the bench, for everybody to see.
	 *
	 * @param needs   the materials
	 * @param result  what they become
	 * @param station where it is worked at, "" in the middle
	 * @param work    how long it takes, ticks
	 * @param done    how much was done when this was told
	 * @param rate    how fast it goes on, 1 for one pair of hands
	 */
	public record Scene(List<ItemStack> needs, ItemStack result, String station, int work, float done, float rate) {
		/** Nothing lies there. */
		public static final Scene NONE = new Scene(List.of(), ItemStack.EMPTY, "", 1, 0, 0);
		private static final Codec<Scene> CODEC = RecordCodecBuilder.create(i -> i.group(
				ItemStack.CODEC.listOf().fieldOf("needs").forGetter(Scene::needs),
				ItemStack.OPTIONAL_CODEC.fieldOf("result").forGetter(Scene::result),
				Codec.STRING.fieldOf("station").forGetter(Scene::station),
				Codec.INT.fieldOf("work").forGetter(Scene::work),
				Codec.FLOAT.fieldOf("done").forGetter(Scene::done),
				Codec.FLOAT.fieldOf("rate").forGetter(Scene::rate)
		).apply(i, Scene::new));

		/** @return how often the press comes down, the hammer falls or the iron goes to and fro */
		public int strokes() {
			return Math.max(1, Math.round(work / 14f));
		}
	}

	private static final Codec<List<ItemStack>> BAG = BagEntry.CODEC.listOf().xmap(l -> l.stream().map(b -> b.item.copyWithCount(b.count)).toList(),
			l -> l.stream().map(s -> new BagEntry(s.copyWithCount(1), s.getCount())).toList());

	/** Items in the bag may be more than a stack. */
	private record BagEntry(ItemStack item, int count) {
		static final Codec<BagEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
				ItemStack.CODEC.fieldOf("item").forGetter(BagEntry::item), Codec.INT.fieldOf("count").forGetter(BagEntry::count)).apply(i, BagEntry::new));
	}

	private List<BenchPlanner.Stage> stages = new ArrayList<>();
	private final List<ItemStack> bag = new ArrayList<>();
	private double done;
	/** What the motor makes again and again of the stock, or "". */
	private String repeat = "";
	private double motor;
	private long motorAt = Long.MIN_VALUE / 2;
	private final Map<UUID, Long> hands = new HashMap<>(2);
	private boolean full;
	private double rate;
	private List<BenchRecipe.Entry> recipes = List.of();
	private long recipesAt = Long.MIN_VALUE / 2;

	private Scene scene = Scene.NONE;
	private long sceneAt;

	/**
	 * Made by its block.
	 *
	 * @param pos   where
	 * @param state its state
	 */
	public WorkbenchBlockEntity(BlockPos pos, BlockState state) {
		super(pos, state);
		for (int i = 0; i < ALL_STOCK; i++) {
			addSlot(9 + 18 * (i % STOCK), 98 + 18 * (i / STOCK), s -> true, true, false);
		}
		for (int i = 0; i < OUT; i++) {
			addSlot(187 + 18 * i, 98, s -> true, false, true);
		}
	}

	// ------------------------------------------------------------------ what it can make

	/** @return everything a workbench can make, the simplest first (server) */
	public List<BenchRecipe.Entry> recipes() {
		if (level instanceof ServerLevel server && Math.abs(server.getGameTime() - recipesAt) > RECIPE_TICKS) {
			recipesAt = server.getGameTime();
			recipes = server.recipeAccess().getAllOfType(WorkbenchContent.RECIPES).stream().map(h -> new BenchRecipe.Entry(h.id().location(), h.value()))
					.sorted(Comparator.<BenchRecipe.Entry, Boolean>comparing(e -> e.recipe().required()).thenComparing(e -> e.recipe().work()).thenComparing(BenchRecipe.Entry::id)).toList();
		}
		return recipes;
	}

	private BenchRecipe.@Nullable Entry entry(ResourceLocation id) {
		return recipes().stream().filter(e -> e.id().equals(id)).findFirst().orElse(null);
	}

	/**
	 * Whether it has an upgrade (both sides).
	 *
	 * @param upgrade the id of its step in the build plan
	 * @return whether it is in and holds
	 */
	public boolean has(String upgrade) {
		return part(upgrade).isPresent() && loose().filter(s -> s.id().equals(upgrade)).isEmpty();
	}

	/** Drawers and materials: only what is good for something goes in. */
	@Override
	public boolean canPlaceItem(int slot, ItemStack stack) {
		return super.canPlaceItem(slot, stack) && (slot < STOCK || has(DRAWERS))
				&& (level == null || level.isClientSide() || recipes().stream().anyMatch(e -> e.recipe().needs().stream().anyMatch(n -> n.item().test(stack))));
	}

	// ------------------------------------------------------------------ orders

	/** @return the work that lies ahead */
	public List<BenchPlanner.Stage> stages() {
		return List.copyOf(stages);
	}

	/** @return what the motor makes again and again, or "" */
	public String repeats() {
		return repeat;
	}

	private List<ItemStack> stock() {
		List<ItemStack> out = new ArrayList<>();
		for (int i = 0; i < ALL_STOCK; i++) {
			out.add(getItem(i));
		}
		return out;
	}

	/**
	 * Asks for something. Its materials are taken from the stock first, then from the player.
	 *
	 * @param player who asks; {@code null} takes from the stock only
	 * @param recipe what
	 * @param runs   how many times
	 * @return whether the work is ahead now; if not, nothing was taken
	 */
	public boolean order(@Nullable Player player, ResourceLocation recipe, int runs) {
		BenchRecipe.Entry wanted = entry(recipe);
		if (wanted == null || !finished() || level == null || level.isClientSide()) {
			return false;
		}
		List<ItemStack> have = stock();
		if (player != null) {
			for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
				have.add(player.getInventory().getItem(i));
			}
		}
		BenchPlanner.Plan plan = BenchPlanner.plan(recipes(), this::has, have, wanted, Math.clamp(runs, 1, MOST));
		if (!plan.possible() || stages.size() + plan.stages().size() > MAX_STAGES) {
			return false;
		}
		for (ItemStack taken : plan.taken()) {
			int left = taken.getCount();
			for (ItemStack stack : have) { // the very stacks of the stock and the player
				if (left > 0 && ItemStack.isSameItemSameComponents(stack, taken)) {
					int some = Math.min(left, stack.getCount());
					BenchPlanner.put(bag, stack, some);
					stack.shrink(some);
					left -= some;
				}
			}
		}
		if (player != null) {
			player.getInventory().setChanged();
		}
		boolean idle = stages.isEmpty();
		stages.addAll(plan.stages());
		if (idle) {
			done = 0;
		}
		setChanged();
		show(0);
		return true;
	}

	/**
	 * Gives up what lies ahead.
	 *
	 * @param player who gets the materials back; {@code null} puts them into the stock
	 */
	public void cancel(@Nullable Player player) {
		stages.clear();
		repeat = "";
		done = 0;
		giveBag(player);
		setChanged();
		show(0);
	}

	/**
	 * Has the motor make something for as long as there is stock.
	 *
	 * @param recipe what, or "" to stop
	 */
	public void repeat(String recipe) {
		repeat = recipe;
		setChanged();
	}

	private void giveBag(@Nullable Player player) {
		List<ItemStack> all = List.copyOf(bag);
		bag.clear();
		for (ItemStack stack : all) {
			while (!stack.isEmpty()) {
				give(stack.split(stack.getMaxStackSize()), player);
			}
		}
	}

	/** To a player, or into the stock, what is finished, or on the ground, wherever there is room. */
	private void give(ItemStack stack, @Nullable Player player) {
		if (player != null) {
			player.getInventory().placeItemBackInInventory(stack);
			return;
		}
		into(stack, 0, has(DRAWERS) ? ALL_STOCK : STOCK);
		into(stack, ALL_STOCK, ALL_STOCK + OUT);
		if (!stack.isEmpty() && level != null) {
			Vec3 at = place(new Vec3(16, 16, -4));
			Containers.dropItemStack(level, at.x, at.y, at.z, stack);
		}
	}

	private void into(ItemStack stack, int from, int to) {
		for (boolean same : new boolean[] {true, false}) {
			for (int i = from; i < to && !stack.isEmpty(); i++) {
				ItemStack there = getItem(i);
				if (same && !there.isEmpty() && ItemStack.isSameItemSameComponents(there, stack)) {
					int some = Math.min(stack.getCount(), there.getMaxStackSize() - there.getCount());
					there.grow(Math.max(0, some));
					stack.shrink(Math.max(0, some));
				} else if (!same && there.isEmpty()) {
					setItem(i, stack.split(stack.getMaxStackSize()));
				}
			}
		}
		setChanged();
	}

	private int room(ItemStack stack) {
		int out = 0;
		for (int i = ALL_STOCK; i < ALL_STOCK + OUT; i++) {
			ItemStack there = getItem(i);
			out += there.isEmpty() ? stack.getMaxStackSize() : ItemStack.isSameItemSameComponents(there, stack) ? there.getMaxStackSize() - there.getCount() : 0;
		}
		return out;
	}

	// ------------------------------------------------------------------ work

	@Override
	protected long maxInput() {
		return has(MOTOR) ? weakest("power") : 0;
	}

	@Override
	protected long input() {
		return stages.isEmpty() || full ? 0 : maxInput();
	}

	@Override
	protected void powered(long fe) {
		long most = maxInput();
		if (most > 0 && level != null) {
			motor = Math.min(1, (double) fe / most);
			motorAt = level.getGameTime();
		}
	}

	/** @return whether the motor works at it now */
	public boolean motorRuns() {
		return level != null && level.getGameTime() - motorAt <= 2;
	}

	/** A player who works at it: the last one, if several do. */
	private @Nullable ServerPlayer worker() {
		return level instanceof ServerLevel server ? hands.entrySet().stream().max(Map.Entry.comparingByValue()).map(e -> server.getServer().getPlayerList().getPlayer(e.getKey())).orElse(null) : null;
	}

	/**
	 * Whether a player's hands are at work here.
	 *
	 * @param player who
	 * @return whether they are
	 */
	public boolean workedBy(Player player) {
		Long until = hands.get(player.getUUID());
		return until != null && level != null && until >= level.getGameTime() && !stages.isEmpty() && finished();
	}

	@Override
	protected void work() {
		if (level == null) {
			return;
		}
		long now = level.getGameTime();
		hands.values().removeIf(until -> until < now);
		if (stages.isEmpty()) {
			if (!repeat.isEmpty() && has(MOTOR) && now % REPEAT_TICKS == 0) {
				again();
			}
			rate = 0;
			motor = 0;
			return;
		}
		BenchPlanner.Stage stage = stages.getFirst();
		BenchRecipe.Entry entry = entry(stage.recipe());
		if (entry == null || entry.recipe().required() && !has(entry.recipe().station())) {
			cancel(null); // a data pack took it away
			return;
		}
		double before = done / entry.recipe().work();
		double fast = hands.size() + motor;
		motor = 0;
		done += fast;
		if (done >= entry.recipe().work()) {
			finish(stage, entry.recipe());
		} else {
			full = false;
			if (fast > 0) {
				heard(entry.recipe(), before, done / entry.recipe().work());
			}
		}
		if (Math.abs(fast - rate) > 0.2 || fast == 0 != (rate == 0)) {
			show(full ? 0 : fast);
		}
	}

	private void again() {
		BenchRecipe.Entry entry = ResourceLocation.tryParse(repeat) == null ? null : entry(ResourceLocation.parse(repeat));
		if (entry == null) {
			repeat = "";
			return;
		}
		ItemStack result = entry.recipe().result();
		for (int runs = entry.recipe().together(has(entry.recipe().station()), 64); runs > 0; runs /= 2) {
			if (room(result) >= runs * result.getCount() && order(null, entry.id(), runs)) {
				return;
			}
		}
	}

	private void finish(BenchPlanner.Stage stage, BenchRecipe recipe) {
		int runs = recipe.together(has(recipe.station()), stage.runs());
		ItemStack result = recipe.result();
		int count = runs * result.getCount();
		ServerPlayer worker = worker();
		if (stage.out() && worker == null && room(result) < count) {
			done = recipe.work();
			full = true; // it waits on the bench until there is room
			return;
		}
		full = false;
		if (!BenchPlanner.use(bag, recipe.needs(), runs)) {
			cancel(worker); // cannot be, unless recipes changed meanwhile
			return;
		}
		done = 0;
		if (stage.out()) {
			for (int left = count; left > 0; left -= result.getMaxStackSize()) {
				ItemStack some = result.copyWithCount(Math.min(left, result.getMaxStackSize()));
				if (worker != null) {
					give(some, worker);
				} else {
					into(some, ALL_STOCK, ALL_STOCK + OUT);
				}
			}
		} else {
			BenchPlanner.put(bag, result, count);
		}
		if (stage.runs() > runs) {
			stages.set(0, new BenchPlanner.Stage(stage.recipe(), stage.runs() - runs, stage.out()));
		} else {
			stages.removeFirst();
		}
		if (stages.isEmpty()) {
			giveBag(worker); // what was left over
		}
		sound(stages.isEmpty() ? SoundEvents.EXPERIENCE_ORB_PICKUP : SoundEvents.ITEM_PICKUP, 0.3f, stages.isEmpty() ? 0.8f : 1);
		setChanged();
		show(hands.isEmpty() && !motorRuns() ? 0 : Math.max(1, hands.size()));
	}

	/** The press lands, the hammer falls, the iron hisses: once with each stroke, when it is lowest. */
	private void heard(BenchRecipe recipe, double before, double after) {
		int strokes = Math.max(1, Math.round(recipe.work() / 14f));
		if (Math.floor(before * strokes - 0.25) == Math.floor(after * strokes - 0.25)) {
			return;
		}
		switch (has(recipe.station()) ? recipe.station() : "") {
			case "press" -> sound(SoundEvents.PISTON_CONTRACT, 0.35f, 0.7f);
			case "winder" -> sound(SoundEvents.CHAIN_STEP, 0.35f, 1.6f);
			case "soldering" -> sound(SoundEvents.FIRE_EXTINGUISH, 0.06f, 2);
			default -> sound(SoundEvents.ANVIL_PLACE, 0.1f, 1.7f);
		}
	}

	private void sound(SoundEvent sound, float volume, float pitch) {
		if (level != null) {
			Vec3 at = place(spot(scene.station()));
			level.playSound(null, at.x, at.y, at.z, sound, SoundSource.BLOCKS, volume, pitch);
		}
	}

	@Override
	protected int speed() {
		return !stages.isEmpty() && rate > 0 ? 100 : 0;
	}

	@Override
	protected float progress() {
		BenchRecipe.Entry entry = stages.isEmpty() ? null : entry(stages.getFirst().recipe());
		return entry == null ? 0 : (float) Math.min(1, done / entry.recipe().work());
	}

	@Override
	protected String activity() {
		if (stages.isEmpty()) {
			return repeat.isEmpty() ? "Nothing to do" : "Waiting for materials";
		}
		return full ? "No room for what is finished" : rate > 0 ? "Working" : has(MOTOR) ? "No power: work by hand" : "Hold use on the bench to work";
	}

	@Override
	protected int signal() {
		return Math.min(15, stages.stream().mapToInt(BenchPlanner.Stage::runs).sum());
	}

	@Override
	protected List<ItemStack> contents() {
		List<ItemStack> out = new ArrayList<>();
		for (ItemStack stack : bag) {
			for (int left = stack.getCount(); left > 0; left -= stack.getMaxStackSize()) {
				out.add(stack.copyWithCount(Math.min(left, stack.getMaxStackSize())));
			}
		}
		bag.clear();
		stages.clear();
		return out;
	}

	// ------------------------------------------------------------------ hands

	@Override
	protected boolean used(Player player, boolean sneaking) {
		if (level == null) {
			return true;
		}
		long now = level.getGameTime();
		boolean open = sneaking || stages.isEmpty() || motorRuns();
		if (open) {
			Assembly.Work last = player.getAttached(Assembly.WORK);
			Long rested = rests.get(player.getUUID());
			if (!sneaking && (last != null && last.spot() == HANDS || rested != null && now - rested < REST_TICKS)) {
				if (rested != null) {
					rests.put(player.getUUID(), now); // the key is still held
				}
				return true;
			}
			rests.remove(player.getUUID());
			player.openMenu(new Screen());
			return true;
		}
		if (!isEnabled()) {
			player.displayClientMessage(Component.literal("The workbench is switched off. Sneak-use it to open it."), true);
			return true;
		}
		hands.put(player.getUUID(), now + HAND_TICKS);
		rests.put(player.getUUID(), now);
		BenchRecipe.Entry entry = entry(stages.getFirst().recipe());
		if (entry != null && player instanceof ServerPlayer && !(player instanceof FakePlayer)) {
			String at = has(entry.recipe().station()) ? entry.recipe().station() : "";
			Fastening kind = switch (at) {
				case "press", "winder" -> Fastening.WIRES; // at the lever or the crank, without a tool
				case "soldering" -> Fastening.WELD;
				default -> Fastening.HAMMER;
			};
			Assembly.Work before = player.getAttached(Assembly.WORK);
			Vec3 place = place(spot(at));
			if (before == null || before.kind() != kind || !before.place().equals(place)) {
				player.setAttached(Assembly.WORK, new Assembly.Work(worldPosition, place, kind, now, HANDS));
			}
		}
		return true;
	}

	/** When players last worked here, so that the screen does not jump at them when the work is done. */
	private final Map<UUID, Long> rests = new HashMap<>(2);

	/** Opens the screen: not that of other machines. */
	private final class Screen implements ExtendedScreenHandlerFactory<WorkbenchMenu.Opening> {
		@Override
		public Component getDisplayName() {
			return WorkbenchBlockEntity.this.getDisplayName();
		}

		@Override
		public WorkbenchMenu.Opening getScreenOpeningData(ServerPlayer player) {
			return new WorkbenchMenu.Opening(recipes(), benchView());
		}

		@Override
		public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
			return new WorkbenchMenu(id, inventory, new WorkbenchMenu.Opening(recipes(), benchView()), WorkbenchBlockEntity.this, WorkbenchBlockEntity.this);
		}
	}

	/** @return what its screen shows */
	WorkbenchMenu.View benchView() {
		List<WorkbenchMenu.Queued> ahead = new ArrayList<>();
		for (BenchPlanner.Stage stage : stages) {
			BenchRecipe.Entry entry = entry(stage.recipe());
			if (entry != null) {
				ahead.add(new WorkbenchMenu.Queued(entry.recipe().result(), stage.runs() * entry.recipe().result().getCount(), stage.out()));
			}
		}
		return new WorkbenchMenu.View(status(), isEnabled(), rate > 0, energy(), maxInput(), progress(), ahead, repeat,
				plan().steps().stream().filter(BuildPlan.Step::optional).map(BuildPlan.Step::id).filter(this::has).toList());
	}

	// ------------------------------------------------------------------ what is seen

	/** Where something is worked at, in the bench's pixels. */
	public static Vec3 spot(String station) {
		return switch (station) {
			case "press" -> new Vec3(6, 15, 5.5);
			case "winder" -> new Vec3(27, 19, 5);
			case "soldering" -> new Vec3(16, 14.5, 5.5);
			default -> new Vec3(16, 14.2, 5.5);
		};
	}

	/** Where a place of the bench is in the world. */
	private Vec3 place(Vec3 pixels) {
		double x = pixels.x / 16 - 0.5;
		double z = pixels.z / 16 - 0.5;
		Direction facing = facing();
		Vec3 turned = switch (facing) {
			case EAST -> new Vec3(-z, 0, x);
			case SOUTH -> new Vec3(-x, 0, -z);
			case WEST -> new Vec3(z, 0, -x);
			default -> new Vec3(x, 0, z);
		};
		return Vec3.atLowerCornerOf(worldPosition).add(turned.x + 0.5, pixels.y / 16, turned.z + 0.5);
	}

	/** Tells everybody what lies on the bench and how fast it goes. */
	private void show(double fast) {
		rate = fast;
		BenchRecipe.Entry entry = stages.isEmpty() ? null : entry(stages.getFirst().recipe());
		if (entry == null) {
			scene = Scene.NONE;
		} else {
			BenchRecipe recipe = entry.recipe();
			int runs = recipe.together(has(recipe.station()), stages.getFirst().runs());
			scene = new Scene(recipe.needs().stream().limit(4).map(n -> n.shown().copyWithCount(Math.min(64, n.count() * runs))).filter(s -> !s.isEmpty()).toList(),
					recipe.result().copyWithCount(Math.min(64, recipe.result().getCount() * runs)), has(recipe.station()) ? recipe.station() : "", recipe.work(), (float) done, (float) fast);
		}
		syncToClients();
	}

	/** @return what lies on the bench (both sides) */
	public Scene scene() {
		return scene;
	}

	/**
	 * How far the work in hand is (client).
	 *
	 * @param partial how much of the present tick has passed
	 * @return 0 to 1
	 */
	public float shown(float partial) {
		return level == null ? 0 : Math.clamp((scene.done() + scene.rate() * (level.getGameTime() - sceneAt + partial)) / scene.work(), 0, 1);
	}

	/** A station moves with the work on it, and rests between two pieces of work. */
	@Override
	public double movement(String step, double seconds, float partial) {
		return step.equals(MOTOR) ? seconds : step.equals(scene.station()) ? shown(partial) * scene.strokes() : 0;
	}

	// ------------------------------------------------------------------ saving

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.store("stages", BenchPlanner.Stage.CODEC.listOf(), stages);
		output.store("bag", BAG, bag);
		output.putDouble("done", done);
		output.putString("repeat", repeat);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		if (level != null && level.isClientSide()) {
			scene = input.read("scene", Scene.CODEC).orElse(Scene.NONE);
			sceneAt = level.getGameTime();
			return;
		}
		stages = new ArrayList<>(input.read("stages", BenchPlanner.Stage.CODEC.listOf()).orElse(List.of()));
		bag.clear();
		input.read("bag", BAG).ifPresent(bag::addAll);
		done = input.getDoubleOr("done", 0);
		repeat = input.getStringOr("repeat", "");
		if (!stages.isEmpty()) {
			rate = -1; // nobody was told yet
		}
	}

	@Override
	public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
		TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries);
		if (scene != Scene.NONE) {
			Scene now = scene;
			out.store("scene", Scene.CODEC, new Scene(now.needs(), now.result(), now.station(), now.work(), (float) done, now.rate()));
		}
		return super.getUpdateTag(registries).merge(out.buildResult());
	}
}
