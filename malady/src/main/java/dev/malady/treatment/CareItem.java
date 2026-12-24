package dev.malady.treatment;

import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.food.MaladyItems;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;

/** Used on the whole body rather than on a wound, by holding use for some seconds: on the player one looks at, else on oneself. */
public final class CareItem extends Item {
	/** Blood in a bag, %. */
	static final float BAG = 20;
	/** With less than this nobody gives blood. */
	private static final float DONOR = 80;
	private static final float COOLS = 0.8f;
	private static final float DULLS = 15;
	private static final double REACH = 3.5;

	/** What an item does. */
	public enum Use {
		/** An empty bag: takes blood. */
		DRAW,
		/** A full one: gives it. */
		GIVE,
		/** Cools fever and overheating, and dulls pain. */
		COOL
	}

	private final Use use;

	public CareItem(Properties properties, Use use) {
		super(properties);
		this.use = use;
	}

	/** The player someone looks at, or themself. */
	public static Player patient(LivingEntity user) {
		return ProjectileUtil.getHitResultOnViewVector(user, entity -> entity instanceof Player other && !other.isSpectator(), REACH) instanceof EntityHitResult hit
				&& hit.getEntity() instanceof Player other ? other : (Player) user;
	}

	/** Why it would not work now, or null. */
	private String problem(ItemStack stack, Player patient, long now) {
		return switch (use) {
			case DRAW -> Bodies.get(patient).get(BodyStat.BLOOD) < DONOR ? "malady.blood.donor_weak" : null;
			case GIVE -> Bodies.get(patient).get(BodyStat.BLOOD) > 98 ? "malady.blood.enough" : null;
			case COOL -> Kept.left(stack, now) == 0 ? "malady.cold_pack.warm" : null;
		};
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		String problem = problem(player.getItemInHand(hand), patient(player), level.getGameTime());
		if (problem != null) {
			if (!level.isClientSide()) {
				player.displayClientMessage(Component.translatable(problem), true);
			}
			return InteractionResult.FAIL;
		}
		player.startUsingItem(hand);
		return InteractionResult.CONSUME;
	}

	@Override
	public int getUseDuration(ItemStack stack, LivingEntity entity) {
		return use == Use.COOL ? 40 : 80;
	}

	/** Moved by Holding. */
	@Override
	public ItemUseAnimation getUseAnimation(ItemStack stack) {
		return ItemUseAnimation.NONE;
	}

	@Override
	public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
		int ticks = getUseDuration(stack, entity) - remaining;
		if (ticks == 8) {
			entity.playSound(use == Use.COOL ? SoundEvents.SNOW_STEP : SoundEvents.ARMOR_EQUIP_LEATHER.value(), 0.5f, 1.2f);
		} else if (use != Use.COOL && ticks > 15 && ticks % 14 == 0) {
			entity.playSound(SoundEvents.BOTTLE_FILL, 0.12f, 0.6f);
		}
	}

	@Override
	public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
		if (!(entity instanceof ServerPlayer player) || !(patient(player) instanceof ServerPlayer patient) || problem(stack, patient, level.getGameTime()) != null) {
			return stack;
		}
		switch (use) {
			case DRAW -> {
				Bodies.update(patient, body -> body.add(BodyStat.BLOOD, -BAG));
				ItemStack bag = new ItemStack(MaladyItems.BLOOD_BAG);
				bag.set(Kept.UNTIL, level.getGameTime() + Kept.BLOOD_TICKS);
				return ItemUtils.createFilledResult(stack, player, bag, false);
			}
			case GIVE -> {
				boolean fresh = Kept.fresh(stack, level.getGameTime());
				Bodies.update(patient, body -> fresh ? body.add(BodyStat.BLOOD, BAG) : body.add(BodyStat.BLOOD, BAG / 2).add(BodyStat.VITALITY, -30));
				if (!fresh) {
					patient.displayClientMessage(Component.translatable("malady.blood.was_spoiled"), true);
				}
				stack.consume(1, player);
			}
			case COOL -> {
				// It takes away a fever, but makes nobody cold
				Bodies.update(patient, body -> body.with(BodyStat.TEMPERATURE, Math.min(body.get(BodyStat.TEMPERATURE), Math.max(36.8f, body.get(BodyStat.TEMPERATURE) - COOLS)))
						.add(BodyStat.PAIN_RELIEF, DULLS));
				level.playSound(null, patient.blockPosition(), SoundEvents.SNOW_HIT, SoundSource.PLAYERS, 0.6f, 1.2f);
				if (!player.hasInfiniteMaterials()) {
					stack.remove(Kept.UNTIL);
				}
			}
		}
		return stack;
	}

	/** Getting colder in a hand is no other item. */
	@Override
	public boolean allowComponentsUpdateAnimation(Player player, InteractionHand hand, ItemStack before, ItemStack after) {
		return false;
	}
}
