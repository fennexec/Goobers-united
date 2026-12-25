package dev.grimm.tides.patron;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.grimm.tides.content.TidesComponents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import io.netty.buffer.ByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * Stage IV cooldowns, as game times. {@code lockedUntil} is when the Soul may leave its slot again;
 * {@code rebirthAt} when Bennu's rebirth is ready; {@code heads} when each Cerberus head is.
 */
public record SoulTimers(long lockedUntil, long rebirthAt, List<Long> heads) {

	public static final int HEADS = 3;
	public static final SoulTimers NONE = new SoulTimers(0, 0, List.of(0L, 0L, 0L));

	public static final Codec<SoulTimers> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.LONG.fieldOf("locked_until").forGetter(SoulTimers::lockedUntil),
			Codec.LONG.fieldOf("rebirth_at").forGetter(SoulTimers::rebirthAt),
			Codec.LONG.listOf().fieldOf("heads").forGetter(SoulTimers::heads)
	).apply(i, SoulTimers::new));

	public static final StreamCodec<ByteBuf, SoulTimers> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG, SoulTimers::lockedUntil,
			ByteBufCodecs.VAR_LONG, SoulTimers::rebirthAt,
			ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list(HEADS)), SoulTimers::heads,
			SoulTimers::new);

	public static SoulTimers of(ItemStack soul) {
		return soul.getOrDefault(TidesComponents.SOUL_TIMERS, NONE);
	}

	public SoulTimers lock(long until) {
		return new SoulTimers(Math.max(lockedUntil, until), rebirthAt, heads);
	}

	public SoulTimers spendRebirth(long readyAt) {
		return new SoulTimers(Math.max(lockedUntil, readyAt), readyAt, heads);
	}

	public SoulTimers spendHead(int head, long readyAt) {
		List<Long> changed = new ArrayList<>(heads);
		changed.set(head, readyAt);
		return new SoulTimers(Math.max(lockedUntil, readyAt), rebirthAt, List.copyOf(changed));
	}

	public int readyHeads(long now) {
		return (int) heads.stream().filter(at -> at <= now).count();
	}
}
