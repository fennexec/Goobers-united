package dev.bellum.net;

import dev.bellum.Bellum;
import dev.bellum.gun.Cartridge;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

/**
 * Someone else has fired.
 *
 * @param stuck whether the case did not get out
 */
public record ShotS2C(int shooter, Cartridge cartridge, Vec3 from, Vec3 speed, boolean stuck) implements CustomPacketPayload {
	public static final Type<ShotS2C> TYPE = new Type<>(Bellum.id("shot"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ShotS2C> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, ShotS2C::shooter, Cartridge.STREAM_CODEC, ShotS2C::cartridge,
			Vec3.STREAM_CODEC, ShotS2C::from, Vec3.STREAM_CODEC, ShotS2C::speed, ByteBufCodecs.BOOL, ShotS2C::stuck, ShotS2C::new);

	@Override
	public Type<ShotS2C> type() {
		return TYPE;
	}
}
