package dev.malady.treatment;

import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Ground herbs in a leaf, eaten at once. */
public final class Remedy extends Item {
	private static final float HEALTHY = 37;

	private final BodyStat stat;
	private final float amount;
	private final float cools;

	/**
	 * @param amount of the stat
	 * @param cools  a body that is too warm, by so many degrees
	 */
	public Remedy(Properties properties, BodyStat stat, float amount, float cools) {
		super(properties);
		this.stat = stat;
		this.amount = amount;
		this.cools = cools;
	}

	@Override
	public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
		if (entity instanceof ServerPlayer player) {
			Bodies.update(player, body -> {
				float warm = body.get(BodyStat.TEMPERATURE);
				return body.add(stat, amount).with(BodyStat.TEMPERATURE, warm > HEALTHY ? Math.max(HEALTHY, warm - cools) : warm);
			});
		}
		return super.finishUsingItem(stack, level, entity);
	}

	/** The sounds of what is seen, see Holding. */
	@Override
	public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
		int ticks = getUseDuration(stack, entity) - remaining;
		if (ticks == 4) {
			entity.playSound(SoundEvents.AZALEA_LEAVES_HIT, 0.5f, 1.3f);
		} else if (ticks == 20 || ticks == 25) {
			entity.playSound(SoundEvents.HONEY_BLOCK_STEP, 0.35f, 1.4f);
		} else if (ticks == 31) {
			entity.playSound(Medicine.SWALLOW, 0.5f, 0.95f + 0.1f * entity.getRandom().nextFloat());
		}
	}
}
