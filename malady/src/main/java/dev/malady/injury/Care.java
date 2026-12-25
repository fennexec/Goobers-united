package dev.malady.injury;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What was done for a wound, and what became of it.
 *
 * @param stuck     arrows and the like that are still in it
 * @param cleaned   0 not, 1 rinsed, 2 disinfected
 * @param closed    stitched, splinted or salved, whichever suits the wound
 * @param dirt      of the dressing, %
 * @param infection 0 to 100
 * @param closedWell how well it was closed, 0 to 1
 * @param dressedWell how well the dressing sits, 0 to 1
 */
public record Care(Lodged stuck, int cleaned, boolean closed, Dressing dressing, float dirt, float infection, float closedWell, float dressedWell) {
	public static final Care NONE = new Care(Lodged.NOTHING, 0, false, Dressing.NONE, 0, 0, 1, 1);
	/** From here on a dressing does more harm than good. */
	public static final float DIRTY = 70;

	public static final Codec<Care> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Lodged.CODEC.lenientOptionalFieldOf("lodged", Lodged.NOTHING).forGetter(Care::stuck),
			Codec.intRange(0, 2).optionalFieldOf("cleaned", 0).forGetter(Care::cleaned),
			Codec.BOOL.optionalFieldOf("closed", false).forGetter(Care::closed),
			Dressing.CODEC.optionalFieldOf("dressing", Dressing.NONE).forGetter(Care::dressing),
			Codec.floatRange(0, 100).optionalFieldOf("dirt", 0f).forGetter(Care::dirt),
			Codec.floatRange(0, 100).optionalFieldOf("infection", 0f).forGetter(Care::infection),
			Codec.floatRange(0, 1).optionalFieldOf("closed_well", 1f).forGetter(Care::closedWell),
			Codec.floatRange(0, 1).optionalFieldOf("dressed_well", 1f).forGetter(Care::dressedWell)
	).apply(instance, Care::new));

	public static final StreamCodec<ByteBuf, Care> STREAM_CODEC = StreamCodec.composite(
			Lodged.STREAM_CODEC, Care::stuck,
			ByteBufCodecs.VAR_INT, Care::cleaned,
			ByteBufCodecs.BOOL, Care::closed,
			ByteBufCodecs.idMapper(i -> Dressing.values()[Math.floorMod(i, Dressing.values().length)], Dressing::ordinal), Care::dressing,
			ByteBufCodecs.FLOAT, Care::dirt,
			ByteBufCodecs.FLOAT, Care::infection,
			ByteBufCodecs.FLOAT, Care::closedWell,
			ByteBufCodecs.FLOAT, Care::dressedWell,
			Care::new);

	public Care {
		dirt = Math.clamp(dirt, 0, 100);
		infection = Math.clamp(infection, 0, 100);
		closedWell = Math.clamp(closedWell, 0, 1);
		dressedWell = Math.clamp(dressedWell, 0, 1);
	}

	/** With one arrow or nothing in it. */
	public Care(boolean lodged, int cleaned, boolean closed, Dressing dressing, float dirt, float infection, float closedWell, float dressedWell) {
		this(Lodged.arrow(lodged), cleaned, closed, dressing, dirt, infection, closedWell, dressedWell);
	}

	/** Whether something is seen to be stuck in it. */
	public boolean lodged() {
		return stuck.count() > 0;
	}

	public boolean dressed() {
		return dressing != Dressing.NONE;
	}

	/** 0 clean, 1 stained, 2 dirty: how it looks. */
	public int stains() {
		return dirt >= DIRTY ? 2 : dirt >= DIRTY / 2 ? 1 : 0;
	}

	public boolean dirty() {
		return dressed() && dirt >= DIRTY;
	}

	public Care withLodged(boolean lodged) {
		return withStuck(Lodged.arrow(lodged));
	}

	public Care withStuck(Lodged stuck) {
		return new Care(stuck, cleaned, closed, dressing, dirt, infection, closedWell, dressedWell);
	}

	public Care withCleaned(int cleaned, float lessInfection) {
		return new Care(stuck, Math.max(this.cleaned, cleaned), closed, dressing, dirt, infection - lessInfection, closedWell, dressedWell);
	}

	public Care withClosed(float well) {
		return new Care(stuck, cleaned, true, dressing, dirt, infection, well, dressedWell);
	}

	/** A dirty dressing leaves its dirt in the wound. */
	public Care withDressing(Dressing next, float well) {
		return new Care(stuck, dirty() ? 0 : cleaned, closed, next, next.dirt() + (next == Dressing.NONE ? 0 : 20 * (1 - well)), infection, closedWell, well);
	}

	public Care withInfection(float infection) {
		return new Care(stuck, cleaned, closed, dressing, dirt, infection, closedWell, dressedWell);
	}

	/** Torn open again by another wound. */
	public Care reopened() {
		return new Care(stuck, 0, false, dressing, dirt, infection, closedWell, dressedWell);
	}
}
