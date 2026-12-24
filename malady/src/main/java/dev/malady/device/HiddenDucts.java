package dev.malady.device;

import com.mojang.serialization.Codec;
import dev.malady.Malady;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.stream.IntStream;

/** Ducts inside of full blocks, as NexTech's cables are. Kept with the chunk; once its block is gone, a duct is a block of its own again. */
public final class HiddenDucts {
	/** In one chunk: Fabric does not send more than some 32,000 bytes. */
	static final int MOST = 4096;
	private static final int LOWEST = -2048;

	/** Sorted: the height above {@link #LOWEST}, then 4 bits of z and 4 of x. */
	private record Cells(int[] keys) {
		static final Cells NONE = new Cells(new int[0]);
		static final Codec<Cells> CODEC = Codec.INT_STREAM.xmap(keys -> new Cells(keys.sorted().distinct().limit(MOST).toArray()), cells -> Arrays.stream(cells.keys));
		/** As steps from one to the next. */
		static final StreamCodec<ByteBuf, Cells> STREAM_CODEC = StreamCodec.of((buf, cells) -> {
			VarInt.write(buf, cells.keys.length);
			int last = 0;
			for (int key : cells.keys) {
				VarInt.write(buf, key - last);
				last = key;
			}
		}, buf -> {
			int[] keys = new int[Math.clamp(VarInt.read(buf), 0, MOST)];
			int last = 0;
			for (int i = 0; i < keys.length; i++) {
				keys[i] = last += VarInt.read(buf);
			}
			return new Cells(keys);
		});

		boolean has(int key) {
			return Arrays.binarySearch(keys, key) >= 0;
		}
	}

	private static final AttachmentType<Cells> DUCTS = AttachmentRegistry.create(Malady.id("hidden_ducts"), builder -> builder
			.persistent(Cells.CODEC).syncWith(Cells.STREAM_CODEC, AttachmentSyncPredicate.all()));
	/** Whose block has just gone: looked after at the end of the tick, when the change is done. */
	private static final Map<ServerLevel, Set<BlockPos>> UNCOVERED = new WeakHashMap<>();

	private HiddenDucts() {
	}

	static void register() {
		ServerTickEvents.END_WORLD_TICK.register(HiddenDucts::uncover);
	}

	private static int key(BlockPos pos) {
		return pos.getY() - LOWEST << 8 | (pos.getZ() & 15) << 4 | pos.getX() & 15;
	}

	private static Cells cells(LevelReader level, BlockPos pos) {
		LevelChunk chunk = level instanceof Level loaded ? loaded.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ())) : null;
		return chunk == null ? Cells.NONE : chunk.getAttachedOrElse(DUCTS, Cells.NONE);
	}

	/** Whether a block can have a duct inside: only one that cannot be seen through. */
	public static boolean hides(BlockState state) {
		return state.isSolidRender() && !state.hasBlockEntity();
	}

	/** Whether there is one; on both sides. */
	public static boolean at(LevelReader level, BlockPos pos) {
		return cells(level, pos).has(key(pos));
	}

	/** Those in a loaded chunk. */
	public static Iterable<BlockPos> in(LevelChunk chunk) {
		int[] keys = chunk.getAttachedOrElse(DUCTS, Cells.NONE).keys;
		return () -> Arrays.stream(keys).mapToObj(key -> chunk.getPos().getBlockAt(key & 15, (key >> 8) + LOWEST, key >> 4 & 15)).iterator();
	}

	/** Puts a duct into a block that {@link #hides hides} it, if there is none yet and the chunk has room. */
	public static boolean put(ServerLevel level, BlockPos pos) {
		Cells cells = cells(level, pos);
		if (cells.has(key(pos)) || cells.keys.length >= MOST || !hides(level.getBlockState(pos))) {
			return false;
		}
		set(level, pos, IntStream.concat(Arrays.stream(cells.keys), IntStream.of(key(pos))).sorted().toArray());
		return true;
	}

	private static void set(ServerLevel level, BlockPos pos, int[] keys) {
		level.getChunkAt(pos).setAttached(DUCTS, keys.length == 0 ? null : new Cells(keys));
		level.getBlockState(pos).updateNeighbourShapes(level, pos, Block.UPDATE_ALL); // ducts beside it join it, or let go
	}

	/** A block of the level has changed. */
	public static void changed(ServerLevel level, BlockPos pos, BlockState now) {
		if (!hides(now) && at(level, pos)) {
			UNCOVERED.computeIfAbsent(level, key -> new HashSet<>()).add(pos.immutable());
		}
	}

	private static void uncover(ServerLevel level) {
		Set<BlockPos> all = UNCOVERED.remove(level);
		if (all == null) {
			return;
		}
		for (BlockPos pos : all) {
			BlockState state = level.getBlockState(pos);
			if (hides(state) || !at(level, pos)) {
				continue; // there is another block already
			}
			int gone = key(pos);
			set(level, pos, Arrays.stream(cells(level, pos).keys).filter(key -> key != gone).toArray());
			if (state.canBeReplaced()) {
				level.setBlockAndUpdate(pos, ((AirDuct) Devices.AIR_DUCT).joined(level, pos));
			} else {
				Block.popResource(level, pos, new ItemStack(Devices.AIR_DUCT));
			}
		}
	}
}
