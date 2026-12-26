package dev.malady.treatment;

import dev.malady.anatomy.Organ;
import dev.malady.food.MaladyItems;
import dev.malady.herbs.Herbs;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Dressing;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Surgery;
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
	HERB_SALVE("herb_salve", 60, true, () -> Herbs.CALENDULA_SALVE),
	/** To the breath and the heart: finds out what is hurt in the chest. */
	LISTEN("listen", 80, false, () -> MaladyItems.STETHOSCOPE),
	/** The belly, for the same. */
	PRESS("press", 70, false, null),
	TOURNIQUET("tourniquet", 50, true, () -> MaladyItems.TOURNIQUET),
	LOOSEN("loosen", 30, true, null),
	PACK("pack", 90, false, () -> MaladyItems.GAUZE),
	SEAL("seal", 50, false, () -> MaladyItems.CHEST_SEAL),
	/** Lets out the air that presses on a lung. */
	RELIEVE("relieve", 70, false, () -> MaladyItems.CHEST_NEEDLE),
	/** Of no wound, but of the whole body: see {@link Pulse}. */
	PULSE("pulse", 90, false, null),
	/** Surgery, see {@link Operating}: first a cut. */
	OPEN("open", 110, false, () -> MaladyItems.SCALPEL),
	/** Finds what bleeds in there and closes it, for now. */
	CLAMP("clamp", 100, false, () -> MaladyItems.CLAMP),
	/** The organ itself. */
	SEW("sew", 180, false, () -> MaladyItems.SUTURE_KIT),
	/** The skin over it. */
	CLOSE("close", 140, false, () -> MaladyItems.SUTURE_KIT);

	/** Whoever takes out a small thing worse than this overlooks another one. In a hurry it always is. */
	private static final float CAREFUL = 0.6f;
	/** Whoever examines worse than this has found nothing. In a hurry one does. */
	private static final float FINDS = 0.4f;
	/** Before there is that much air around a lung a needle does nothing. */
	private static final float AIR = 20;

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

	/** Whether its item is only borrowed, and never wears out. */
	public boolean keeps() {
		return this == LISTEN;
	}

	/** Whether it is done in an open body, or opens it. */
	public boolean surgical() {
		return this == OPEN || this == CLAMP || this == SEW || this == CLOSE;
	}

	/** Whether it hurts more than the wound itself. */
	public boolean painful() {
		return surgical() || this == PRESS || this == PACK || this == RELIEVE || this == EXTRACT || this == PULL_OUT || this == STITCH || this == DISINFECT;
	}

	/** Whether it would help, or at least be possible, now. */
	public boolean applies(Injury injury) {
		if (injury.type().organ() != null) {
			return appliesInside(injury);
		}
		var care = injury.care();
		boolean bare = !care.dressed();
		boolean bone = injury.type().bone();
		InjuryType.Closing closing = injury.type().closing();
		boolean limb = injury.part() != BodyPart.HEAD && injury.part() != BodyPart.TORSO;
		return switch (this) {
			case EXTRACT, PULL_OUT -> care.lodged() || bare && injury.leftInside();
			case RINSE -> bare && injury.open() && (care.cleaned() < 1 || care.infection() > 10);
			case DISINFECT -> bare && injury.open() && (care.cleaned() < 2 || care.infection() > 10);
			case POULTICE -> bare && injury.open() && !care.lodged() && (care.cleaned() < 1 || care.infection() > 10 || injury.bleeding() > 2);
			case SALVE, HERB_SALVE -> bare && closing == InjuryType.Closing.BURN_SALVE && !care.closed();
			case WARM -> bare && closing == InjuryType.Closing.WARMTH && !care.closed();
			case STITCH -> bare && !care.lodged() && !care.closed() && injury.severity() >= 20 && closing == InjuryType.Closing.STITCHES;
			case SPLINT -> bone && limb && !care.closed();
			case BANDAGE, RAG -> bare && !care.lodged() && (injury.open() || bone && !limb);
			case UNDRESS -> care.dressed();
			case LISTEN, PRESS, TOURNIQUET, LOOSEN, PACK, SEAL, RELIEVE, PULSE, OPEN, CLAMP, SEW, CLOSE -> false;
		};
	}

	private boolean appliesInside(Injury injury) {
		var care = injury.care();
		Organ organ = injury.type().organ();
		boolean chest = organ == Organ.HEART || organ == Organ.LEFT_LUNG;
		boolean limb = injury.part() != BodyPart.HEAD && injury.part() != BodyPart.TORSO;
		boolean bare = injury.known() && !care.dressed() && !care.closed();
		boolean bleeds = organ == Organ.LIVER || organ == Organ.LEFT_KIDNEY || organ == Organ.ARTERY;
		return switch (this) {
			case OPEN -> injury.known() && !limb && organ != Organ.SPINE && !care.closed() && !care.opened();
			case CLAMP -> bleeds && care.surgery() == Surgery.OPEN && !care.closed();
			case SEW -> care.opened() && !care.closed() && (!bleeds || care.surgery() == Surgery.CLAMPED);
			case CLOSE -> care.opened() && care.closed();
			case RINSE -> care.opened() && (care.cleaned() < 1 || care.infection() > 10);
			case LISTEN -> !injury.known() && chest;
			case PRESS -> !injury.known() && !chest;
			case TOURNIQUET -> bare && organ == Organ.ARTERY && limb;
			case LOOSEN -> care.dressing() == Dressing.TOURNIQUET;
			case PACK -> bare && organ != Organ.LEFT_LUNG && organ != Organ.SPINE;
			case SEAL -> bare && organ == Organ.LEFT_LUNG;
			case RELIEVE -> injury.known() && organ == Organ.LEFT_LUNG && care.strain() >= AIR;
			case SPLINT -> organ == Organ.SPINE && !care.closed(); // a brace
			default -> false;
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
			case EXTRACT -> taken(injury, well >= CAREFUL, 2 - 0.9f * well);
			case PULL_OUT -> taken(injury, false, 2.6f - 1.1f * well);
			case RINSE -> injury.withCare(care.withCleaned(well < 0.4f ? 0 : 1, 4 + 10 * well));
			case DISINFECT -> injury.withCare(care.withCleaned(well < 0.4f ? 1 : 2, 15 + 35 * well));
			case POULTICE -> injury.withCare(care.withCleaned(well < 0.4f ? 0 : 1, 6 + 12 * well)).withBleeding(bleeding * (1 - 0.5f * well));
			case HERB_SALVE -> injury.withCare(care.withClosed(0.5f * well));
			case SALVE, SPLINT, WARM -> injury.withCare(care.withClosed(well));
			case STITCH -> injury.withCare(care.withClosed(well)).withBleeding(bleeding * (0.45f - 0.4f * well));
			case BANDAGE -> injury.withCare(care.withDressing(Dressing.BANDAGE, well));
			case RAG -> injury.withCare(care.withDressing(Dressing.RAG, well));
			case LISTEN, PRESS -> injury.withCare(care.withFound(care.found() || well >= FINDS));
			case TOURNIQUET -> injury.withCare(care.withDressing(Dressing.TOURNIQUET, well).withStrain(0));
			case LOOSEN -> injury.withCare(care.withDressing(Dressing.NONE, 1).withStrain(0)).withBleeding(bleeding * (1.4f - 0.4f * well));
			case PACK -> injury.withCare(care.withDressing(Dressing.GAUZE, well)).withBleeding(bleeding * (1 - 0.4f * well));
			case SEAL -> injury.withCare(care.withDressing(Dressing.SEAL, well));
			case RELIEVE -> injury.withCare(care.withStrain(care.strain() * 0.6f * (1 - well)));
			case PULSE -> injury;
			case OPEN -> injury.withCare(care.cutOpen(8 * (1 - well))).withBleeding(bleeding + 1 + 4 * (1 - well));
			case CLAMP -> injury.withCare(care.withSurgery(Surgery.CLAMPED)).withBleeding(bleeding * (0.35f - 0.3f * well));
			case SEW -> injury.withCare(care.withSurgery(care.surgery()).withClosed(well)).withBleeding(bleeding * (0.5f - 0.5f * well));
			case CLOSE -> injury.withCare(care.withSurgery(Surgery.NONE));
			case UNDRESS -> injury.withCare(care.withDressing(Dressing.NONE, 1)).withBleeding(injury.open() ? bleeding + 3 * (1 - well) : bleeding);
		};
	}

	/** One less in it. The wound opens again; it bleeds most when the last one is gone, which held some of the blood back. */
	private static Injury taken(Injury injury, boolean careful, float bleedsMore) {
		var care = injury.care().lodged() ? injury.care() : injury.care().reopened();
		var left = care.stuck().take(careful);
		float bleeding = Math.max(4, injury.bleeding());
		return injury.withCare(care.withStuck(left)).withBleeding(left.count() > 0 ? bleeding + bleedsMore - 1 : bleeding * bleedsMore);
	}
}
