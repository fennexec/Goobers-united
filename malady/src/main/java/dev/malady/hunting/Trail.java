package dev.malady.hunting;

import dev.malady.anatomy.Organ;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * The blood that a creature loses now, for whoever sees it.
 *
 * @param strength 1 for a few drops to 10 for a severed artery, 0 if it no longer bleeds
 * @param down     whether it lies there and cannot get up
 */
public record Trail(Kind kind, int strength, boolean down) {
	/** What blood tells about the wound it comes from. The worst first. */
	public enum Kind {
		/** Bright, and thrown far. */
		ARTERY(0xC8161A),
		/** Pink, with bubbles in it. */
		LUNG(0xE0606C),
		/** Nearly black. */
		LIVER(0x4C0B10),
		/** Brown, with bits of food. */
		GUTS(0x5E3F1A),
		MUSCLE(0x941014);

		private final int colour;

		Kind(int colour) {
			this.colour = colour;
		}

		public int colour() {
			return colour;
		}

		static Kind of(Organ organ) {
			return switch (organ) {
				case ARTERY, HEART -> ARTERY;
				case RIGHT_LUNG, LEFT_LUNG -> LUNG;
				case LIVER, RIGHT_KIDNEY, LEFT_KIDNEY -> LIVER;
				case STOMACH, GUTS -> GUTS;
				default -> MUSCLE;
			};
		}
	}

	static final StreamCodec<ByteBuf, Trail> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT.map(i -> Kind.values()[Math.floorMod(i, Kind.values().length)], Kind::ordinal), Trail::kind, ByteBufCodecs.VAR_INT, Trail::strength, ByteBufCodecs.BOOL, Trail::down, Trail::new);
}
