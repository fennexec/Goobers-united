package dev.malady.water;

import com.mojang.serialization.MapCodec;
import dev.malady.Malady;
import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.food.MaladyItems;
import dev.malady.food.Meals;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

/** A bucket on a stick over a campfire, which boils the water in it. There is no item for it: it is the bucket that was hung there. */
public final class HangingBucketBlock extends Block {
	private static final MapCodec<HangingBucketBlock> CODEC = simpleCodec(HangingBucketBlock::new);
	public static final IntegerProperty WATER = IntegerProperty.create("water", 0, Water.BUCKET);
	/** How far it is; at the end the water is clean. */
	public static final IntegerProperty HEAT = IntegerProperty.create("heat", 0, 4);
	public static final int CLEAN = 4;
	public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
	/** From one step of the heat to the next: 40 seconds in all. */
	static final int STEP = 200;
	private static final VoxelShape SHAPE = Block.box(3.5, 0, 3.5, 12.5, 13, 12.5);

	public static final Block BLOCK;

	static {
		var key = ResourceKey.create(Registries.BLOCK, Malady.id("hanging_bucket"));
		BLOCK = Registry.register(BuiltInRegistries.BLOCK, key, new HangingBucketBlock(BlockBehaviour.Properties.of().setId(key).strength(0.4f).sound(SoundType.LANTERN)
				.noOcclusion().pushReaction(PushReaction.DESTROY).noLootTable()));
	}

	private HangingBucketBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(WATER, 0).setValue(HEAT, 0).setValue(AXIS, Direction.Axis.X));
	}

	static void register() {
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> hang(player, level, hand, hit.getBlockPos()));
	}

	/** A bucket used at a campfire is hung over it. Sneaking pours it out, as always. */
	private static InteractionResult hang(Player player, Level level, InteractionHand hand, BlockPos fire) {
		ItemStack stack = player.getItemInHand(hand);
		BlockPos above = fire.above();
		if (player.isSpectator() || player.isShiftKeyDown() || !(stack.is(Items.BUCKET) || stack.is(Items.WATER_BUCKET) || stack.is(MaladyItems.CLEAN_WATER_BUCKET))
				|| !holds(level.getBlockState(fire)) || !level.getBlockState(above).canBeReplaced() || !level.getFluidState(above).isEmpty()
				|| !level.mayInteract(player, above) || !player.mayUseItemAt(above, Direction.UP, stack)) {
			return InteractionResult.PASS;
		}
		if (!level.isClientSide()) {
			Water water = Water.of(stack);
			level.setBlockAndUpdate(above, BLOCK.defaultBlockState().setValue(AXIS, player.getDirection().getClockWise().getAxis())
					.setValue(WATER, water == null ? 0 : Math.min(Water.BUCKET, water.drinks())).setValue(HEAT, water != null && water.clean() ? CLEAN : 0));
			level.playSound(null, above, SoundEvents.LANTERN_PLACE, SoundSource.BLOCKS, 1, 0.9f);
			stack.consume(1, player);
		}
		return InteractionResult.SUCCESS;
	}

	private static boolean holds(BlockState below) {
		return below.is(BlockTags.CAMPFIRES) && !below.getValueOrElse(BlockStateProperties.WATERLOGGED, false);
	}

	private static boolean burns(BlockGetter level, BlockPos pos) {
		BlockState fire = level.getBlockState(pos.below());
		return fire.is(BlockTags.CAMPFIRES) && fire.getValueOrElse(BlockStateProperties.LIT, false);
	}

	/** The bucket as an item. Some dirty water is not worth keeping. */
	public static ItemStack bucket(BlockState state) {
		int water = state.getValue(WATER);
		if (water > 0 && state.getValue(HEAT) == CLEAN) {
			ItemStack clean = new ItemStack(MaladyItems.CLEAN_WATER_BUCKET);
			clean.set(Water.COMPONENT, new Water(water, true));
			return clean;
		}
		return new ItemStack(water == Water.BUCKET ? Items.WATER_BUCKET : Items.BUCKET);
	}

	// ------------------------------------------------------------------ boiling

	@Override
	protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState before, boolean moved) {
		if (state.getValue(WATER) > 0 && state.getValue(HEAT) < CLEAN && !level.getBlockTicks().hasScheduledTick(pos, this)) {
			level.scheduleTick(pos, this, STEP);
		}
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		int heat = state.getValue(HEAT);
		if (state.getValue(WATER) == 0 || heat == CLEAN) {
			return;
		}
		int next = burns(level, pos) ? heat + 1 : Math.max(0, heat - 1);
		if (next != heat) {
			level.setBlock(pos, state.setValue(HEAT, next), UPDATE_ALL);
		}
		if (next < CLEAN) {
			if (!level.getBlockTicks().hasScheduledTick(pos, this)) {
				level.scheduleTick(pos, this, STEP);
			}
		} else {
			level.playSound(null, pos, SoundEvents.BREWING_STAND_BREW, SoundSource.BLOCKS, 0.5f, 1.3f);
		}
	}

	@Override
	public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
		int heat = state.getValue(HEAT);
		int water = state.getValue(WATER);
		if (water == 0 || heat == 0 || !burns(level, pos)) {
			return;
		}
		double x = pos.getX() + 0.5 + (random.nextDouble() - 0.5) * 0.35;
		double z = pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * 0.35;
		double top = pos.getY() + (2 + 2.2 * water) / 16;
		if (random.nextInt(6 - heat) == 0) {
			level.addParticle(ParticleTypes.WHITE_SMOKE, x, top + 0.25, z, 0, 0.03 + 0.01 * heat, 0);
		}
		if (heat >= 2) {
			level.addParticle(ParticleTypes.BUBBLE_POP, x, top + 0.05, z, 0, 0.01, 0);
			if (random.nextInt(12) == 0) {
				level.playLocalSound(pos, SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.BLOCKS, 0.2f + 0.05f * heat, 0.9f, false);
			}
		}
	}

	// ------------------------------------------------------------------ using it

	private static void set(Level level, BlockPos pos, BlockState state, int water, int heat) {
		level.setBlockAndUpdate(pos, state.setValue(WATER, water).setValue(HEAT, water == 0 ? 0 : heat));
	}

	private static InteractionResult tell(ServerPlayer player, String key) {
		player.displayClientMessage(Component.translatable(key), true);
		return InteractionResult.SUCCESS_SERVER;
	}

	private static void sound(Level level, BlockPos pos, SoundEvent sound) {
		level.playSound(null, pos, sound, SoundSource.BLOCKS, 0.8f, 1);
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player user, InteractionHand hand, BlockHitResult hit) {
		boolean bottle = stack.is(Items.GLASS_BOTTLE);
		boolean vessel = stack.getItem() instanceof WaterVessel;
		Water more = Water.of(stack);
		if (!bottle && !vessel && more == null) {
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}
		if (!(user instanceof ServerPlayer player)) {
			return InteractionResult.SUCCESS;
		}
		int water = state.getValue(WATER);
		boolean clean = water > 0 && state.getValue(HEAT) == CLEAN;
		if (vessel) {
			String wrong = WaterVessel.at(new WaterVessel.Tank() {
				@Override
				public int room() {
					return clean ? 0 : Water.BUCKET - water; // nobody wants to spoil it
				}

				@Override
				public int clean() {
					return clean ? water : 0;
				}

				@Override
				public void pour(int drinks) {
					set(level, pos, state, water + drinks, 0);
				}

				@Override
				public void take(int drinks) {
					set(level, pos, state, water - drinks, CLEAN);
				}
			}, player, hand);
			if (wrong != null) {
				return tell(player, water > 0 && !clean && wrong.equals("malady.purifier.empty") ? "malady.boiling.wait" : wrong);
			}
			sound(level, pos, SoundEvents.BOTTLE_FILL);
		} else if (bottle) {
			if (!clean) {
				return tell(player, water > 0 ? "malady.boiling.wait" : "malady.water.empty");
			}
			set(level, pos, state, water - 1, CLEAN);
			player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(MaladyItems.CLEAN_WATER_BOTTLE)));
			sound(level, pos, SoundEvents.BOTTLE_FILL);
		} else {
			if (water + more.drinks() > Water.BUCKET || clean && !more.clean()) {
				return tell(player, "malady.purifier.full");
			}
			boolean bucket = stack.is(Items.WATER_BUCKET);
			set(level, pos, state, water + more.drinks(), more.clean() && (clean || water == 0) ? CLEAN : 0);
			player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(bucket ? Items.BUCKET : Items.GLASS_BOTTLE)));
			sound(level, pos, bucket ? SoundEvents.BUCKET_EMPTY : SoundEvents.BOTTLE_EMPTY);
		}
		return InteractionResult.SUCCESS_SERVER;
	}

	/** With an empty hand: a drink, or while sneaking the whole bucket. */
	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player user, BlockHitResult hit) {
		if (!user.getMainHandItem().isEmpty()) {
			return InteractionResult.PASS;
		}
		if (!(user instanceof ServerPlayer player)) {
			return InteractionResult.SUCCESS;
		}
		int water = state.getValue(WATER);
		if (player.isShiftKeyDown() || water == 0) {
			level.removeBlock(pos, false);
			player.setItemInHand(InteractionHand.MAIN_HAND, bucket(state));
			sound(level, pos, SoundEvents.LANTERN_BREAK);
		} else if (state.getValue(HEAT) < CLEAN) {
			return tell(player, burns(level, pos) ? "malady.boiling.wait" : "malady.boiling.cold");
		} else if (Bodies.get(player).get(BodyStat.HYDRATION) <= 95) { // nothing is wasted
			set(level, pos, state, water - 1, CLEAN);
			Meals.drink(player, true);
			sound(level, pos, SoundEvents.GENERIC_DRINK.value());
		}
		return InteractionResult.SUCCESS_SERVER;
	}

	// ------------------------------------------------------------------ the block

	@Override
	protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
		return holds(level.getBlockState(pos.below()));
	}

	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos other, BlockState there, RandomSource random) {
		return side == Direction.DOWN && !holds(there) ? net.minecraft.world.level.block.Blocks.AIR.defaultBlockState() : state;
	}

	@Override
	protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
		return List.of(bucket(state));
	}

	@Override
	protected ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state, boolean data) {
		return bucket(state);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	protected boolean hasAnalogOutputSignal(BlockState state) {
		return true;
	}

	@Override
	protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos, Direction side) {
		return state.getValue(HEAT) == CLEAN ? 15 * state.getValue(WATER) / Water.BUCKET : 0;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(WATER, HEAT, AXIS);
	}

	@Override
	protected MapCodec<HangingBucketBlock> codec() {
		return CODEC;
	}
}
