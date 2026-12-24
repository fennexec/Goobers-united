package dev.malady.wear;

import com.mojang.serialization.Codec;
import dev.malady.Malady;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;

/** What someone wears, by the ids of the slots. A slot whose mod is gone keeps its item until the mod is back. Its stacks are never changed. */
record Worn(Map<ResourceLocation, ItemStack> items) {
	static final Worn NOTHING = new Worn(Map.of());

	/** An item that is gone does not take the others with it. */
	static final Codec<Worn> CODEC = Codec.unboundedMap(ResourceLocation.CODEC, ItemStack.CODEC)
			.promotePartial(error -> LoggerFactory.getLogger(Malady.ID).warn("Something worn is lost: {}", error)).xmap(Worn::new, Worn::items);
	static final StreamCodec<RegistryFriendlyByteBuf, Worn> STREAM_CODEC =
			ByteBufCodecs.<RegistryFriendlyByteBuf, ResourceLocation, ItemStack, Map<ResourceLocation, ItemStack>>map(HashMap::new, ResourceLocation.STREAM_CODEC, ItemStack.STREAM_CODEC)
					.map(Worn::new, Worn::items);

	Worn {
		items = Map.copyOf(items);
	}

	ItemStack get(WearSlot slot) {
		return items.getOrDefault(slot.id(), ItemStack.EMPTY);
	}

	Worn with(WearSlot slot, ItemStack stack) {
		Map<ResourceLocation, ItemStack> next = new HashMap<>(items);
		if (stack.isEmpty()) {
			next.remove(slot.id());
		} else {
			next.put(slot.id(), stack.copy());
		}
		return new Worn(next);
	}
}
