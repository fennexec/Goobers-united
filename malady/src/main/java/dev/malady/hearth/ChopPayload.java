package dev.malady.hearth;

import dev.malady.Malady;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

/**
 * From a client: it swings its axe at a log.
 *
 * @param hit where, from the lower corner of the block
 */
public record ChopPayload(BlockPos log, Direction side, Vec3 hit) implements CustomPacketPayload {
	public static final Type<ChopPayload> TYPE = new Type<>(Malady.id("chop"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ChopPayload> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, ChopPayload::log,
			Direction.STREAM_CODEC, ChopPayload::side, Vec3.STREAM_CODEC, ChopPayload::hit, ChopPayload::new);

	@Override
	public Type<ChopPayload> type() {
		return TYPE;
	}
}
