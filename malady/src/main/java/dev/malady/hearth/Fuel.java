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

/** The split logs in a fire. All of them char little by little while it burns; the one that was laid last is gone first. Every second one leaves charcoal. */
public final class Fuel {
	/** For a campfire, and for each block of a fireplace. */
	public static final int MOST = 4;
	/** Burnt down. */
	public static final int WHOLE = 1000;
	/** In how many steps the uppermost one is seen to burn down. */
	private static final int STEPS = 24;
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
	/** Steps that the uppermost one has burnt. */
	private int steps;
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

	/** Below those that burn already. */
	void add(ItemStack stack) {
		int at = 0;
		while (at < pieces.size() && pieces.get(at).burnt == 0) {
			at++;
		}
		pieces.add(at, new Piece(SplitLog.wood(stack), 0));
	}

	boolean holds() {
		return charcoal > 0 || pieces.stream().anyMatch(Piece::good);
	}

	/** Takes the uppermost one that is not charred; if there is none, all the charcoal; or nothing. */
	ItemStack take() {
		for (int i = pieces.size() - 1; i >= 0; i--) {
			if (pieces.get(i).good()) {
				steps = i == pieces.size() - 1 ? 0 : steps;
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
		other.steps = 0;
	}

	/** One tick of fire. True if it looks different now. */
	boolean burn(int ticksPerPiece) {
		if (pieces.isEmpty() || ++ticks < ticksPerPiece / STEPS) {
			return false;
		}
		ticks = 0;
		ash = true;
		for (int i = 0; i < pieces.size(); i++) { // each evenly over all the time it has left
			Piece piece = pieces.get(i);
			int left = (pieces.size() - i) * STEPS - steps;
			pieces.set(i, new Piece(piece.wood, piece.burnt + Math.round((WHOLE - piece.burnt) / (float) left)));
		}
		if (++steps >= STEPS) {
			steps = 0;
			pieces.removeLast();
			if (++gone >= 2) {
				gone = 0;
				charcoal++;
			}
		}
		return true;
	}

	void save(ValueOutput output) {
		output.store("wood", Piece.CODEC.listOf(), pieces());
		output.putInt("burning", ticks);
		output.putInt("steps", steps);
		output.putInt("gone", gone);
		output.putInt("charcoal", charcoal);
		output.putBoolean("ash", ash);
	}

	void load(ValueInput input) {
		pieces.clear();
		input.read("wood", Piece.CODEC.listOf()).ifPresent(pieces::addAll);
		ticks = input.getIntOr("burning", 0);
		steps = Math.clamp(input.getIntOr("steps", 0), 0, STEPS - 1);
		gone = input.getIntOr("gone", 0);
		charcoal = Math.clamp(input.getIntOr("charcoal", 0), 0, 64);
		ash = input.getBooleanOr("ash", false);
	}
}
