package dev.bellum.gun;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * What is in a gun and how it stands. It never changes itself: each step gives a new one, the same on the server and, ahead of it, on the shooter's computer.
 *
 * @param chamber the round that the next shot fires
 * @param open    the slide is held back, after the last round or to show that nothing is in it
 * @param dirt    see {@link Dirt}
 * @param made    how well
 * @param luck    decides whether the next shot jams, so that the shooter's computer knows it as soon as the server
 */
public record GunState(Optional<Cartridge> chamber, Optional<Magazine> magazine, boolean open, boolean safe, Jam jam, int dirt, int luck, Made made) {
	/** As a new one is handed over: no magazine, an empty chamber, and open so that everybody sees it. */
	public static final GunState EMPTY = new GunState(Optional.empty(), Optional.empty(), true, false);
	public static final Codec<GunState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Cartridge.CODEC.optionalFieldOf("chamber").forGetter(GunState::chamber),
			Magazine.CODEC.optionalFieldOf("magazine").forGetter(GunState::magazine),
			Codec.BOOL.optionalFieldOf("open", false).forGetter(GunState::open),
			Codec.BOOL.optionalFieldOf("safe", false).forGetter(GunState::safe),
			Jam.CODEC.optionalFieldOf("jam", Jam.NONE).forGetter(GunState::jam),
			Codec.intRange(0, Dirt.MOST).optionalFieldOf("dirt", 0).forGetter(GunState::dirt),
			Codec.INT.optionalFieldOf("luck", 0).forGetter(GunState::luck),
			Made.CODEC.optionalFieldOf("made", Made.SOUND).forGetter(GunState::made)).apply(instance, GunState::new));
	public static final StreamCodec<ByteBuf, GunState> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.optional(Cartridge.STREAM_CODEC), GunState::chamber, ByteBufCodecs.optional(Magazine.STREAM_CODEC), GunState::magazine,
			ByteBufCodecs.BOOL, GunState::open, ByteBufCodecs.BOOL, GunState::safe, Jam.STREAM_CODEC, GunState::jam, ByteBufCodecs.VAR_INT, GunState::dirt, ByteBufCodecs.INT, GunState::luck, Made.STREAM_CODEC, GunState::made, GunState::new);

	// Of all jams
	private static final float DUDS = 0.2f;
	private static final float STUCK = 0.45f;
	private static final float FEED = 0.35f;

	/** A clean one. */
	public GunState(Optional<Cartridge> chamber, Optional<Magazine> magazine, boolean open, boolean safe) {
		this(chamber, magazine, open, safe, Jam.NONE, 0, 0, Made.SOUND);
	}

	public boolean canFire() {
		return chamber.isPresent() && !open && !safe && jam == Jam.NONE;
	}

	private GunState with(Optional<Cartridge> chamber, Optional<Magazine> magazine, boolean open, Jam jam) {
		return new GunState(chamber, magazine, open, safe, jam, dirt, luck, made);
	}

	public GunState withMagazine(Optional<Magazine> with) {
		return with(chamber, with, open, jam);
	}

	public GunState withSafe(boolean on) {
		return new GunState(chamber, magazine, open, on, jam, dirt, luck, made);
	}

	public GunState withDirt(int now) {
		return new GunState(chamber, magazine, open, safe, jam, Math.clamp(now, 0, Dirt.MOST), luck, made);
	}

	public GunState withLuck(int now) {
		return new GunState(chamber, magazine, open, safe, jam, dirt, now, made);
	}

	public GunState withMade(Made how) {
		return new GunState(chamber, magazine, open, safe, jam, dirt, luck, how);
	}

	public GunState dirtier(int by) {
		return withDirt(dirt + by);
	}

	/** From 0 to 1, always the same for the same luck and question. */
	private float roll(int question) {
		return (mixed(luck + question * 0x9E3779B9) >>> 8) / (float) (1 << 24);
	}

	private static int mixed(int a) {
		a = (a ^ a >>> 16) * 0x85EBCA6B;
		a = (a ^ a >>> 13) * 0xC2B2AE35;
		return a ^ a >>> 16;
	}

	private GunState nextLuck() {
		return withLuck(luck * 1664525 + 1013904223);
	}

	/** The slide comes forward and takes the uppermost round with it, or stays back on an empty magazine. */
	private GunState feed() {
		if (magazine.isPresent() && !magazine.get().isEmpty()) {
			return with(Optional.of(magazine.get().top()), Optional.of(magazine.get().withoutTop()), false, Jam.NONE);
		}
		return with(Optional.empty(), magazine, magazine.isPresent(), Jam.NONE);
	}

	private float jams() {
		return Dirt.jams(dirt) * made.jams();
	}

	/** Where the next bullet goes when the barrel points this way. */
	public Vec3 strays(Vec3 way) {
		Vec3 ahead = way.normalize();
		Vec3 aside = ahead.cross(Math.abs(ahead.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
		double far = Math.tan(Math.toRadians(made.spread())) * Math.sqrt(-2 * Math.log(1 - 0.98 * roll(3))); // most are near the middle
		double around = 2 * Math.PI * roll(4);
		return ahead.add(aside.scale(far * Math.cos(around))).add(aside.cross(ahead).scale(far * Math.sin(around))).normalize();
	}

	/** Whether the hammer will fall on the round in vain. */
	public boolean clicks() {
		return roll(1) < DUDS * jams();
	}

	/** After it has. */
	public GunState clicked() {
		return with(chamber, magazine, open, Jam.DUD).nextLuck();
	}

	/** After a shot. */
	public GunState fired() {
		float roll = roll(2) / jams();
		GunState after;
		if (roll < STUCK) {
			after = with(Optional.empty(), magazine, false, Jam.STUCK);
		} else if (roll < STUCK + FEED && magazine.isPresent() && !magazine.get().isEmpty()) {
			after = with(Optional.of(magazine.get().top()), Optional.of(magazine.get().withoutTop()), false, Jam.FEED);
		} else {
			after = feed();
		}
		return after.dirtier(Dirt.SHOT).nextLuck();
	}

	/** Pulled back by hand; what was in the chamber or in the way is out. */
	public GunState slideBack() {
		return with(Optional.empty(), magazine, true, Jam.NONE);
	}

	/** Let go. */
	public GunState slideForward() {
		return open ? feed() : this;
	}
}
