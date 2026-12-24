package dev.malady.hearth;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Makes a fireplace out of a block of stone or concrete, and chimneys out of those over it. Sneaking, it takes them apart again. */
public final class Trowel extends Item {
	public Trowel(Properties properties) {
		super(properties.durability(96));
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		Level level = context.getLevel();
		BlockPos pos = context.getClickedPos();
		Player user = context.getPlayer();
		Direction side = context.getClickedFace();
		if (user == null || context.getHand() != InteractionHand.MAIN_HAND || !level.mayInteract(user, pos) || !user.mayUseItemAt(pos, side, context.getItemInHand())) {
			return InteractionResult.PASS;
		}
		BlockState state = level.getBlockState(pos);
		if (state.is(Hearths.FIREPLACE) && !user.isShiftKeyDown()) {
			return behind(level, pos, state, user);
		}
		boolean made = state.getBlock() instanceof Masonry;
		if (made ? !user.isShiftKeyDown() : !state.is(Masonry.MATERIALS)) {
			return InteractionResult.PASS;
		}
		boolean chimney = level.getBlockState(pos.below()).getBlock() instanceof Masonry || Direction.Plane.HORIZONTAL.stream().anyMatch(way -> {
			BlockState beside = level.getBlockState(pos.relative(way));
			return beside.is(Hearths.FIREPLACE) && beside.getValue(Fireplace.FACING) == way; // it has its back to this one
		});
		if (!made && !chimney && side.getAxis().isVertical()) {
			if (user instanceof ServerPlayer player) {
				Lighting.tell(player, "malady.trowel.side");
			}
			return InteractionResult.SUCCESS;
		}
		if (user instanceof ServerPlayer player) {
			BlockState look = made ? Masonry.material(level, pos) : state;
			Work.start(player, Work.Kind.MASON, pos, () -> {
				if (level.getBlockState(pos) != state) {
					return;
				}
				player.getMainHandItem().hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
				tap((ServerLevel) level, pos, side, look, 25);
				if (made) {
					undo(player, pos, context.getClickLocation());
				} else {
					make(level, pos, state, chimney, side);
				}
			}, time -> {
				if (time % 9 == 5) {
					tap((ServerLevel) level, pos, side, look, 7);
				}
			});
		}
		return InteractionResult.SUCCESS;
	}

	/** From the front, one after another: the block behind a fireplace becomes its chimney, then those over that one. */
	private static InteractionResult behind(Level level, BlockPos pos, BlockState state, Player user) {
		if (!(user instanceof ServerPlayer player)) {
			return InteractionResult.SUCCESS;
		}
		BlockPos.MutableBlockPos next = pos.mutable().move(state.getValue(Fireplace.FACING).getOpposite());
		while (level.getBlockState(next).is(Hearths.CHIMNEY)) {
			next.move(Direction.UP);
		}
		BlockPos at = next.immutable();
		BlockState material = level.getBlockState(at);
		if (!material.is(Masonry.MATERIALS) || !level.mayInteract(user, at) || at.getY() - pos.getY() > 5) {
			Lighting.tell(player, "malady.trowel.behind");
			return InteractionResult.SUCCESS;
		}
		Direction front = state.getValue(Fireplace.FACING);
		BlockState look = Masonry.material(level, pos);
		Work.start(player, Work.Kind.MASON, pos, () -> {
			if (level.getBlockState(at) == material && level.getBlockState(pos).is(Hearths.FIREPLACE)) {
				player.getMainHandItem().hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
				tap((ServerLevel) level, pos, front, look, 25);
				make(level, at, material, true, front);
			}
		}, time -> {
			if (time % 9 == 5) {
				tap((ServerLevel) level, pos, front, look, 7);
			}
		});
		return InteractionResult.SUCCESS;
	}

	private static void make(Level level, BlockPos pos, BlockState material, boolean chimney, Direction side) {
		if (chimney) {
			level.setBlockAndUpdate(pos, Hearths.CHIMNEY.defaultBlockState().setValue(Chimney.TOP, !level.getBlockState(pos.above()).is(Hearths.CHIMNEY)));
		} else {
			level.setBlockAndUpdate(pos, Hearths.FIREPLACE.defaultBlockState().setValue(Fireplace.FACING, side));
		}
		if (level.getBlockEntity(pos) instanceof Masonry.Entity made) {
			made.make(material);
		}
		if (!chimney) {
			Fireplace.join(level, pos, side);
		}
	}

	private static void undo(ServerPlayer player, BlockPos pos, Vec3 at) {
		if (player.level().getBlockEntity(pos) instanceof Chimney.Entity chimney) {
			player.level().setBlockAndUpdate(pos, chimney.material());
		} else {
			Fireplace.undo(player, pos, at);
		}
	}

	private static void tap(ServerLevel level, BlockPos pos, Direction side, BlockState material, int chips) {
		level.playSound(null, pos, material.getSoundType().getHitSound(), SoundSource.BLOCKS, 0.9f, 1.1f + 0.3f * level.random.nextFloat());
		Vec3 at = Vec3.atCenterOf(pos).add(new Vec3(side.getUnitVec3i()).scale(0.55));
		level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, material), at.x, at.y, at.z, chips, 0.15, 0.15, 0.15, 0.05);
		level.sendParticles(ParticleTypes.DUST_PLUME, at.x, at.y, at.z, chips / 6, 0.15, 0.15, 0.15, 0.01);
	}
}
