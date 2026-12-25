package dev.malady.hearth;

import net.fabricmc.fabric.api.blockview.v2.RenderDataBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

/** A campfire of split logs, laid one by one. It burns while there is wood in it, and does all that Minecraft's own does. */
public final class CampfireSite extends CampfireBlock {
	/** 12 minutes with four. */
	private static final int TICKS_PER_PIECE = 3600;
	private static final VoxelShape LOW = Block.box(1, 0, 1, 15, 4, 15);
	private static final VoxelShape HIGH = Block.box(1, 0, 1, 15, 7, 15);

	CampfireSite(Properties properties) {
		super(true, 1, properties);
		registerDefaultState(defaultBlockState().setValue(LIT, false));
	}

	/** What the model has to know. */
	public record Look(List<Fuel.Piece> pieces, boolean ash, int charcoal) {
	}

	public static final class Entity extends CampfireBlockEntity implements RenderDataBlockEntity {
		private final Fuel fuel = new Fuel();
		private final RecipeManager.CachedCheck<SingleRecipeInput, CampfireCookingRecipe> recipes = RecipeManager.createCheck(RecipeType.CAMPFIRE_COOKING);

		public Entity(BlockPos pos, BlockState state) {
			super(pos, state);
		}

		@Override
		public BlockEntityType<?> getType() {
			return Hearths.CAMPFIRE_ENTITY;
		}

		@Override
		public boolean isValidBlockState(BlockState state) {
			return state.is(Hearths.CAMPFIRE);
		}

		public Fuel fuel() {
			return fuel;
		}

		/** All four to begin with; what is left of them burns again. */
		boolean ready() {
			return fuel.size() == Fuel.MOST || fuel.ash() && fuel.size() > 0;
		}

		void lay(ServerPlayer player, ItemStack stack) {
			if (fuel.size() >= Fuel.MOST) {
				return;
			}
			fuel.add(stack);
			stack.consume(1, player);
			level.playSound(null, worldPosition, SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 0.8f, 1.1f + 0.05f * fuel.size());
			Hearths.stir((ServerLevel) level, Vec3.atBottomCenterOf(worldPosition).add(0, 0.3, 0), getBlockState().getValue(LIT), fuel.ash());
			changed();
		}

		/** As one that Minecraft made, see {@link OldCampfires}. */
		void fill(ResourceLocation wood) {
			while (fuel.size() < Fuel.MOST) {
				fuel.add(SplitLog.of(wood));
			}
			changed();
		}

		private void changed() {
			setChanged();
			level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), UPDATE_ALL);
		}

		private void tick(ServerLevel level) {
			BlockState state = getBlockState();
			if (!state.getValue(LIT)) {
				cooldownTick(level, worldPosition, state, this);
				return;
			}
			if (!ready()) { // whatever lit it
				level.setBlockAndUpdate(worldPosition, state.setValue(LIT, false));
				return;
			}
			cookTick(level, worldPosition, state, this, recipes);
			if (fuel.burn(TICKS_PER_PIECE)) {
				changed();
				if (fuel.size() == 0) {
					level.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.4f, 1);
					level.setBlockAndUpdate(worldPosition, state.setValue(LIT, false));
				}
			}
		}

		@Override
		public Object getRenderData() {
			return new Look(fuel.pieces(), fuel.ash(), fuel.charcoal());
		}

		@Override
		protected void saveAdditional(ValueOutput output) {
			super.saveAdditional(output);
			fuel.save(output);
		}

		@Override
		protected void loadAdditional(ValueInput input) {
			super.loadAdditional(input);
			fuel.load(input);
			Hearths.redraw(this);
		}

		@Override
		public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
			CompoundTag tag = super.getUpdateTag(registries);
			TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries);
			fuel.save(output);
			return tag.merge(output.buildResult());
		}

		@Override
		public void preRemoveSideEffects(BlockPos pos, BlockState state) {
			super.preRemoveSideEffects(pos, state);
			if (level != null) {
				fuel.drops().forEach(stack -> Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), stack));
			}
		}
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player user, InteractionHand hand, BlockHitResult hit) {
		if (!(level.getBlockEntity(pos) instanceof Entity fire)) {
			return InteractionResult.PASS;
		}
		boolean log = stack.getItem() instanceof SplitLog;
		boolean lights = Lighting.lights(stack) && !state.getValue(LIT);
		if (!log && !lights) {
			return fire.ready() ? super.useItemOn(stack, state, level, pos, user, hand, hit) : InteractionResult.TRY_WITH_EMPTY_HAND;
		}
		if (hand != InteractionHand.MAIN_HAND || !(user instanceof ServerPlayer player)) {
			return InteractionResult.SUCCESS;
		}
		if (log) {
			if (fire.fuel.size() >= Fuel.MOST) {
				Lighting.tell(player, "malady.fire.full");
			} else {
				Work.start(player, Work.Kind.LAY, pos, () -> {
					if (!fire.isRemoved() && player.getMainHandItem().getItem() instanceof SplitLog) {
						fire.lay(player, player.getMainHandItem());
					}
				});
			}
		} else if (state.getValue(WATERLOGGED)) {
			Lighting.tell(player, "malady.fire.wet");
		} else if (!fire.ready()) {
			Lighting.tell(player, "malady.fire.more_wood");
		} else {
			Lighting.light(player, stack, pos, 0.4, () -> !fire.isRemoved() && fire.ready() && !fire.getBlockState().getValue(LIT) && !fire.getBlockState().getValue(WATERLOGGED),
					() -> level.setBlockAndUpdate(pos, fire.getBlockState().setValue(LIT, true)));
		}
		return InteractionResult.SUCCESS_SERVER;
	}

	/** An empty hand takes a piece off again. */
	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player user, BlockHitResult hit) {
		if (state.getValue(LIT) || !user.getMainHandItem().isEmpty() || !(level.getBlockEntity(pos) instanceof Entity fire) || !fire.fuel.holds()) {
			return InteractionResult.PASS;
		}
		if (user instanceof ServerPlayer player) {
			Work.start(player, Work.Kind.TAKE, pos, () -> {
				if (fire.isRemoved() || fire.getBlockState().getValue(LIT)) {
					return;
				}
				ItemStack taken = fire.fuel.take();
				if (!taken.isEmpty()) {
					Hearths.give(player, taken);
					level.playSound(null, pos, taken.getItem() instanceof SplitLog ? SoundEvents.WOOD_HIT : SoundEvents.GRAVEL_HIT, SoundSource.BLOCKS, 0.8f, 1.2f);
					Hearths.stir((ServerLevel) level, Vec3.atBottomCenterOf(pos).add(0, 0.2, 0), false, fire.fuel.ash());
					fire.changed();
					if (fire.fuel.size() == 0 && !fire.fuel.ash()) {
						level.removeBlock(pos, false);
					}
				}
			});
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected void onProjectileHit(Level level, BlockState state, BlockHitResult hit, Projectile projectile) {
		if (level.getBlockEntity(hit.getBlockPos()) instanceof Entity fire && fire.ready()) {
			super.onProjectileHit(level, state, hit, projectile);
		}
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return level.getBlockEntity(pos) instanceof Entity fire && fire.fuel.size() < 3 ? LOW : HIGH;
	}

	@Override
	protected ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state, boolean data) {
		return new ItemStack(Hearths.SPLIT_LOG);
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new Entity(pos, state);
	}

	@Override
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		if (type != Hearths.CAMPFIRE_ENTITY) {
			return null;
		}
		if (level instanceof ServerLevel server) {
			return (ticked, pos, now, entity) -> ((Entity) entity).tick(server);
		}
		return state.getValue(LIT) ? (ticked, pos, now, entity) -> {
			CampfireBlockEntity.particleTick(ticked, pos, now, (Entity) entity);
			if (ticked.random.nextInt(5) == 0) {
				Hearths.spark(ticked, pos.getX() + 0.3 + 0.4 * ticked.random.nextDouble(), pos.getY() + 0.4, pos.getZ() + 0.3 + 0.4 * ticked.random.nextDouble(), 1);
			}
		} : null;
	}
}
