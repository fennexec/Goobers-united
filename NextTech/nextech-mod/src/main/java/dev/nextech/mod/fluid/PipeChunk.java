package dev.nextech.mod.fluid;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.core.fluid.PipeGrid;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectRBTreeMap;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.stream.IntStream;

/**
 * The pipes of a chunk with what is in them, visible and hidden ones alike: a Fabric chunk attachment
 * ({@code nextech:pipes}, docs/FLUID_SYSTEM.md §4), apart from the cables' so that neither can harm the other. The pipes in it
 * are the live ones, so a save writes what they hold at that moment.
 */
public final class PipeChunk {
	/** Steps of fullness sent to clients. */
	static final int LEVELS = 100;
	private static final int VERSION = 1;
	private static final int HIDDEN = 1 << 20;
	private static final int METAL = 1 << 21;
	private static final int PLACE = HIDDEN - 1;
	/** The most bytes sent for one chunk: Fabric refuses attachments over about 32,000. */
	private static final int SYNC_BYTES = 30_000;

	private static final Codec<int[]> INTS = Codec.INT_STREAM.xmap(IntStream::toArray, Arrays::stream);

	/**
	 * The stored form.
	 *
	 * @param version the format
	 * @param fluids  the fluids in the pipes, each as saved by {@link FluidVariant#CODEC}; raw, so that one whose mod is gone survives
	 * @param pipes   three numbers a pipe: place with hidden and metal flags, 1 + index in fluids or 0, droplets
	 */
	private record Stored(int version, List<CompoundTag> fluids, int[] pipes) {
		private static final Codec<Stored> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.INT.fieldOf("version").forGetter(Stored::version),
				CompoundTag.CODEC.listOf().fieldOf("fluids").forGetter(Stored::fluids),
				INTS.fieldOf("pipes").forGetter(Stored::pipes)
		).apply(i, Stored::new));
	}

	/** What clients get: every pipe, its fluid and how full it is. More than fits (over 5,000 pipes in a chunk) is not drawn. */
	private static final StreamCodec<RegistryFriendlyByteBuf, PipeChunk> VIEW = StreamCodec.of((buf, chunk) -> {
		List<FluidVariant> fluids = new ArrayList<>();
		for (Pipe pipe : chunk.pipes.values()) {
			if (pipe.amount() > 0 && !fluids.contains(pipe.fluid())) {
				fluids.add(pipe.fluid());
			}
		}
		buf.writeVarInt(fluids.size());
		fluids.forEach(f -> FluidVariant.PACKET_CODEC.encode(buf, f));
		int end = buf.writerIndex() + SYNC_BYTES;
		for (Pipe pipe : chunk.pipes.values()) {
			if (buf.writerIndex() >= end) {
				break;
			}
			buf.writeVarInt(flags(pipe) + 1);
			buf.writeByte(pipe.level());
			if (pipe.amount() > 0) {
				buf.writeVarInt(fluids.indexOf(pipe.fluid()));
			}
		}
		buf.writeVarInt(0);
	}, buf -> {
		List<FluidVariant> fluids = new ArrayList<>();
		for (int left = buf.readVarInt(); left > 0; left--) {
			fluids.add(FluidVariant.PACKET_CODEC.decode(buf));
		}
		PipeChunk chunk = new PipeChunk();
		for (int at = buf.readVarInt(); at != 0; at = buf.readVarInt()) {
			Pipe pipe = pipe(at - 1);
			int level = buf.readByte();
			if (level > 0) {
				pipe.cell.put(fluids.get(buf.readVarInt()), level * (PipeGrid.CAPACITY / LEVELS));
			}
			chunk.pipes.put(pipe.local, pipe);
		}
		return chunk;
	});

	/** The attachment: saved with the chunk, and sent to the players near it whenever a pipe comes, goes or is covered. */
	public static final AttachmentType<PipeChunk> TYPE = AttachmentRegistry.create(ResourceLocation.fromNamespaceAndPath("nextech", "pipes"),
			builder -> builder.persistent(Stored.CODEC.xmap(PipeChunk::read, PipeChunk::write)).syncWith(VIEW, AttachmentSyncPredicate.all()));

	private final Int2ObjectMap<Pipe> pipes;
	/** Data of a newer version: kept as it is, and no pipe of it works. */
	private final @Nullable Stored newer;

	PipeChunk() {
		this(new Int2ObjectRBTreeMap<>(), null);
	}

	private PipeChunk(Int2ObjectMap<Pipe> pipes, @Nullable Stored newer) {
		this.pipes = pipes;
		this.newer = newer;
	}

	/** The same pipes in a new object: Fabric sends an attachment only when another object is set. */
	PipeChunk again() {
		return new PipeChunk(pipes, newer);
	}

	/** @return whether pipes can be added: not in data written by a newer NexTech */
	boolean writable() {
		return newer == null;
	}

	/**
	 * Tells the pipes where they are.
	 *
	 * @param at the chunk
	 * @return the pipes
	 */
	public Collection<Pipe> pipes(ChunkPos at) {
		for (Pipe pipe : pipes.values()) {
			pipe.place(at);
		}
		return pipes.values();
	}

	@Nullable Pipe get(int local) {
		return pipes.get(local);
	}

	void put(Pipe pipe) {
		pipes.put(pipe.local, pipe);
	}

	void remove(Pipe pipe) {
		pipes.remove(pipe.local);
	}

	boolean isEmpty() {
		return pipes.isEmpty() && newer == null;
	}

	private static int flags(Pipe pipe) {
		return pipe.local | (pipe.hidden ? HIDDEN : 0) | (pipe.metal ? METAL : 0);
	}

	private static Pipe pipe(int flags) {
		Pipe pipe = new Pipe(flags & PLACE, (flags & HIDDEN) != 0);
		pipe.metal = (flags & METAL) != 0;
		return pipe;
	}

	private static PipeChunk read(Stored stored) {
		if (stored.version != VERSION) {
			return new PipeChunk(new Int2ObjectRBTreeMap<>(), stored);
		}
		PipeChunk chunk = new PipeChunk();
		for (int i = 0; i + 2 < stored.pipes.length; i += 3) {
			Pipe pipe = pipe(stored.pipes[i]);
			int fluid = stored.pipes[i + 1] - 1;
			if (fluid >= 0 && fluid < stored.fluids.size()) {
				CompoundTag tag = stored.fluids.get(fluid);
				FluidVariant variant = FluidData.read(tag);
				if (variant.isBlank()) {
					pipe.unknown = tag;
					pipe.unknownAmount = stored.pipes[i + 2];
				} else {
					pipe.cell.put(variant, stored.pipes[i + 2]);
				}
			}
			chunk.pipes.put(pipe.local, pipe);
		}
		return chunk;
	}

	private static Stored write(PipeChunk chunk) {
		if (chunk.newer != null) {
			return chunk.newer;
		}
		List<CompoundTag> fluids = new ArrayList<>();
		IntStream.Builder out = IntStream.builder();
		for (Pipe pipe : chunk.pipes.values()) {
			CompoundTag fluid = pipe.amount() > 0 ? FluidData.write(pipe.fluid()) : pipe.unknown;
			int amount = pipe.amount() > 0 ? pipe.amount() : pipe.unknownAmount;
			int index = fluid == null ? 0 : fluids.indexOf(fluid) + 1;
			if (fluid != null && index == 0) {
				fluids.add(fluid);
				index = fluids.size();
			}
			out.add(flags(pipe)).add(index).add(index == 0 ? 0 : amount);
		}
		return new Stored(VERSION, fluids, out.build().toArray());
	}

	/** Forces class initialisation (registration). */
	public static void register() {
	}
}
