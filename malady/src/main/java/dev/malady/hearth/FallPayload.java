package dev.malady.hearth;

import dev.malady.Malady;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** To clients: a tree falls. They draw it by themselves, for its blocks are gone already. */
public record FallPayload(TreeFall fall, List<Part> parts) implements CustomPacketPayload {
	/** A block of the tree, where it stood. */
	public record Part(BlockPos pos, BlockState state) {
		static final StreamCodec<ByteBuf, Part> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Part::pos, ByteBufCodecs.idMapper(Block.BLOCK_STATE_REGISTRY), Part::state, Part::new);
	}

	private static final StreamCodec<ByteBuf, TreeFall> FALL = StreamCodec.composite(Vec3.STREAM_CODEC, TreeFall::foot, ByteBufCodecs.FLOAT, TreeFall::way, ByteBufCodecs.FLOAT, TreeFall::end,
			ByteBufCodecs.VAR_INT, TreeFall::height, TreeFall::new);
	public static final Type<FallPayload> TYPE = new Type<>(Malady.id("tree_fall"));
	public static final StreamCodec<ByteBuf, FallPayload> CODEC = StreamCodec.composite(FALL, FallPayload::fall, ByteBufCodecs.<ByteBuf, Part, List<Part>>collection(ArrayList::new, Part.CODEC, 4096), FallPayload::parts, FallPayload::new);

	@Override
	public Type<FallPayload> type() {
		return TYPE;
	}
}
