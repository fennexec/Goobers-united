package dev.grimm.tides.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.grimm.tides.patron.TotemItem;
import dev.grimm.tides.patron.TotemStage;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * The contents of one player's TIDES slots. Treat the stacks as read-only and replace the whole
 * record through {@link EquipmentService}, so that changes are saved and synchronised.
 *
 * <p>Frames are keyed by Frame ID, so registering more Frames keeps existing contents.</p>
 */
public record TidesEquipment(ItemStack totem, ItemStack soul, Map<Identifier, ItemStack> frames) {

	public static final TidesEquipment EMPTY = new TidesEquipment(ItemStack.EMPTY, ItemStack.EMPTY, Map.of());

	public static final Codec<TidesEquipment> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			ItemStack.OPTIONAL_CODEC.optionalFieldOf("totem", ItemStack.EMPTY).forGetter(TidesEquipment::totem),
			ItemStack.OPTIONAL_CODEC.optionalFieldOf("soul", ItemStack.EMPTY).forGetter(TidesEquipment::soul),
			Codec.unboundedMap(Identifier.CODEC, ItemStack.CODEC).optionalFieldOf("frames", Map.of())
					.forGetter(TidesEquipment::frames)
	).apply(instance, TidesEquipment::new));

	public static final StreamCodec<RegistryFriendlyByteBuf, TidesEquipment> STREAM_CODEC = StreamCodec.composite(
			ItemStack.OPTIONAL_STREAM_CODEC, TidesEquipment::totem,
			ItemStack.OPTIONAL_STREAM_CODEC, TidesEquipment::soul,
			ByteBufCodecs.map(HashMap::new, Identifier.STREAM_CODEC, ItemStack.OPTIONAL_STREAM_CODEC),
			equipment -> new HashMap<>(equipment.frames()),
			TidesEquipment::new);

	public ItemStack frame(Identifier id) {
		return frames.getOrDefault(id, ItemStack.EMPTY);
	}

	public TidesEquipment withTotem(ItemStack stack) {
		return new TidesEquipment(stack, soul, frames);
	}

	public TidesEquipment withSoul(ItemStack stack) {
		return new TidesEquipment(totem, stack, frames);
	}

	public TidesEquipment withFrame(Identifier id, ItemStack stack) {
		Map<Identifier, ItemStack> changed = new HashMap<>(frames);
		if (stack.isEmpty()) {
			changed.remove(id);
		} else {
			changed.put(id, stack);
		}
		return new TidesEquipment(totem, soul, Map.copyOf(changed));
	}

	/** Avatar lasts exactly as long as the Soul is applied to an equipped Active Totem. */
	public boolean avatar() {
		return !soul.isEmpty() && totem.getItem() instanceof TotemItem
				&& TotemItem.stageOf(totem) == TotemStage.ACTIVE;
	}
}
