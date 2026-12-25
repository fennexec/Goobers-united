package dev.nextech.mod.sync;

import dev.nextech.mod.fluid.Pipe;
import dev.nextech.mod.fluid.PipeView;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;

import java.util.List;

/**
 * What changed in the pipes of a chunk (S2C), a few times a second while fluid moves. For drawing only.
 *
 * @param chunk the chunk
 * @param pipes the pipes that changed
 */
public record PipeContentsPayload(ChunkPos chunk, List<PipeView> pipes) implements CustomPacketPayload {
	/** Payload type. */
	public static final Type<PipeContentsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("nextech", "pipe_contents"));

	private static final StreamCodec<RegistryFriendlyByteBuf, PipeView> PIPE = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, PipeView::local,
			FluidVariant.PACKET_CODEC, PipeView::fluid,
			ByteBufCodecs.VAR_INT, PipeView::level,
			PipeView::new);
	/** Its wire format. */
	public static final StreamCodec<RegistryFriendlyByteBuf, PipeContentsPayload> CODEC = StreamCodec.composite(
			ChunkPos.STREAM_CODEC, PipeContentsPayload::chunk,
			PIPE.apply(ByteBufCodecs.list()), PipeContentsPayload::pipes,
			PipeContentsPayload::new);

	/**
	 * What to tell about some pipes.
	 *
	 * @param chunk their chunk
	 * @param pipes the pipes
	 * @return the payload
	 */
	public static PipeContentsPayload of(ChunkPos chunk, List<Pipe> pipes) {
		return new PipeContentsPayload(chunk, pipes.stream().map(PipeView::of).toList());
	}

	@Override
	public Type<PipeContentsPayload> type() {
		return TYPE;
	}
}
