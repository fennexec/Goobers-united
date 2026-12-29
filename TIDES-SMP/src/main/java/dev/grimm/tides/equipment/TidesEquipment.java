package dev.grimm.tides.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * The Frames in one player's Frame slots. Treat the stacks as read-only and replace the whole record
 * through {@link EquipmentService}, so that changes are saved and synchronised.
 *
 * <p>Frames are keyed by Frame slot ID, so registering more slots keeps existing contents.</p>
 */
public record TidesEquipment(Map<Identifier, ItemStack> frames) {

	public static final TidesEquipment EMPTY = new TidesEquipment(Map.of());

	public static final Codec<TidesEquipment> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.unboundedMap(Identifier.CODEC, ItemStack.CODEC).optionalFieldOf("frames", Map.of())
					.forGetter(TidesEquipment::frames)
	).apply(instance, TidesEquipment::new));

	public static final StreamCodec<RegistryFriendlyByteBuf, TidesEquipment> STREAM_CODEC =
			ByteBufCodecs.map(HashMap::new, Identifier.STREAM_CODEC, ItemStack.OPTIONAL_STREAM_CODEC)
					.map(TidesEquipment::new, equipment -> new HashMap<>(equipment.frames()));

	public ItemStack frame(Identifier id) {
		return frames.getOrDefault(id, ItemStack.EMPTY);
	}

	public TidesEquipment withFrame(Identifier id, ItemStack stack) {
		Map<Identifier, ItemStack> changed = new HashMap<>(frames);
		if (stack.isEmpty()) {
			changed.remove(id);
		} else {
			changed.put(id, stack);
		}
		return new TidesEquipment(Map.copyOf(changed));
	}
}
