package dev.malady.water;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.malady.Malady;
import dev.malady.food.MaladyItems;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import org.jetbrains.annotations.Nullable;

/**
 * Water that something holds.
 *
 * @param drinks as many bottles
 * @param clean  boiled or filtered; other water can make ill
 */
public record Water(int drinks, boolean clean) {
	/** A bucket, in bottles. */
	public static final int BUCKET = 3;

	public static final Codec<Water> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.intRange(1, 64).fieldOf("drinks").forGetter(Water::drinks), Codec.BOOL.fieldOf("clean").forGetter(Water::clean)).apply(instance, Water::new));
	public static final StreamCodec<ByteBuf, Water> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Water::drinks, ByteBufCodecs.BOOL, Water::clean, Water::new);

	/** In waterskins, canteens and buckets of clean water. Empty ones have none. */
	public static final DataComponentType<Water> COMPONENT = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, Malady.id("water"),
			DataComponentType.<Water>builder().persistent(CODEC).networkSynchronized(STREAM_CODEC).build());

	/** The water in an item, bottles and buckets too, or null. */
	@Nullable
	public static Water of(ItemStack stack) {
		Water water = stack.get(COMPONENT);
		if (water != null) {
			return water;
		}
		if (stack.is(MaladyItems.CLEAN_WATER_BOTTLE)) {
			return new Water(1, true);
		}
		if (stack.is(Items.POTION) && stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY).is(Potions.WATER)) {
			return new Water(1, false);
		}
		return stack.is(Items.WATER_BUCKET) ? new Water(BUCKET, false) : null;
	}
}
