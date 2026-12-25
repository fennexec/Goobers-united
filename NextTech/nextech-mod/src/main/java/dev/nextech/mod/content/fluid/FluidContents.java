package dev.nextech.mod.content.fluid;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What a tank item holds.
 *
 * @param fluid  the fluid
 * @param amount droplets
 */
public record FluidContents(FluidVariant fluid, long amount) {
	static final Codec<FluidContents> CODEC = RecordCodecBuilder.create(i -> i.group(
			FluidVariant.CODEC.fieldOf("fluid").forGetter(FluidContents::fluid),
			Codec.LONG.fieldOf("amount").forGetter(FluidContents::amount)
	).apply(i, FluidContents::new));
	static final StreamCodec<RegistryFriendlyByteBuf, FluidContents> STREAM_CODEC = StreamCodec.composite(
			FluidVariant.PACKET_CODEC, FluidContents::fluid, ByteBufCodecs.VAR_LONG, FluidContents::amount, FluidContents::new);
}
