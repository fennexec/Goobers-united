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
 * @param strain    only of organs, 0 to 100: air around a lung that cannot get out, or how long a limb has been without blood
 * @param found     whether an injury that nobody sees from outside is known
 * @param surgery   only of organs: whether the body is open over it
 */
public record Care(Lodged stuck, int cleaned, boolean closed, Dressing dressing, float dirt, float infection, float closedWell, float dressedWell, float strain, boolean found, Surgery surgery) {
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
			Codec.floatRange(0, 1).optionalFieldOf("dressed_well", 1f).forGetter(Care::dressedWell),
			Codec.floatRange(0, 100).optionalFieldOf("strain", 0f).forGetter(Care::strain),
			Codec.BOOL.optionalFieldOf("found", false).forGetter(Care::found),
			Surgery.CODEC.optionalFieldOf("surgery", Surgery.NONE).forGetter(Care::surgery)
	).apply(instance, Care::new));

	public static final StreamCodec<ByteBuf, Care> STREAM_CODEC = StreamCodec.composite(
			Lodged.STREAM_CODEC, Care::stuck,
			ByteBufCodecs.VAR_INT, Care::flags,
			ByteBufCodecs.idMapper(i -> Dressing.values()[Math.floorMod(i, Dressing.values().length)], Dressing::ordinal), Care::dressing,
			ByteBufCodecs.FLOAT, Care::dirt,
			ByteBufCodecs.FLOAT, Care::infection,
			ByteBufCodecs.FLOAT, Care::closedWell,
			ByteBufCodecs.FLOAT, Care::dressedWell,
			ByteBufCodecs.FLOAT, Care::strain,
			(stuck, flags, dressing, dirt, infection, closedWell, dressedWell, strain) ->
					new Care(stuck, flags & 3, (flags & 4) != 0, dressing, dirt, infection, closedWell, dressedWell, strain, (flags & 8) != 0, Surgery.values()[Math.min(flags >> 4 & 3, 2)]));

	private int flags() {
		return cleaned | (closed ? 4 : 0) | (found ? 8 : 0) | surgery.ordinal() << 4;
	}

	public Care {
		dirt = Math.clamp(dirt, 0, 100);
		infection = Math.clamp(infection, 0, 100);
		closedWell = Math.clamp(closedWell, 0, 1);
		dressedWell = Math.clamp(dressedWell, 0, 1);
		strain = Math.clamp(strain, 0, 100);
	}

	/** With whole skin. */
	public Care(Lodged stuck, int cleaned, boolean closed, Dressing dressing, float dirt, float infection, float closedWell, float dressedWell, float strain, boolean found) {
		this(stuck, cleaned, closed, dressing, dirt, infection, closedWell, dressedWell, strain, found, Surgery.NONE);
	}

	/** Of a wound that is no organ's. */
	public Care(Lodged stuck, int cleaned, boolean closed, Dressing dressing, float dirt, float infection, float closedWell, float dressedWell) {
		this(stuck, cleaned, closed, dressing, dirt, infection, closedWell, dressedWell, 0, false);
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
		return new Care(stuck, cleaned, closed, dressing, dirt, infection, closedWell, dressedWell, strain, found, surgery);
	}

	public Care withCleaned(int cleaned, float lessInfection) {
		return new Care(stuck, Math.max(this.cleaned, cleaned), closed, dressing, dirt, infection - lessInfection, closedWell, dressedWell, strain, found, surgery);
	}

	public Care withClosed(float well) {
		return new Care(stuck, cleaned, true, dressing, dirt, infection, well, dressedWell, strain, found, surgery);
	}

	/** A dirty dressing leaves its dirt in the wound. */
	public Care withDressing(Dressing next, float well) {
		return new Care(stuck, dirty() ? 0 : cleaned, closed, next, next.dirt() + (next == Dressing.NONE ? 0 : 20 * (1 - well)), infection, closedWell, well, strain, found, surgery);
	}

	public Care withInfection(float infection) {
		return new Care(stuck, cleaned, closed, dressing, dirt, infection, closedWell, dressedWell, strain, found, surgery);
	}

	public Care withStrain(float strain) {
		return new Care(stuck, cleaned, closed, dressing, dirt, infection, closedWell, dressedWell, strain, found, surgery);
	}

	public Care withFound(boolean found) {
		return new Care(stuck, cleaned, closed, dressing, dirt, infection, closedWell, dressedWell, strain, found, surgery);
	}

	/** Whether the body is open over it. */
	public boolean opened() {
		return surgery != Surgery.NONE;
	}

	/** Cut open, with that much more infection; nothing in there has been washed yet. */
	public Care cutOpen(float germs) {
		return new Care(stuck, 0, closed, Dressing.NONE, 0, infection + germs, closedWell, 1, strain, true, Surgery.OPEN);
	}

	/** Whoever works in there takes the gauze out first. */
	public Care withSurgery(Surgery surgery) {
		return new Care(stuck, cleaned, closed, Dressing.NONE, 0, infection, closedWell, 1, strain, found, surgery);
	}

	/** Torn open again by another wound. */
	public Care reopened() {
		return new Care(stuck, 0, false, dressing, dirt, infection, closedWell, dressedWell, strain, found, surgery);
	}
}
