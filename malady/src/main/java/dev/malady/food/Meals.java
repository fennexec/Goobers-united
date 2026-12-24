package dev.malady.food;

import dev.malady.Malady;
import dev.malady.api.HealthEvents;
import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.needs.Needs;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Eating and drinking, and the memory of the last meals: the same food again and again gives less. */
public final class Meals {
	private static final int REMEMBERED = 8;
	/** Energy above what the body can hold that it still bears. */
	private static final float STOMACH = 25;

	private static final AttachmentType<List<ResourceLocation>> RECENT = AttachmentRegistry.create(Malady.id("recent_meals"), builder -> builder
			.persistent(ResourceLocation.CODEC.listOf())
			.initializer(List::of));

	private Meals() {
	}

	/** Loads this class in time, which registers the attachment. */
	public static void register() {
	}

	/** A player finished eating or drinking something. */
	public static void consumed(ServerPlayer player, ItemStack stack) {
		if (!Needs.active(player)) {
			return;
		}
		HealthEvents.CONSUMED.invoker().consumed(player, stack);
		Nutrition nutrition = Nutrition.of(stack, player.registryAccess()).orElse(null);
		if (nutrition == null) {
			return;
		}
		float share = 1;
		if (nutrition.energy() > 0) {
			share = remember(player, BuiltInRegistries.ITEM.getKey(stack.getItem()));
			if (Bodies.get(player).get(BodyStat.NUTRITION) + nutrition.energy() > 100 + STOMACH) {
				player.addEffect(new MobEffectInstance(MobEffects.NAUSEA, 200));
				share *= 0.25f;
			}
		}
		float part = share;
		Bodies.update(player, body -> body
				.add(BodyStat.HYDRATION, nutrition.water())
				.add(BodyStat.NUTRITION, nutrition.energy() * part)
				.add(BodyStat.PROTEIN, nutrition.protein() * part)
				.add(BodyStat.VITAMINS, nutrition.vitamins() * part)
				.add(BodyStat.CARBOHYDRATES, nutrition.carbohydrates() * part));
		risk(player, nutrition.risk());
	}

	/** One drink of water, as from a bottle. */
	public static void drink(ServerPlayer player, boolean clean) {
		if (Needs.active(player)) {
			Bodies.update(player, body -> body.add(BodyStat.HYDRATION, clean ? 35 : 30));
			risk(player, clean ? 0 : 0.15f);
		}
	}

	/** Food poisoning, with a chance. */
	public static void risk(ServerPlayer player, float chance) {
		if (player.getRandom().nextFloat() < chance) {
			player.addEffect(new MobEffectInstance(MobEffects.HUNGER, 600));
			player.addEffect(new MobEffectInstance(MobEffects.NAUSEA, 200));
		}
	}

	/** Remembers a meal and tells which part of its value it gives: all the first time, less for each one of the last eight. */
	private static float remember(ServerPlayer player, ResourceLocation food) {
		List<ResourceLocation> recent = new ArrayList<>(player.getAttachedOrElse(RECENT, List.of()));
		int before = Collections.frequency(recent, food);
		recent.add(food);
		while (recent.size() > REMEMBERED) {
			recent.removeFirst();
		}
		player.setAttached(RECENT, List.copyOf(recent));
		return Math.max(0.3f, 1 - 0.1f * before);
	}
}
