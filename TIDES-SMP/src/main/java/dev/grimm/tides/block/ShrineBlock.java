package dev.grimm.tides.block;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.domain.Domain;
import dev.grimm.tides.domain.DomainService;
import dev.grimm.tides.domain.DomainStructure;
import dev.grimm.tides.patron.TotemItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * The Totem Shrine, three blocks tall: the structure that establishes a Domain. It places and breaks
 * as one. Right-click it with a Totem to set the Totem in, or with anything else to ask how it
 * stands or to take your Totem back (empty hand, sneaking).
 */
public class ShrineBlock extends Block implements EntityBlock {

	/** 0 is the base, which holds the block entity and the Domain's position. */
	public static final IntegerProperty PART = IntegerProperty.create("part", 0, 2);
	/** 0 empty, 1 charging, 2 established. */
	public static final IntegerProperty CHARGE = IntegerProperty.create("charge", 0, 2);
	public static final int HEIGHT = 3;

	public static final Identifier STRUCTURE_ID = TidesSMP.id("totem_shrine");

	private static final VoxelShape[] SHAPES = {
			Block.box(0, 0, 0, 16, 16, 16), Block.box(3, 0, 3, 13, 16, 13), Block.box(1, 0, 1, 15, 14, 15)
	};

	public ShrineBlock(Properties properties) {
		super(properties);
		registerDefaultState(stateDefinition.any().setValue(PART, 0).setValue(CHARGE, 0));
	}

	/** What Domains see of the shrine: complete when all three parts stand. */
	public static DomainStructure structure(Block shrine) {
		return new DomainStructure() {
			@Override
			public Identifier id() {
				return STRUCTURE_ID;
			}

			@Override
			public boolean isComplete(ServerLevel level, BlockPos pos) {
				for (int part = 0; part < HEIGHT; part++) {
					BlockState state = level.getBlockState(pos.above(part));
					if (!state.is(shrine) || state.getValue(PART) != part) {
						return false;
					}
				}
				return true;
			}
		};
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(PART, CHARGE);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPES[state.getValue(PART)];
	}

	@Override
	public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockPos base = context.getClickedPos();
		Level level = context.getLevel();
		for (int part = 1; part < HEIGHT; part++) {
			BlockPos above = base.above(part);
			if (level.isOutsideBuildHeight(above) || !level.getBlockState(above).canBeReplaced(context)) {
				return null;
			}
		}
		return defaultBlockState();
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity by, ItemStack stack) {
		for (int part = 1; part < HEIGHT; part++) {
			level.setBlockAndUpdate(pos.above(part), state.setValue(PART, part));
		}
	}

	/** A part without its neighbour goes. */
	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos,
			Direction direction, BlockPos neighbourPos, BlockState neighbour, RandomSource random) {
		int part = state.getValue(PART);
		boolean needed = direction == Direction.UP && part < HEIGHT - 1 || direction == Direction.DOWN && part > 0;
		if (needed && (!neighbour.is(this)
				|| neighbour.getValue(PART) != part + (direction == Direction.UP ? 1 : -1))) {
			return net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
		}
		return super.updateShape(state, level, ticks, pos, direction, neighbourPos, neighbour, random);
	}

	/** Only the base drops the item, so breaking a higher part breaks the base properly. */
	@Override
	public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
		int part = state.getValue(PART);
		if (!level.isClientSide() && part > 0) {
			BlockPos base = pos.below(part);
			if (level.getBlockState(base).is(this)) {
				level.destroyBlock(base, !player.hasInfiniteMaterials(), player);
			}
		}
		return super.playerWillDestroy(level, pos, state, player);
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
			InteractionHand hand, BlockHitResult hit) {
		if (stack.is(dev.grimm.tides.content.TidesContent.ASH_OF_MENDING)) {
			return mend(stack, state, level, pos, player);
		}
		if (!(stack.getItem() instanceof TotemItem)) {
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}
		if (player instanceof ServerPlayer serverPlayer) {
			BlockPos base = pos.below(state.getValue(PART));
			var result = DomainService.place(serverPlayer, base, STRUCTURE_ID, stack);
			int seconds = DomainService.chargeTicks() / 20;
			serverPlayer.sendOverlayMessage(Component.translatable("message.tides.shrine."
					+ result.name().toLowerCase(java.util.Locale.ROOT),
					String.format("%d:%02d", seconds / 60, seconds % 60)));
			DomainService.refresh(serverPlayer.level(), base);
		}
		return InteractionResult.SUCCESS;
	}

	/** Ash of Mending, used on the shrine that holds your own Totem, closes one wound. */
	private static InteractionResult mend(ItemStack ash, BlockState state, Level level, BlockPos pos, Player player) {
		if (!(player instanceof ServerPlayer serverPlayer)) {
			return InteractionResult.SUCCESS;
		}
		BlockPos base = pos.below(state.getValue(PART));
		Domain domain = DomainService.at(DomainService.storage(serverPlayer.level().getServer()),
				serverPlayer.level(), base).orElse(null);
		String problem = domain == null || domain.held().isEmpty() ? "empty"
				: !domain.placer().equals(player.getUUID()) ? "not_yours"
				: dev.grimm.tides.patron.Wounds.get(player) <= 0 ? "no_wounds" : null;
		if (problem != null) {
			serverPlayer.sendOverlayMessage(Component.translatable("message.tides.mend." + problem));
			return InteractionResult.SUCCESS;
		}
		dev.grimm.tides.patron.Wounds.mend(serverPlayer);
		ash.consume(1, player);
		dev.grimm.tides.vfx.Vfx.playAt(TidesSMP.id("common/mending"), serverPlayer.level(),
				net.minecraft.world.phys.Vec3.atBottomCenterOf(base), net.minecraft.world.phys.Vec3.atBottomCenterOf(base));
		serverPlayer.sendOverlayMessage(Component.translatable("message.tides.mend.done",
				dev.grimm.tides.patron.Wounds.get(player)));
		return InteractionResult.SUCCESS;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
			BlockHitResult hit) {
		if (player instanceof ServerPlayer serverPlayer) {
			BlockPos base = pos.below(state.getValue(PART));
			if (serverPlayer.isShiftKeyDown()) {
				ItemStack totem = DomainService.retrieve(serverPlayer, base);
				if (!totem.isEmpty()) {
					if (!serverPlayer.getInventory().add(totem)) {
						Block.popResource(level, base.above(HEIGHT), totem);
					}
					serverPlayer.sendOverlayMessage(Component.translatable("message.tides.shrine.taken"));
					DomainService.refresh(serverPlayer.level(), base);
					return InteractionResult.SUCCESS;
				}
			}
			serverPlayer.sendOverlayMessage(describe(serverPlayer, base));
		}
		return InteractionResult.SUCCESS;
	}

	private static Component describe(ServerPlayer player, BlockPos base) {
		ServerLevel level = player.level();
		Domain domain = DomainService.at(DomainService.storage(level.getServer()), level, base).orElse(null);
		if (domain == null) {
			return Component.translatable("message.tides.shrine.empty");
		}
		boolean yours = domain.placer().equals(player.getUUID());
		if (domain.established()) {
			return Component.translatable(domain.held().isEmpty() ? "message.tides.shrine.established"
					: yours ? "message.tides.shrine.ready" : "message.tides.shrine.held");
		}
		int left = (DomainService.chargeTicks() - DomainService.progress(level.getServer(), domain.totemId()) + 19) / 20;
		return Component.translatable("message.tides.shrine.charging",
				String.format("%d:%02d", left / 60, left % 60));
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return state.getValue(PART) == 0 ? new ShrineBlockEntity(pos, state) : null;
	}
}
