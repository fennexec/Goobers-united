package dev.malady.treatment;

import com.mojang.serialization.Codec;
import dev.malady.Malady;
import dev.malady.food.MaladyItems;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Unit;
import net.minecraft.world.item.ItemStack;

/** What a medical item has only for a while: sterility until it is used, coldness and freshness until a time. */
public final class Kept {
	/** From a sterilizer. Lost with the first use. */
	public static final DataComponentType<Unit> STERILE = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, Malady.id("sterile"),
			DataComponentType.<Unit>builder().persistent(Unit.CODEC).networkSynchronized(StreamCodec.unit(Unit.INSTANCE)).build());
	/** The game time until which blood is fresh or a cold pack cold. So it needs no ticking, wherever it lies. */
	public static final DataComponentType<Long> UNTIL = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, Malady.id("keeps_until"),
			DataComponentType.<Long>builder().persistent(Codec.LONG).networkSynchronized(ByteBufCodecs.VAR_LONG).build());

	/** Outside a fridge: ten minutes, and five. */
	public static final int BLOOD_TICKS = 12_000;
	public static final int COLD_TICKS = 6_000;
	/** A cold pack is cold after half a minute in the fridge. */
	private static final int CHILLS_FASTER = 10;

	private Kept() {
	}

	/** Loads this class in time. */
	public static void register() {
	}

	/** Ticks that it still keeps. */
	public static long left(ItemStack stack, long now) {
		return Math.max(0, stack.getOrDefault(UNTIL, 0L) - now);
	}

	/** Whether it is blood that can be given. */
	public static boolean fresh(ItemStack stack, long now) {
		return stack.is(MaladyItems.BLOOD_BAG) && left(stack, now) > 0;
	}

	/** Some ticks in the cold: blood does not age, and a cold pack gets colder. Tells whether that changed anything. */
	public static boolean chill(ItemStack stack, long now, int ticks) {
		if (fresh(stack, now)) {
			stack.set(UNTIL, Math.min(now + BLOOD_TICKS, now + left(stack, now) + ticks));
			return true;
		}
		if (stack.is(MaladyItems.COLD_PACK)) {
			stack.set(UNTIL, Math.min(now + COLD_TICKS, now + left(stack, now) + ticks * CHILLS_FASTER));
			return true;
		}
		return false;
	}
}
