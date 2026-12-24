package dev.malady.treatment;

import dev.malady.Malady;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * From a client: it wants to treat the wound at a position in the list of a player, itself or another.
 *
 * @param quick in a hurry: it takes a fixed time and is only half as good. Otherwise the player does it by hand and tells the result
 */
public record TreatPayload(int patient, int injury, Treatment treatment, boolean quick) implements CustomPacketPayload {
	public static final Type<TreatPayload> TYPE = new Type<>(Malady.id("treat"));
	static final StreamCodec<ByteBuf, Treatment> TREATMENT = ByteBufCodecs.idMapper(
			i -> Treatment.values()[Math.floorMod(i, Treatment.values().length)], Treatment::ordinal);
	public static final StreamCodec<ByteBuf, TreatPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, TreatPayload::patient, ByteBufCodecs.VAR_INT, TreatPayload::injury, TREATMENT, TreatPayload::treatment,
			ByteBufCodecs.BOOL, TreatPayload::quick, TreatPayload::new);

	@Override
	public Type<TreatPayload> type() {
		return TYPE;
	}
}
