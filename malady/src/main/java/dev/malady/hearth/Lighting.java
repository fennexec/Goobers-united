package dev.malady.hearth;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.function.BooleanSupplier;

/** Making fire: with flint and steel, a fire charge, or by drilling with a stick. */
final class Lighting {
	private static final float LUCK = 0.6f;
	private static final float LUCK_IN_RAIN = 0.15f;

	private Lighting() {
	}

	static boolean lights(ItemStack stack) {
		return stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.FIRE_CHARGE) || stack.is(Items.STICK);
	}

	/**
	 * @param ready whether it can burn, asked again after the drilling
	 * @param light sets it on fire
	 */
	static void light(ServerPlayer player, ItemStack stack, BlockPos pos, double height, BooleanSupplier ready, Runnable light) {
		ServerLevel level = player.level();
		if (!stack.is(Items.STICK)) {
			boolean flint = stack.is(Items.FLINT_AND_STEEL);
			Vec3 at = Vec3.atBottomCenterOf(pos).add(0, height, 0);
			Work.start(player, Work.Kind.STRIKE, pos, () -> {
				if (!ready.getAsBoolean()) {
					return;
				}
				level.playSound(null, pos, flint ? SoundEvents.FLINTANDSTEEL_USE : SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 1, 1);
				if (flint) {
					player.getMainHandItem().hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
				} else {
					player.getMainHandItem().consume(1, player);
				}
				light.run();
				Hearths.stir(level, at, true, false);
			}, time -> {
				if (flint && (time == 5 || time == 11)) { // it takes a few strikes
					level.playSound(null, pos, SoundEvents.FLINTANDSTEEL_USE, SoundSource.BLOCKS, 0.7f, 1.3f);
					level.sendParticles(Hearths.SPARK, at.x, at.y + 0.1, at.z, 5, 0.08, 0.05, 0.08, 0.02);
				}
			});
			return;
		}
		Work.start(player, Work.Kind.DRILL, pos, () -> {
			if (!ready.getAsBoolean()) {
				return;
			}
			player.getMainHandItem().consume(1, player);
			if (player.getRandom().nextFloat() < (level.isRainingAt(pos.above()) ? LUCK_IN_RAIN : LUCK)) {
				level.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.4f, 1.4f);
				light.run();
				Hearths.stir(level, Vec3.atBottomCenterOf(pos).add(0, height, 0), true, false);
			} else {
				tell(player, "malady.fire.failed");
				level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.3f, 1.6f);
			}
		}, time -> {
			if (time % 5 == 0) {
				level.playSound(null, pos, SoundEvents.AXE_STRIP, SoundSource.PLAYERS, 0.25f, 1.3f + time / 200f);
			}
			if (time > 35 && time % 4 == 0) {
				level.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + height, pos.getZ() + 0.5, 1 + time / 30, 0.05, 0.02, 0.05, 0.005);
			}
		});
	}

	static void tell(ServerPlayer player, String key) {
		player.displayClientMessage(Component.translatable(key), true);
	}
}
