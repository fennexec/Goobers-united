package dev.malady.hearth;

import com.mojang.serialization.MapCodec;
import net.fabricmc.fabric.api.blockview.v2.RenderDataBlockEntity;
import net.fabricmc.fabric.api.tag.convention.v2.ConventionalItemTags;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** A fireplace, carved out of a block of stone. Up to three beside each other are one, and one chimney is enough for them. */
public final class Fireplace extends Masonry {
	private static final MapCodec<Fireplace> CODEC = simpleCodec(Fireplace::new);
	public static final int WIDEST = 3;
	/** The opening, in pixels: from here up to there, and how thick the sides are. */
	public static final int FLOOR = 1;
	public static final int LINTEL = 13;
	public static final int SIDE = 2;
	/** 16 minutes with four pieces, half as long again behind closed doors. */
	private static final int TICKS_PER_PIECE = 4800;
	private static final int SECONDS_WITHOUT_AIR = 12;

	/** Where in the whole fireplace it is, seen from the front. */
	public enum Part implements StringRepresentable {
		SINGLE("single", 1, 0), LEFT_OF_TWO("left_of_two", 2, 0), RIGHT_OF_TWO("right_of_two", 2, 1),
		LEFT_OF_THREE("left_of_three", 3, 0), MIDDLE("middle", 3, 1), RIGHT_OF_THREE("right_of_three", 3, 2);

		private final String name;
		public final int length;
		public final int index;

		Part(String name, int length, int index) {
			this.name = name;
			this.length = length;
			this.index = index;
		}

		public boolean leftEnd() {
			return index == 0;
		}

		public boolean rightEnd() {
			return index == length - 1;
		}

		static Part of(int length, int index) {
			for (Part part : values()) {
				if (part.length == length && part.index == index) {
					return part;
				}
			}
			return SINGLE;
		}

		@Override
		public String getSerializedName() {
			return name;
		}
	}

	/** Where the opening is. */
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);
	public static final BooleanProperty LIT = BlockStateProperties.LIT;
	private static final Map<BlockState, VoxelShape> SHAPES = new HashMap<>();

	Fireplace(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.SOUTH).setValue(PART, Part.SINGLE).setValue(LIT, false));
		for (Direction facing : Direction.Plane.HORIZONTAL) {
			for (Part part : Part.values()) {
				VoxelShape shape = Shapes.or(turned(facing, 0, 0, 0, 16, FLOOR, 16), turned(facing, 0, LINTEL, 0, 16, 16, 16), turned(facing, 0, 0, 0, 16, 16, 3));
				shape = part.leftEnd() ? Shapes.or(shape, turned(facing, 0, 0, 0, SIDE, 16, 16)) : shape;
				shape = part.rightEnd() ? Shapes.or(shape, turned(facing, 16 - SIDE, 0, 0, 16, 16, 16)) : shape;
				SHAPES.put(defaultBlockState().setValue(FACING, facing).setValue(PART, part), shape.optimize());
			}
		}
	}

	/** A box that is given as if the opening was to the south. */
	private static VoxelShape turned(Direction facing, double x0, double y0, double z0, double x1, double y1, double z1) {
		return switch (facing) {
			case NORTH -> Block.box(16 - x1, y0, 16 - z1, 16 - x0, y1, 16 - z0);
			case EAST -> Block.box(z0, y0, 16 - x1, z1, y1, 16 - x0);
			case WEST -> Block.box(16 - z1, y0, x0, 16 - z0, y1, x1);
			default -> Block.box(x0, y0, z0, x1, y1, z1);
		};
	}

	/** What can be added, and taken off again. */
	enum Addition {
		FRONT, TRIM, MANTEL
	}

	/** What can be added in front; they do not go together. */
	public enum Front {
		OPEN, DOORS, SCREEN
	}

	/**
	 * What the model has to know.
	 *
	 * @param pieces the wood of the whole fireplace; only the block at the left end has it
	 * @param front  what the whole fireplace has in front
	 * @param glass  what the doors are made of here
	 * @param mantel the slab over it, or empty
	 * @param trim   the metal around the opening, or empty
	 */
	public record Look(BlockState material, List<Fuel.Piece> pieces, boolean ash, int charcoal, Front front, ItemStack glass, boolean doorsOpen, ItemStack mantel, ItemStack trim) {
	}

	public static final class Entity extends Masonry.Entity implements RenderDataBlockEntity {
		private final Fuel fuel = new Fuel();
		private ItemStack front = ItemStack.EMPTY;
		private ItemStack mantel = ItemStack.EMPTY;
		private ItemStack trim = ItemStack.EMPTY;
		private boolean doorsOpen;
		private boolean rightDoor;
		/** On the client, in game time. */
		private long movedAt = Long.MIN_VALUE / 2;
		private boolean seen;
		/** Whether all blocks of the fireplace have the same in front, so that it is seen. */
		private boolean whole = true;
		private int seconds;

		public Entity(BlockPos pos, BlockState state) {
			super(Hearths.FIREPLACE_ENTITY, pos, state);
		}

		public Fuel fuel() {
			return fuel;
		}

		public Front front() {
			return whole ? kind(front) : Front.OPEN;
		}

		public boolean closed() {
			return front() == Front.DOORS && !doorsOpen;
		}

		/** Only the one at the left end keeps the fire, for all of them. */
		private void tick(ServerLevel level) {
			BlockState state = getBlockState();
			if (!state.getValue(LIT)) {
				return;
			}
			List<Entity> all = members(level, worldPosition);
			Entity hearth = hearth(all);
			if (hearth != this) {
				if (hearth != null && !hearth.getBlockState().getValue(LIT)) {
					level.setBlockAndUpdate(worldPosition, state.setValue(LIT, false));
				}
				return;
			}
			// A wide one burns more at a time, so that each lasts as long when it is full
			if (fuel.burn((closed() ? TICKS_PER_PIECE * 3 / 2 : TICKS_PER_PIECE) / all.size())) {
				changed();
			}
			soil(all);
			if (fuel.size() == 0) {
				goOut(level, all);
				return;
			}
			if (level.getGameTime() % 20 != 0) {
				return;
			}
			List<BlockPos> outlets = outlets(level, all);
			if (!outlets.isEmpty()) {
				outlets.forEach(outlet -> Chimney.smoke(level, outlet));
				seconds = 0;
				return;
			}
			for (Entity each : all) {
				Vec3 front = each.front(state.getValue(FACING), 0.6);
				level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, front.x, front.y + 0.2, front.z, 3, 0.2, 0.1, 0.2, 0.01);
			}
			if (++seconds >= SECONDS_WITHOUT_AIR) {
				goOut(level, all);
			}
		}

		private Vec3 front(Direction facing, double ahead) {
			return Vec3.atCenterOf(worldPosition).add(new Vec3(facing.getUnitVec3i()).scale(ahead));
		}

		private void goOut(ServerLevel level, List<Entity> all) {
			seconds = 0;
			level.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.4f, 1);
			burn(level, all, false);
			for (Entity each : all) {
				Vec3 front = each.front(getBlockState().getValue(FACING), 0.35);
				level.sendParticles(ParticleTypes.LARGE_SMOKE, front.x, front.y, front.z, 6, 0.2, 0.15, 0.2, 0.01);
			}
		}

		private ItemStack added(Addition what) {
			return what == Addition.FRONT ? front : what == Addition.TRIM ? trim : mantel;
		}

		private void add(Addition what, ItemStack stack) {
			switch (what) {
				case FRONT -> front = stack;
				case TRIM -> trim = stack;
				case MANTEL -> mantel = stack;
			}
		}

		/** On the client: how far a door is pushed aside, 0 to 1. A wide one takes longer. */
		public float openness(float partialTick) {
			float time = level == null ? 1 : Math.clamp((level.getGameTime() - movedAt + partialTick) / slideTicks(getBlockState().getValue(PART).length), 0, 1);
			float moved = time * time * (3 - 2 * time);
			return doorsOpen ? moved : 1 - moved;
		}

		/** Which of the two doors was pushed aside last. */
		public boolean rightDoor() {
			return rightDoor;
		}

		@Override
		public Object getRenderData() {
			return new Look(material(), fuel.pieces(), fuel.ash(), fuel.charcoal(), front(), front, doorsOpen, mantel, trim);
		}

		@Override
		protected void saveAdditional(ValueOutput output) {
			super.saveAdditional(output);
			fuel.save(output);
			output.store("front", ItemStack.OPTIONAL_CODEC, front);
			output.store("mantel", ItemStack.OPTIONAL_CODEC, mantel);
			output.store("trim", ItemStack.OPTIONAL_CODEC, trim);
			output.putBoolean("open", doorsOpen);
			output.putBoolean("right", rightDoor);
			output.putBoolean("whole", whole);
		}

		@Override
		protected void loadAdditional(ValueInput input) {
			fuel.load(input);
			front = input.read("front", ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY);
			mantel = input.read("mantel", ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY);
			trim = input.read("trim", ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY);
			boolean open = input.getBooleanOr("open", false);
			if (seen && open != doorsOpen && level != null) {
				movedAt = level.getGameTime();
			}
			seen = true;
			doorsOpen = open;
			rightDoor = input.getBooleanOr("right", false);
			whole = input.getBooleanOr("whole", true);
			super.loadAdditional(input);
		}

		@Override
		public void preRemoveSideEffects(BlockPos pos, BlockState state) {
			super.preRemoveSideEffects(pos, state);
			if (level != null) {
				List<ItemStack> all = new ArrayList<>(fuel.drops());
				all.addAll(List.of(front, mantel, trim));
				all.forEach(stack -> Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), stack));
			}
		}
	}

	// ------------------------------------------------------------------ several beside each other

	/** From the front, to the right. */
	private static Direction right(BlockState state) {
		return state.getValue(FACING).getCounterClockWise();
	}

	private static boolean joins(Level level, BlockPos pos, Direction facing) {
		BlockState state = level.getBlockState(pos);
		return state.is(Hearths.FIREPLACE) && state.getValue(FACING) == facing;
	}

	/** Those that belong to one, from the left. */
	static List<Entity> members(Level level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		List<Entity> members = new ArrayList<>();
		if (state.is(Hearths.FIREPLACE)) {
			Part part = state.getValue(PART);
			for (int i = 0; i < part.length; i++) {
				if (level.getBlockEntity(pos.relative(right(state), i - part.index)) instanceof Entity member) {
					members.add(member);
				}
			}
		}
		return members;
	}

	/** The one that keeps the wood of all, after it took what others still had. */
	@Nullable
	static Entity hearth(List<Entity> members) {
		if (members.isEmpty()) {
			return null;
		}
		Entity hearth = members.getFirst();
		for (Entity other : members) {
			if (other != hearth && (other.fuel.size() > 0 || other.fuel.charcoal() > 0 || other.fuel.ash() && !hearth.fuel.ash())) {
				hearth.fuel.absorb(other.fuel);
				other.changed();
				hearth.changed();
			}
		}
		return hearth;
	}

	/** The ash lies under all of them. */
	private static void soil(List<Entity> members) {
		if (members.stream().anyMatch(each -> each.fuel.ash())) {
			for (Entity each : members) {
				if (!each.fuel.ash()) {
					each.fuel.soil();
					each.changed();
				}
			}
		}
	}

	private static List<BlockPos> outlets(Level level, List<Entity> members) {
		return members.stream().flatMap(member -> Chimney.outlets(level, member.getBlockPos(), member.getBlockState().getValue(FACING)).stream()).distinct().toList();
	}

	private static void burn(Level level, List<Entity> members, boolean lit) {
		for (Entity each : members) {
			if (each.getBlockState().getValue(LIT) != lit) {
				level.setBlockAndUpdate(each.getBlockPos(), each.getBlockState().setValue(LIT, lit));
			}
		}
	}

	/** Shares a row of them out into threes, from the left. */
	static void join(Level level, BlockPos pos, Direction facing) {
		Direction right = facing.getCounterClockWise();
		BlockPos first = pos;
		for (int i = 0; i < 64 && joins(level, first.relative(right.getOpposite()), facing); i++) {
			first = first.relative(right.getOpposite());
		}
		List<BlockPos> row = new ArrayList<>();
		for (BlockPos each = first; row.size() < 128 && joins(level, each, facing); each = each.relative(right)) {
			row.add(each);
		}
		for (int i = 0; i < row.size(); i++) {
			int start = i / WIDEST * WIDEST;
			Part part = Part.of(Math.min(WIDEST, row.size() - start), i - start);
			BlockState state = level.getBlockState(row.get(i));
			if (state.getValue(PART) != part) {
				level.setBlock(row.get(i), state.setValue(PART, part), UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE);
			}
		}
		for (int i = 0; i < row.size(); i += WIDEST) {
			fronts(members(level, row.get(i)));
		}
	}

	private static void fronts(List<Entity> members) {
		if (members.isEmpty()) {
			return;
		}
		Entity first = members.getFirst();
		boolean whole = members.stream().allMatch(each -> kind(each.front) == kind(first.front));
		for (Entity each : members) {
			each.whole = whole;
			each.doorsOpen = first.doorsOpen;
			each.rightDoor = first.rightDoor;
			each.changed();
		}
		// One fire for all
		Entity hearth = hearth(members);
		soil(members);
		burn(first.getLevel(), members, hearth.fuel.size() > 0 && members.stream().anyMatch(each -> each.getBlockState().getValue(LIT)));
	}

	@Override
	protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moved) {
		super.affectNeighborsAfterRemoval(state, level, pos, moved);
		for (Direction side : List.of(right(state), right(state).getOpposite())) {
			if (joins(level, pos.relative(side), state.getValue(FACING))) {
				join(level, pos.relative(side), state.getValue(FACING));
			}
		}
	}

	// ------------------------------------------------------------------ using it

	private static Front kind(ItemStack stack) {
		return stack.isEmpty() ? Front.OPEN : stack.is(Items.IRON_BARS) ? Front.SCREEN : Front.DOORS;
	}

	/** Clear or dyed, panes or blocks. */
	private static boolean glass(ItemStack stack) {
		return stack.is(ConventionalItemTags.GLASS_PANES) || stack.is(ConventionalItemTags.GLASS_BLOCKS);
	}

	private static boolean fits(ItemStack stack) {
		return glass(stack) || stack.is(Items.IRON_BARS) || stack.is(ItemTags.WOODEN_SLABS) || stack.is(Items.COPPER_INGOT) || stack.is(Items.IRON_INGOT) || stack.is(Items.GOLD_INGOT);
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player user, InteractionHand hand, BlockHitResult hit) {
		if (stack.getItem() instanceof Trowel) {
			return InteractionResult.PASS;
		}
		boolean log = stack.getItem() instanceof SplitLog;
		if (hand != InteractionHand.MAIN_HAND || !log && !Lighting.lights(stack) && !fits(stack)) {
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}
		if (!(user instanceof ServerPlayer player) || !(level.getBlockEntity(pos) instanceof Entity fireplace)) {
			return InteractionResult.SUCCESS;
		}
		if (fits(stack)) {
			fit(player, stack, pos, fireplace);
		} else if (fireplace.closed()) {
			doors(level, pos, hit.getLocation());
		} else if (log) {
			List<Entity> all = members(level, pos);
			if (hearth(all).fuel.size() >= Fuel.MOST * all.size()) {
				Lighting.tell(player, "malady.fire.full");
			} else {
				Work.start(player, Work.Kind.LAY, pos, () -> {
					ItemStack held = player.getMainHandItem();
					List<Entity> now = members(level, pos);
					Entity hearth = hearth(now);
					if (hearth != null && held.getItem() instanceof SplitLog && hearth.fuel.size() < Fuel.MOST * now.size()) {
						hearth.fuel.add(held);
						held.consume(1, player);
						sound(level, pos, SoundEvents.WOOD_PLACE, 0.8f, 1.2f);
						Hearths.stir((ServerLevel) level, fireplace.front(state.getValue(FACING), 0.1), hearth.getBlockState().getValue(LIT), hearth.fuel.ash());
						hearth.changed();
					}
				});
			}
		} else if (!state.getValue(LIT)) {
			List<Entity> all = members(level, pos);
			if (hearth(all).fuel.size() == 0) {
				Lighting.tell(player, "malady.fire.no_wood");
			} else if (outlets(level, all).isEmpty()) {
				Lighting.tell(player, "malady.fire.no_chimney");
			} else {
				Lighting.light(player, stack, pos, 0.4, () -> {
					List<Entity> now = members(level, pos);
					return !now.isEmpty() && hearth(now).fuel.size() > 0 && !outlets(level, now).isEmpty();
				}, () -> burn(level, members(level, pos), true));
			}
		}
		return InteractionResult.SUCCESS_SERVER;
	}

	/** Doors and screens go over the whole width and take one for each block; the rest is for one block. What was there before is given back. */
	private static void fit(ServerPlayer player, ItemStack stack, BlockPos pos, Entity fireplace) {
		Level level = player.level();
		boolean front = glass(stack) || stack.is(Items.IRON_BARS);
		boolean mantel = stack.is(ItemTags.WOODEN_SLABS);
		Addition what = front ? Addition.FRONT : mantel ? Addition.MANTEL : Addition.TRIM;
		Item item = stack.getItem();
		List<Entity> places = (front ? members(level, pos) : List.of(fireplace)).stream()
				.filter(each -> !each.added(what).is(item)).toList();
		if (places.isEmpty()) {
			Lighting.tell(player, "malady.fireplace.has_that");
			return;
		}
		if (stack.getCount() < places.size() && !player.hasInfiniteMaterials()) {
			player.displayClientMessage(net.minecraft.network.chat.Component.translatable("malady.fireplace.needs", places.size()), true);
			return;
		}
		Work.start(player, Work.Kind.FIT, pos, () -> {
			for (Entity each : places) {
				ItemStack held = player.getMainHandItem();
				ItemStack before = each.added(what);
				if (each.isRemoved() || !held.is(item) || before.is(item)) {
					continue;
				}
				each.add(what, held.consumeAndReturn(1, player));
				Hearths.give(player, before);
			}
			sound(level, pos, front ? SoundEvents.IRON_DOOR_CLOSE : mantel ? SoundEvents.WOOD_PLACE : SoundEvents.SMITHING_TABLE_USE, 0.6f, 1.2f);
			fronts(members(level, pos));
			Lighting.tell(player, "malady.fireplace.fitted");
		});
	}

	/** How long a door takes over so many blocks. */
	static float slideTicks(int length) {
		return 7 + 3 * length;
	}

	/** The door one grabs slides behind or before the other one; whichever is open slides shut. */
	private static void doors(Level level, BlockPos pos, Vec3 at) {
		List<Entity> all = members(level, pos);
		BlockState state = level.getBlockState(pos);
		Part part = state.getValue(PART);
		boolean open = !all.getFirst().doorsOpen;
		boolean right = part.index + across(state, pos, at) > part.length / 2.0;
		for (Entity each : all) {
			each.doorsOpen = open;
			if (open) {
				each.rightDoor = right;
			}
		}
		fronts(all);
		sound(level, pos, Hearths.GLASS_SLIDE, 0.6f, slideTicks(2) / slideTicks(part.length));
	}

	private static void sound(Level level, BlockPos pos, SoundEvent sound, float loud, float pitch) {
		level.playSound(null, pos, sound, SoundSource.BLOCKS, loud, pitch);
	}

	/** From 0 at the left of the block to 1 at its right. */
	private static double across(BlockState state, BlockPos pos, Vec3 at) {
		Direction right = right(state);
		return 0.5 + (at.x - pos.getX() - 0.5) * right.getStepX() + (at.z - pos.getZ() - 0.5) * right.getStepZ();
	}

	/** What one points at, if it is there; else whatever is there; or null. */
	@Nullable
	private static Addition pointed(BlockState state, Entity fireplace, BlockPos pos, Vec3 at) {
		Vec3 in = at.subtract(Vec3.atLowerCornerOf(pos));
		double across = across(state, pos, at);
		Part part = state.getValue(PART);
		boolean side = part.leftEnd() && across < 0.16 || part.rightEnd() && across > 0.84;
		Addition what = in.y > LINTEL / 16.0 ? Addition.MANTEL : side ? Addition.TRIM : Addition.FRONT;
		return Stream.concat(Stream.of(what), Stream.of(Addition.values())).filter(each -> !fireplace.added(each).isEmpty()).findFirst().orElse(null);
	}

	/** Doors and screens come off as a whole. */
	private static void takeOff(ServerPlayer player, BlockPos pos, Addition what) {
		Level level = player.level();
		List<Entity> all = members(level, pos);
		for (Entity each : all) {
			if (what == Addition.FRONT || each.getBlockPos().equals(pos)) {
				ItemStack off = each.added(what);
				each.add(what, ItemStack.EMPTY);
				Hearths.give(player, off);
			}
		}
		if (what == Addition.FRONT) {
			all.forEach(each -> each.doorsOpen = false);
		}
		sound(level, pos, what == Addition.MANTEL ? SoundEvents.WOOD_HIT : SoundEvents.ITEM_FRAME_REMOVE_ITEM, 0.8f, 1);
		fronts(all);
	}

	/** An empty hand opens and closes the doors, and takes wood out of a fireplace without doors. Sneaking, it takes off what was added; out of open doors it takes wood first. */
	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player user, BlockHitResult hit) {
		if (!user.getMainHandItem().isEmpty() || !(level.getBlockEntity(pos) instanceof Entity fireplace)) {
			return InteractionResult.PASS;
		}
		if (!(user instanceof ServerPlayer player)) {
			return InteractionResult.SUCCESS;
		}
		boolean wood = !state.getValue(LIT) && hearth(members(level, pos)).fuel.holds();
		boolean doors = fireplace.front() == Front.DOORS;
		if (player.isShiftKeyDown()) {
			Addition what = pointed(state, fireplace, pos, hit.getLocation());
			if (what != null && !(what == Addition.FRONT && doors && fireplace.doorsOpen && wood)) {
				Work.start(player, Work.Kind.TAKE, pos, () -> {
					if (!fireplace.isRemoved() && !fireplace.added(what).isEmpty()) {
						takeOff(player, pos, what);
					}
				});
				return InteractionResult.SUCCESS_SERVER;
			}
		} else if (doors) {
			doors(level, pos, hit.getLocation());
			return InteractionResult.SUCCESS_SERVER;
		}
		if (wood) {
			Work.start(player, Work.Kind.TAKE, pos, () -> {
				Entity hearth = hearth(members(level, pos));
				if (hearth != null && !hearth.getBlockState().getValue(LIT)) {
					ItemStack taken = hearth.fuel.take();
					sound(level, pos, taken.getItem() instanceof SplitLog ? SoundEvents.WOOD_HIT : SoundEvents.GRAVEL_HIT, 0.8f, 1.2f);
					Hearths.give(player, taken);
					Hearths.stir((ServerLevel) level, fireplace.front(state.getValue(FACING), 0.2), false, hearth.fuel.ash());
					hearth.changed();
				}
			});
		}
		return InteractionResult.SUCCESS_SERVER;
	}

	/** With the trowel: takes off what was added, or makes the block whole again. */
	static void undo(ServerPlayer player, BlockPos pos, Vec3 at) {
		Level level = player.level();
		if (!(level.getBlockEntity(pos) instanceof Entity fireplace)) {
			return;
		}
		Addition what = pointed(fireplace.getBlockState(), fireplace, pos, at);
		if (what == null) {
			level.setBlockAndUpdate(pos, fireplace.material());
		} else {
			takeOff(player, pos, what);
		}
	}

	// ------------------------------------------------------------------ the fire

	@Override
	protected void entityInside(BlockState state, Level level, BlockPos pos, net.minecraft.world.entity.Entity entity, InsideBlockEffectApplier effects) {
		if (state.getValue(LIT) && entity instanceof LivingEntity && entity.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(pos).deflate(0.2))) {
			entity.hurt(level.damageSources().campfire(), 1);
		}
	}

	@Override
	public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
		if (!state.getValue(LIT)) {
			return;
		}
		Direction ahead = state.getValue(FACING);
		Direction right = right(state);
		if (random.nextInt(9) == 0) {
			level.playLocalSound(pos, SoundEvents.CAMPFIRE_CRACKLE, SoundSource.BLOCKS, 0.5f + random.nextFloat() * 0.6f, random.nextFloat() * 0.7f + 0.6f, false);
		}
		for (int i = 0; i < 2; i++) {
			double across = 0.8 * (random.nextDouble() - 0.5);
			double out = 0.4 * random.nextDouble() - 0.1;
			Hearths.spark(level, pos.getX() + 0.5 + across * right.getStepX() + out * ahead.getStepX(), pos.getY() + 0.25 + 0.2 * random.nextDouble(), pos.getZ() + 0.5 + across * right.getStepZ() + out * ahead.getStepZ(), 0.6f);
		}
		boolean closed = level.getBlockEntity(pos) instanceof Entity fireplace && fireplace.closed();
		if (!closed && random.nextInt(25) == 0) { // one jumps out onto the floor
			level.addParticle(ParticleTypes.LAVA, pos.getX() + 0.5 + 0.4 * ahead.getStepX(), pos.getY() + 0.35, pos.getZ() + 0.5 + 0.4 * ahead.getStepZ(), 0, 0, 0);
		}
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPES.getOrDefault(state.setValue(LIT, false), Shapes.block());
	}

	/** For the eyes and the pick: also what is inside. */
	@Override
	protected VoxelShape getInteractionShape(BlockState state, BlockGetter level, BlockPos pos) {
		return Shapes.block();
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new Entity(pos, state);
	}

	@Override
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		return level instanceof ServerLevel server && type == Hearths.FIREPLACE_ENTITY && state.getValue(LIT) ? (ticked, pos, now, entity) -> ((Entity) (Object) entity).tick(server) : null;
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		return state.rotate(mirror.getRotation(state.getValue(FACING)));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, PART, LIT);
	}

	@Override
	protected MapCodec<Fireplace> codec() {
		return CODEC;
	}
}
