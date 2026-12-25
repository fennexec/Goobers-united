package dev.malady.hearth;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.ArrayList;
import java.util.List;

/** The split logs in a fire. All of them burn down together, at the same rate, so that those laid together are gone together. Every second one leaves charcoal. */
public final class Fuel {
	/** For a campfire, and for each block of a fireplace. */
	public static final int MOST = 4;
	/** Burnt down. */
	public static final int WHOLE = 1000;
	/** In how many steps they are seen to burn down. */
	private static final int STEPS = 100;
	/** What is hardly singed can be used again. */
	private static final int SINGED = 100;

	/** @param burnt how far it is burnt down, 0 to {@link #WHOLE} */
	public record Piece(ResourceLocation wood, int burnt) {
		static final Codec<Piece> CODEC = RecordCodecBuilder.create(instance -> instance.group(ResourceLocation.CODEC.fieldOf("wood").forGetter(Piece::wood),
				Codec.intRange(0, WHOLE).optionalFieldOf("burnt", 0).forGetter(Piece::burnt)).apply(instance, Piece::new));

		boolean good() {
			return burnt <= SINGED;
		}
	}

	private final List<Piece> pieces = new ArrayList<>();
	/** Since the last step. */
	private int ticks;
	/** Pieces that have burnt down since the last charcoal. */
	private int gone;
	private int charcoal;
	private boolean ash;

	public int size() {
		return pieces.size();
	}

	/** Whether something has burnt here. */
	public boolean ash() {
		return ash;
	}

	public int charcoal() {
		return charcoal;
	}

	public List<Piece> pieces() {
		return List.copyOf(pieces);
	}

	void add(ItemStack stack) {
		pieces.add(new Piece(SplitLog.wood(stack), 0));
	}

	/** Something has burnt beside this. */
	void soil() {
		ash = true;
	}

	boolean holds() {
		return charcoal > 0 || pieces.stream().anyMatch(Piece::good);
	}

	/** Takes the uppermost one that is not charred; if there is none, all the charcoal; or nothing. */
	ItemStack take() {
		for (int i = pieces.size() - 1; i >= 0; i--) {
			if (pieces.get(i).good()) {
				return SplitLog.of(pieces.remove(i).wood);
			}
		}
		ItemStack found = new ItemStack(Items.CHARCOAL, charcoal);
		charcoal = 0;
		return found;
	}

	/** What is left when the fire place is taken down. */
	List<ItemStack> drops() {
		List<ItemStack> drops = new ArrayList<>(pieces.stream().filter(Piece::good).map(piece -> SplitLog.of(piece.wood)).toList());
		if (charcoal > 0) {
			drops.add(new ItemStack(Items.CHARCOAL, charcoal));
		}
		return drops;
	}

	/** Takes over all that is in another one. */
	void absorb(Fuel other) {
		pieces.addAll(0, other.pieces);
		charcoal += other.charcoal;
		ash |= other.ash;
		other.pieces.clear();
		other.charcoal = 0;
	}

	/**
	 * One tick of fire. True if it looks different now.
	 *
	 * @param ticksPerPiece what one is worth: four that burn together last four times as long
	 */
	boolean burn(int ticksPerPiece) {
		if (pieces.isEmpty() || ++ticks < ticksPerPiece * pieces.size() / STEPS) {
			return false;
		}
		ticks = 0;
		ash = true;
		pieces.replaceAll(piece -> new Piece(piece.wood, Math.min(WHOLE, piece.burnt + WHOLE / STEPS)));
		int before = pieces.size();
		pieces.removeIf(piece -> piece.burnt >= WHOLE);
		gone += before - pieces.size();
		charcoal += gone / 2;
		gone %= 2;
		return true;
	}

	void save(ValueOutput output) {
		output.store("wood", Piece.CODEC.listOf(), pieces());
		output.putInt("burning", ticks);
		output.putInt("gone", gone);
		output.putInt("charcoal", charcoal);
		output.putBoolean("ash", ash);
	}

	void load(ValueInput input) {
		pieces.clear();
		input.read("wood", Piece.CODEC.listOf()).ifPresent(pieces::addAll);
		ticks = input.getIntOr("burning", 0);
		gone = input.getIntOr("gone", 0);
		charcoal = Math.clamp(input.getIntOr("charcoal", 0), 0, 64);
		ash = input.getBooleanOr("ash", false);
	}
}
