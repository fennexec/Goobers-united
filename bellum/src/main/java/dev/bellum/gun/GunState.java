package dev.bellum.gun;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.Optional;

/**
 * What is in a gun and how it stands. It never changes itself: each step gives a new one, the same on the server and, ahead of it, on the shooter's computer.
 *
 * @param chamber the round that the next shot fires
 * @param open    the slide is held back, after the last round or to show that nothing is in it
 */
public record GunState(Optional<Cartridge> chamber, Optional<Magazine> magazine, boolean open, boolean safe) {
	/** As a new one is handed over: no magazine, an empty chamber, and open so that everybody sees it. */
	public static final GunState EMPTY = new GunState(Optional.empty(), Optional.empty(), true, false);
	public static final Codec<GunState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Cartridge.CODEC.optionalFieldOf("chamber").forGetter(GunState::chamber),
			Magazine.CODEC.optionalFieldOf("magazine").forGetter(GunState::magazine),
			Codec.BOOL.optionalFieldOf("open", false).forGetter(GunState::open),
			Codec.BOOL.optionalFieldOf("safe", false).forGetter(GunState::safe)).apply(instance, GunState::new));
	public static final StreamCodec<ByteBuf, GunState> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.optional(Cartridge.STREAM_CODEC), GunState::chamber, ByteBufCodecs.optional(Magazine.STREAM_CODEC), GunState::magazine,
			ByteBufCodecs.BOOL, GunState::open, ByteBufCodecs.BOOL, GunState::safe, GunState::new);

	public boolean canFire() {
		return chamber.isPresent() && !open && !safe;
	}

	public GunState withMagazine(Optional<Magazine> with) {
		return new GunState(chamber, with, open, safe);
	}

	public GunState withSafe(boolean on) {
		return new GunState(chamber, magazine, open, on);
	}

	/** The slide comes forward and takes the uppermost round with it, or stays back on an empty magazine. */
	private GunState feed(boolean staysOpen) {
		if (magazine.isPresent() && !magazine.get().isEmpty()) {
			return new GunState(Optional.of(magazine.get().top()), Optional.of(magazine.get().withoutTop()), false, safe);
		}
		return new GunState(Optional.empty(), magazine, staysOpen && magazine.isPresent(), safe);
	}

	/** After a shot. */
	public GunState fired() {
		return feed(true);
	}

	/** Pulled back by hand; what was in the chamber is out. */
	public GunState slideBack() {
		return new GunState(Optional.empty(), magazine, true, safe);
	}

	/** Let go. */
	public GunState slideForward() {
		return open ? feed(true) : this;
	}
}
