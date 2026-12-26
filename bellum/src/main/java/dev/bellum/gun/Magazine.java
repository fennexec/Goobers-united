package dev.bellum.gun;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.ArrayList;
import java.util.List;

/** What is in a magazine. The last round is the uppermost: it went in last and comes out first. */
public record Magazine(List<Cartridge> rounds, int capacity) {
	private static final int MOST = 200;
	public static final Codec<Magazine> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Cartridge.CODEC.sizeLimitedListOf(MOST).fieldOf("rounds").forGetter(Magazine::rounds),
			Codec.intRange(1, MOST).fieldOf("capacity").forGetter(Magazine::capacity)).apply(instance, Magazine::new));
	public static final StreamCodec<ByteBuf, Magazine> STREAM_CODEC = StreamCodec.composite(Cartridge.STREAM_CODEC.apply(ByteBufCodecs.list(MOST)), Magazine::rounds, ByteBufCodecs.VAR_INT, Magazine::capacity, Magazine::new);

	public Magazine {
		rounds = List.copyOf(rounds);
	}

	public static Magazine empty(int capacity) {
		return new Magazine(List.of(), capacity);
	}

	public static Magazine full(int capacity, Cartridge cartridge) {
		return new Magazine(java.util.Collections.nCopies(capacity, cartridge), capacity);
	}

	public boolean isEmpty() {
		return rounds.isEmpty();
	}

	public boolean isFull() {
		return rounds.size() >= capacity;
	}

	public Cartridge top() {
		return rounds.getLast();
	}

	public Magazine with(Cartridge round) {
		List<Cartridge> more = new ArrayList<>(rounds);
		more.add(round);
		return new Magazine(more, capacity);
	}

	public Magazine withoutTop() {
		return new Magazine(rounds.subList(0, rounds.size() - 1), capacity);
	}
}
