package dev.malady.herbs;

import com.mojang.serialization.MapCodec;
import dev.malady.hearth.Hearths;
import dev.malady.hearth.Work;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** A bowl of stone. Three herbs go in by hand, are pounded and ground with the pestle, and come out as two remedies. */
public final class Mortar extends BaseEntityBlock {
	private static final MapCodec<Mortar> CODEC = simpleCodec(Mortar::new);
	private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 7, 14);
	public static final int HERBS = 3;
	private static final int REMEDIES = 2;
	/** How fine it can get, and how long each step takes. The work is not lost when one is disturbed. */
	public static final int FINE = 4;
	private static final int STEP = Work.Kind.GRIND.effect / FINE;
	/** The pestle falls every so many ticks, and after that goes around, as it is seen: see the client's Pestle. */
	public static final int BEAT = 9;
	public static final int BEATS = 4;
	public static final int ROUND = 11;
	/** The hands have to get there. */
	private static final double REACH = 2.2;

	Mortar(Properties properties) {
		super(properties);
	}

	public static final class Entity extends BlockEntity {
		private Herb herb;
		private int count;
		private int ground;

		public Entity(BlockPos pos, BlockState state) {
			super(Herbs.MORTAR_ENTITY, pos, state);
		}

		/** What is in it, or null. */
		@Nullable
		public Herb herb() {
			return herb;
		}

		public int count() {
			return count;
		}

		/** 0 whole herbs, {@link #FINE} a paste. */
		public int ground() {
			return ground;
		}

		public boolean done() {
			return ground >= FINE;
		}

		private void set(@Nullable Herb herb, int count, int ground) {
			this.herb = count == 0 ? null : herb;
			this.count = count;
			this.ground = count == 0 ? 0 : ground;
			setChanged();
			level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), UPDATE_CLIENTS);
		}

		/** All that is in it, as it could be taken out. */
		private ItemStack content() {
			return herb == null ? ItemStack.EMPTY : done() ? new ItemStack(herb.remedy(), REMEDIES) : new ItemStack(herb.plant(), count);
		}

		@Override
		protected void saveAdditional(ValueOutput output) {
			super.saveAdditional(output);
			if (herb != null) {
				output.store("herb", Herb.CODEC, herb);
				output.putInt("count", count);
				output.putInt("ground", ground);
			}
		}

		@Override
		protected void loadAdditional(ValueInput input) {
			super.loadAdditional(input);
			herb = input.read("herb", Herb.CODEC).orElse(null);
			count = herb == null ? 0 : Math.clamp(input.getIntOr("count", 1), 1, HERBS);
			ground = herb == null ? 0 : Math.clamp(input.getIntOr("ground", 0), 0, FINE);
		}

		@Override
		public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
			return saveCustomOnly(registries);
		}

		@Override
		public Packet<ClientGamePacketListener> getUpdatePacket() {
			return ClientboundBlockEntityDataPacket.create(this);
		}

		@Override
		public void preRemoveSideEffects(BlockPos pos, BlockState state) {
			super.preRemoveSideEffects(pos, state);
			if (level != null) {
				Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), content());
			}
		}
	}

	private static InteractionResult tell(Player player, String what, Object... with) {
		if (player instanceof ServerPlayer) {
			player.displayClientMessage(Component.translatable("malady.mortar." + what, with), true);
		}
		return InteractionResult.SUCCESS;
	}

	/** Whether the hands get there; says so if not. */
	private static boolean near(ServerPlayer player, BlockPos pos) {
		double x = player.getX() - pos.getX() - 0.5;
		double z = player.getZ() - pos.getZ() - 0.5;
		if (x * x + z * z <= REACH * REACH) {
			return true;
		}
		tell(player, "closer");
		return false;
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player user, InteractionHand hand, BlockHitResult hit) {
		if (!(level.getBlockEntity(pos) instanceof Entity mortar)) {
			return InteractionResult.PASS;
		}
		for (Herb each : Herb.values()) { // whoever still holds the button after taking it out does not eat it at once
			if (stack.is(each.remedy())) {
				return InteractionResult.CONSUME;
			}
		}
		Herb herb = Herb.of(stack);
		if (herb == null) {
			return InteractionResult.TRY_WITH_EMPTY_HAND;
		}
		if (hand != InteractionHand.MAIN_HAND) {
			return InteractionResult.PASS;
		}
		if (mortar.done()) {
			return tell(user, "ground");
		}
		if (mortar.herb != null && mortar.herb != herb) {
			return tell(user, "other");
		}
		if (mortar.count >= HERBS) {
			return tell(user, "full");
		}
		if (user instanceof ServerPlayer player && near(player, pos)) {
			Work.start(player, Work.Kind.PUT, pos, () -> {
				ItemStack held = player.getMainHandItem();
				if (mortar.isRemoved() || Herb.of(held) != herb || mortar.count >= HERBS || mortar.herb != null && mortar.herb != herb) {
					return;
				}
				held.consume(1, player);
				mortar.set(herb, mortar.count + 1, 0);
				level.playSound(null, pos, SoundEvents.AZALEA_LEAVES_PLACE, SoundSource.BLOCKS, 0.6f, 1.2f + 0.1f * mortar.count);
				tell(player, "more", mortar.count);
			});
		}
		return InteractionResult.SUCCESS;
	}

	/** An empty hand grinds, or takes out what is in it. */
	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player user, BlockHitResult hit) {
		if (!user.getMainHandItem().isEmpty() || !(level.getBlockEntity(pos) instanceof Entity mortar) || mortar.herb == null) {
			return InteractionResult.PASS;
		}
		boolean takes = mortar.done() || user.isShiftKeyDown();
		if (!takes && mortar.count < HERBS) {
			return tell(user, "more", mortar.count);
		}
		if (!(user instanceof ServerPlayer player) || !near(player, pos)) {
			return InteractionResult.SUCCESS;
		}
		if (takes) {
			Work.start(player, Work.Kind.SCOOP, pos, () -> {
				if (!mortar.isRemoved() && mortar.herb != null) {
					ItemStack content = mortar.content();
					level.playSound(null, pos, mortar.done() ? SoundEvents.HONEY_BLOCK_STEP : SoundEvents.AZALEA_LEAVES_HIT, SoundSource.BLOCKS, 0.6f, 1.2f);
					mortar.set(null, 0, 0);
					Hearths.give(player, content);
				}
			});
		} else if (!busy(level, pos)) {
			Work.start(player, Work.Kind.GRIND, pos, () -> grind(player, mortar, STEP * FINE), ticks -> grind(player, mortar, ticks));
		}
		return InteractionResult.SUCCESS;
	}

	/** There is only one pestle. */
	private static boolean busy(Level level, BlockPos pos) {
		return level.players().stream().map(Work::of).anyMatch(doing -> doing != null && doing.kind() == Work.Kind.GRIND && doing.at().equals(pos));
	}

	private static void grind(ServerPlayer player, Entity mortar, int ticks) {
		if (mortar.isRemoved() || mortar.count < HERBS || mortar.done()) {
			Work.stop(player);
			return;
		}
		ServerLevel level = player.level();
		BlockPos pos = mortar.getBlockPos();
		boolean pounds = ticks <= BEAT * BEATS;
		if (ticks > 0 && (pounds ? ticks % BEAT == 0 : (ticks - BEAT * BEATS) % ROUND == 1)) {
			level.playSound(null, pos, pounds ? Herbs.POUND : Herbs.GRIND, SoundSource.BLOCKS, 0.7f, 0.95f + 0.1f * level.random.nextFloat());
			level.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(mortar.herb.plant())), pos.getX() + 0.5, pos.getY() + 0.4, pos.getZ() + 0.5,
					pounds ? 5 : 2, 0.08, 0.03, 0.08, pounds ? 0.05 : 0.02);
		}
		if (ticks > 0 && ticks % STEP == 0) {
			mortar.set(mortar.herb, mortar.count, mortar.ground + 1);
			if (mortar.done()) {
				level.playSound(null, pos, SoundEvents.HONEY_BLOCK_PLACE, SoundSource.BLOCKS, 0.4f, 1.3f);
				if (ticks < Work.Kind.GRIND.effect) { // some of it had been done before
					Work.stop(player);
				}
			}
		}
	}

	@Override
	protected MapCodec<Mortar> codec() {
		return CODEC;
	}

	@Override
	protected RenderShape getRenderShape(BlockState state) {
		return RenderShape.MODEL;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	protected boolean isPathfindable(BlockState state, PathComputationType type) {
		return false;
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new Entity(pos, state);
	}
}
