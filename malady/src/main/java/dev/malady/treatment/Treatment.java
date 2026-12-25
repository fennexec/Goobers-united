package dev.malady.treatment;

import dev.malady.food.MaladyItems;
import dev.malady.herbs.Herbs;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Dressing;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import net.minecraft.world.item.Item;

import java.util.function.Supplier;

/** What can be done for a wound. Sent over the network by position, never saved. */
public enum Treatment {
	EXTRACT("extract", 80, false, () -> MaladyItems.TWEEZERS),
	PULL_OUT("pull_out", 50, false, null),
	RINSE("rinse", 60, false, () -> MaladyItems.CLEAN_WATER_BOTTLE),
	DISINFECT("disinfect", 50, false, () -> MaladyItems.DISINFECTANT),
	SALVE("salve", 60, true, () -> MaladyItems.BURN_SALVE),
	WARM("warm", 120, true, null),
	STITCH("stitch", 160, false, () -> MaladyItems.SUTURE_KIT),
	SPLINT("splint", 140, true, () -> MaladyItems.SPLINT),
	BANDAGE("bandage", 80, true, () -> MaladyItems.BANDAGE),
	RAG("rag", 80, true, () -> MaladyItems.RAG),
	UNDRESS("undress", 40, true, null),
	/** Of herbs: what a disinfectant and a burn salve do better. */
	POULTICE("poultice", 60, true, () -> Herbs.YARROW_POULTICE),
	HERB_SALVE("herb_salve", 60, true, () -> Herbs.CALENDULA_SALVE);

	private final String id;
	private final int ticks;
	private final boolean wraps;
	private final Supplier<Item> item;

	Treatment(String id, int ticks, boolean wraps, Supplier<Item> item) {
		this.id = id;
		this.ticks = ticks;
		this.wraps = wraps;
		this.item = item;
	}

	public String id() {
		return id;
	}

	/** How long it takes in a hurry with healthy hands. */
	public int ticks() {
		return ticks;
	}

	/** Whether the hands go around the wound, rather than work at one point of it. */
	public boolean wraps() {
		return wraps;
	}

	/** What it takes, or null for bare hands. */
	public Item item() {
		return item == null ? null : item.get();
	}

	/** Whether it hurts more than the wound itself. */
	public boolean painful() {
		return this == EXTRACT || this == PULL_OUT || this == STITCH || this == DISINFECT;
	}

	/** Whether it would help, or at least be possible, now. */
	public boolean applies(Injury injury) {
		var care = injury.care();
		boolean bare = !care.dressed();
		boolean bone = injury.type() == InjuryType.BROKEN_BONE;
		boolean limb = injury.part() != BodyPart.HEAD && injury.part() != BodyPart.TORSO;
		return switch (this) {
			case EXTRACT, PULL_OUT -> care.lodged();
			case RINSE -> bare && injury.open() && (care.cleaned() < 1 || care.infection() > 10);
			case DISINFECT -> bare && injury.open() && (care.cleaned() < 2 || care.infection() > 10);
			case POULTICE -> bare && injury.open() && !care.lodged() && (care.cleaned() < 1 || care.infection() > 10 || injury.bleeding() > 2);
			case SALVE, HERB_SALVE -> bare && injury.type() == InjuryType.BURN && !care.closed();
			case WARM -> bare && injury.type() == InjuryType.FROSTBITE && !care.closed();
			case STITCH -> bare && !care.lodged() && !care.closed() && injury.severity() >= 20
					&& (injury.type() == InjuryType.LACERATION || injury.type() == InjuryType.DEEP_WOUND || injury.type() == InjuryType.BITE);
			case SPLINT -> bone && limb && !care.closed();
			case BANDAGE, RAG -> bare && !care.lodged() && (injury.open() || bone && !limb);
			case UNDRESS -> care.dressed();
		};
	}

	/** The wound afterwards, if it was done perfectly. */
	public Injury apply(Injury injury) {
		return apply(injury, 1);
	}

	/**
	 * The wound afterwards.
	 *
	 * @param well how well it was done, 0 to 1
	 */
	public Injury apply(Injury injury, float well) {
		var care = injury.care();
		float bleeding = injury.bleeding();
		return switch (this) {
			case EXTRACT -> injury.withCare(care.withLodged(false)).withBleeding(Math.max(4, bleeding) * (2 - 0.9f * well));
			case PULL_OUT -> injury.withCare(care.withLodged(false)).withBleeding(Math.max(4, bleeding) * (2.6f - 1.1f * well));
			case RINSE -> injury.withCare(care.withCleaned(well < 0.4f ? 0 : 1, 4 + 10 * well));
			case DISINFECT -> injury.withCare(care.withCleaned(well < 0.4f ? 1 : 2, 15 + 35 * well));
			case POULTICE -> injury.withCare(care.withCleaned(well < 0.4f ? 0 : 1, 6 + 12 * well)).withBleeding(bleeding * (1 - 0.5f * well));
			case HERB_SALVE -> injury.withCare(care.withClosed(0.5f * well));
			case SALVE, SPLINT, WARM -> injury.withCare(care.withClosed(well));
			case STITCH -> injury.withCare(care.withClosed(well)).withBleeding(bleeding * (0.45f - 0.4f * well));
			case BANDAGE -> injury.withCare(care.withDressing(Dressing.BANDAGE, well));
			case RAG -> injury.withCare(care.withDressing(Dressing.RAG, well));
			case UNDRESS -> injury.withCare(care.withDressing(Dressing.NONE, 1)).withBleeding(injury.open() ? bleeding + 3 * (1 - well) : bleeding);
		};
	}
}
