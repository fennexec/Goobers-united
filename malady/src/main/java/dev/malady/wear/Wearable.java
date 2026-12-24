package dev.malady.wear;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.malady.Malady;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.StringRepresentable;

import java.util.List;
import java.util.Optional;

/**
 * Makes an item something to wear: {@code new Item.Properties().component(Wearable.COMPONENT, Wearable.in(WearSlots.HEAD))}, or in a command
 * {@code leather[malady:wearable={slots:["malady:head"]}]}.
 *
 * @param slots   where it fits; used from the hand it goes to the first free one
 * @param layer   what it is under and over
 * @param texture drawn around the body like a skin, {@code <namespace>:shirt} is {@code textures/entity/wear/shirt.png}, in the layout of a skin.
 *                Without one, a renderer has to be registered on the client, or it is not seen
 */
public record Wearable(List<WearSlot> slots, Layer layer, Optional<ResourceLocation> texture, Holder<SoundEvent> sound) {
	public enum Layer implements StringRepresentable {
		/** On the skin, under the clothes that are painted on it. */
		UNDER_CLOTHES("under_clothes", 0.12f),
		OVER_CLOTHES("over_clothes", 0.42f),
		OVER_ARMOR("over_armor", 1.12f);

		static final Codec<Layer> CODEC = StringRepresentable.fromEnum(Layer::values);
		static final StreamCodec<ByteBuf, Layer> STREAM_CODEC = ByteBufCodecs.idMapper(i -> values()[Math.floorMod(i, values().length)], Layer::ordinal);

		private final String id;
		private final float thickness;

		Layer(String id, float thickness) {
			this.id = id;
			this.thickness = thickness;
		}

		/** How far from the body, in its pixels. */
		public float thickness() {
			return thickness;
		}

		@Override
		public String getSerializedName() {
			return id;
		}
	}

	public static final Codec<Wearable> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			WearSlots.REGISTRY.byNameCodec().listOf(1, 16).fieldOf("slots").forGetter(Wearable::slots),
			Layer.CODEC.optionalFieldOf("layer", Layer.OVER_CLOTHES).forGetter(Wearable::layer),
			ResourceLocation.CODEC.optionalFieldOf("texture").forGetter(Wearable::texture),
			SoundEvent.CODEC.optionalFieldOf("sound", SoundEvents.ARMOR_EQUIP_GENERIC).forGetter(Wearable::sound)
	).apply(instance, Wearable::new));
	public static final StreamCodec<RegistryFriendlyByteBuf, Wearable> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.registry(WearSlots.KEY).apply(ByteBufCodecs.list(16)), Wearable::slots, Layer.STREAM_CODEC, Wearable::layer,
			ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC), Wearable::texture, SoundEvent.STREAM_CODEC, Wearable::sound, Wearable::new);

	public static final DataComponentType<Wearable> COMPONENT = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, Malady.id("wearable"),
			DataComponentType.<Wearable>builder().persistent(CODEC).networkSynchronized(STREAM_CODEC).cacheEncoding().build());

	public Wearable {
		slots = List.copyOf(slots);
	}

	public static Wearable in(WearSlot... slots) {
		return new Wearable(List.of(slots), Layer.OVER_CLOTHES, Optional.empty(), SoundEvents.ARMOR_EQUIP_GENERIC);
	}

	public Wearable layer(Layer layer) {
		return new Wearable(slots, layer, texture, sound);
	}

	public Wearable texture(ResourceLocation texture) {
		return new Wearable(slots, layer, Optional.of(texture), sound);
	}

	public Wearable sound(Holder<SoundEvent> sound) {
		return new Wearable(slots, layer, texture, sound);
	}
}
