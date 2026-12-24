package dev.malady.treatment;

import com.mojang.serialization.Codec;
import dev.malady.Malady;
import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** A pack of pills. One is taken at a time, and stays in the blood for some minutes. */
public final class Medicine extends Item {
	public static final int PILLS = 8;
	/** How many are left in a pack. */
	private static final DataComponentType<Integer> LEFT = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, Malady.id("pills"),
			DataComponentType.<Integer>builder().persistent(Codec.intRange(1, PILLS)).networkSynchronized(ByteBufCodecs.VAR_INT).build());

	private static final SoundEvent SWALLOW = Registry.register(BuiltInRegistries.SOUND_EVENT, Malady.id("swallow_pill"),
			SoundEvent.createVariableRangeEvent(Malady.id("swallow_pill")));

	private final BodyStat stat;
	private final float amount;
	private final boolean jar;

	/**
	 * @param amount of the stat from one pill
	 * @param jar    that rattles, or a card from which they are pressed
	 */
	public Medicine(Properties properties, BodyStat stat, float amount, boolean jar) {
		super(properties.stacksTo(1).component(LEFT, PILLS));
		this.stat = stat;
		this.amount = amount;
		this.jar = jar;
	}

	public static int left(ItemStack stack) {
		return stack.getOrDefault(LEFT, PILLS);
	}

	@Override
	public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
		if (entity instanceof ServerPlayer player) {
			Bodies.update(player, body -> body.add(stat, amount));
		}
		int left = left(stack) - (entity.hasInfiniteMaterials() ? 0 : 1);
		if (left <= 0) {
			return super.finishUsingItem(stack, level, entity);
		}
		super.finishUsingItem(stack.copy(), level, entity); // all that belongs to it, but the pack stays
		stack.set(LEFT, left);
		return stack;
	}

	/** The sounds of what is seen, see Holding. */
	@Override
	public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
		int ticks = getUseDuration(stack, entity) - remaining;
		if (jar && (ticks == 1 || ticks == 4)) {
			entity.playSound(SoundEvents.BUNDLE_INSERT, 0.6f, 1.5f);
		} else if (ticks == 13) { // it falls into the hand
			entity.playSound(jar ? SoundEvents.BUNDLE_REMOVE_ONE : SoundEvents.TRIPWIRE_CLICK_ON, jar ? 0.6f : 0.3f, 1.7f);
		} else if (ticks == 28) {
			entity.playSound(SWALLOW, 0.5f, 0.95f + 0.1f * entity.getRandom().nextFloat());
		}
	}

	@Override
	public boolean isBarVisible(ItemStack stack) {
		return left(stack) < PILLS;
	}

	@Override
	public int getBarWidth(ItemStack stack) {
		return Math.round(13f * left(stack) / PILLS);
	}

	@Override
	public int getBarColor(ItemStack stack) {
		return 0xE8E4DA;
	}

	/** One pill less is no other item in the hand. */
	@Override
	public boolean allowComponentsUpdateAnimation(Player player, InteractionHand hand, ItemStack before, ItemStack after) {
		return false;
	}
}
