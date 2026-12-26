package dev.malady.client.dressing;

import dev.malady.Malady;
import dev.malady.client.TreatingClient;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Dressing;
import dev.malady.injury.ForeignBody;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Lodged;
import dev.malady.injury.Surgery;
import dev.malady.injury.Trauma;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** What is seen of wounds, dressings and splints on a player, also while someone is at it. The textures are laid out like a skin. */
public record WoundLook(List<Layer> layers, List<Stuck> stuck) {
	/** One texture on one part; later ones lie on top. */
	public record Layer(BodyPart part, ResourceLocation texture) {
	}

	/**
	 * Something in a wound.
	 *
	 * @param second whether it is in the second wound of the part
	 * @param out    how far one of them is drawn out, 0 to 1
	 */
	public record Stuck(BodyPart part, boolean second, Lodged what, float out) {
	}

	public static final WoundLook NONE = new WoundLook(List.of(), List.of());
	public static final RenderStateDataKey<WoundLook> KEY = RenderStateDataKey.create(() -> "malady wounds");

	/** Arrows that are seen in their wounds. */
	public int arrows() {
		return stuck.stream().filter(each -> each.what.body() == ForeignBody.ARROW).mapToInt(each -> each.what.count()).sum();
	}

	static WoundLook of(AvatarRenderState state) {
		WoundLook look = state.getData(KEY);
		return look == null ? NONE : look;
	}

	private record Seen(Injury injury, boolean second, TreatingClient.Live live) {
		/** Whole dressings hide their wound. */
		boolean hidden() {
			return injury.care().dressed() && live == null;
		}
	}

	public static WoundLook of(Player player, float partialTick) {
		List<Injury> injuries = Trauma.injuries(player).list();
		if (injuries.isEmpty()) {
			return NONE;
		}
		List<TreatingClient.Live> treated = TreatingClient.live(player, partialTick);
		int[] onPart = new int[BodyPart.values().length];
		List<Seen> all = new ArrayList<>();
		for (int i = 0; i < injuries.size(); i++) {
			Injury injury = injuries.get(i);
			TreatingClient.Live live = null;
			for (TreatingClient.Live each : treated) {
				if (each.injury() == i && each.treatment().applies(injury)) {
					live = each;
				}
			}
			all.add(new Seen(injury, onPart[injury.part().ordinal()]++ % 2 == 1, live));
		}
		// The dressing of one wound must not hide another; of two dressings the dirtier one is on top
		all.sort(Comparator.comparing((Seen seen) -> !seen.hidden()).thenComparing(seen -> seen.injury.care().stains()));
		List<Layer> layers = new ArrayList<>();
		List<Stuck> stuck = new ArrayList<>();
		for (Seen seen : all) {
			add(layers, stuck, seen);
		}
		return new WoundLook(layers, stuck);
	}

	private static void add(List<Layer> layers, List<Stuck> stuck, Seen seen) {
		Injury injury = seen.injury;
		var care = injury.care();
		BodyPart part = injury.part();
		Treatment treatment = seen.live == null ? null : seen.live.treatment();
		float progress = seen.live == null ? 0 : seen.live.progress();
		String place = seen.second ? "_b" : "_a";
		if (injury.type().organ() != null) {
			inside(layers, injury, treatment, progress, place);
			return;
		}
		if (!seen.hidden()) {
			boolean bone = injury.type().bone();
			boolean closes = treatment == Treatment.STITCH || treatment == Treatment.SALVE || treatment == Treatment.HERB_SALVE || treatment == Treatment.WARM;
			int closed = injury.type().closing() == InjuryType.Closing.NONE || bone ? 0 : care.closed() ? 4 : closes ? (int) (progress * 4) : 0;
			String size = injury.severity() < 30 ? "_small_" : "_large_";
			layers.add(new Layer(part, injury.type().pictures().withPath(path -> "textures/entity/wound/" + path + size + closed + place + ".png")));
			float flow = injury.flow() * (treatment == Treatment.STITCH ? 1 - progress : 1);
			if (flow > 1.5f) {
				layers.add(new Layer(part, wound("blood_" + (flow > 7 ? 2 : 1) + place)));
			}
			if (injury.infected()) {
				layers.add(new Layer(part, wound("infected" + place)));
			}
			if (injury.open() && !care.closed()) {
				boolean washes = treatment == Treatment.RINSE || treatment == Treatment.DISINFECT || treatment == Treatment.POULTICE;
				int dirt = Math.round((care.cleaned() == 0 ? 3 : washes ? 1 : 0) * (washes ? 1 - progress : 1));
				if (dirt > 0) {
					layers.add(new Layer(part, wound("dirt_" + dirt + place)));
				}
			}
			if (care.lodged()) {
				stuck.add(new Stuck(part, seen.second, care.stuck(), treatment == Treatment.EXTRACT || treatment == Treatment.PULL_OUT ? progress : 0));
			}
		}
		if (injury.type().bone() && care.closed()) {
			layers.add(new Layer(part, dressing("splint")));
		} else if (treatment == Treatment.SPLINT && progress >= 0.5f) { // first the bone is set
			layers.add(new Layer(part, dressing(progress < 0.75f ? "splint_1" : "splint_2")));
		}
		if (care.dressed()) {
			dress(layers, part, care.dressing(), care.stains(), treatment == Treatment.UNDRESS ? 1 - progress : 1);
		} else if (treatment == Treatment.BANDAGE || treatment == Treatment.RAG) {
			dress(layers, part, treatment == Treatment.RAG ? Dressing.RAG : Dressing.BANDAGE, 0, progress);
		}
	}

	/** Of an organ's injury nothing is seen but an artery's blood, and what was put on. */
	private static void inside(List<Layer> layers, Injury injury, Treatment treatment, float progress, String place) {
		if (!injury.type().hidden() && injury.flow() > 1.5f) {
			layers.add(new Layer(injury.part(), wound("blood_" + (injury.flow() > 7 ? 2 : 1) + place)));
		}
		var care = injury.care();
		int open = treatment == Treatment.OPEN ? Math.round(progress * 3) : care.opened() ? 3 : 0;
		if (treatment == Treatment.CLOSE && progress > 0.2f) {
			layers.add(new Layer(injury.part(), wound("deep_wound_large_" + Math.min(4, 1 + (int) (progress * 3.5f)) + place)));
		} else if (open > 0) {
			boolean clamped = care.surgery() == Surgery.CLAMPED && !care.closed() || treatment == Treatment.CLAMP && progress > 0.4f;
			layers.add(new Layer(injury.part(), wound("incision_" + (clamped ? "clamped" : String.valueOf(open)) + place)));
		}
		Dressing dressing = progress <= 0.5f ? injury.care().dressing() : switch (treatment) {
			case PACK -> Dressing.GAUZE;
			case SEAL -> Dressing.SEAL;
			case TOURNIQUET -> Dressing.TOURNIQUET;
			case null, default -> injury.care().dressing();
		};
		if (dressing != Dressing.NONE) {
			layers.add(new Layer(injury.part(), dressing(dressing.getSerializedName())));
		}
	}

	private static void dress(List<Layer> layers, BodyPart part, Dressing dressing, int stains, float how) {
		String name = (dressing == Dressing.RAG ? "rag_" : "bandage_") + stains;
		int rows = (int) (how * 4 + 0.01f);
		if (rows > 0) {
			layers.add(new Layer(part, dressing(rows >= 4 ? name : name + "_" + rows)));
		}
	}

	private static ResourceLocation wound(String name) {
		return Malady.id("textures/entity/wound/" + name + ".png");
	}

	private static ResourceLocation dressing(String name) {
		return Malady.id("textures/entity/dressing/" + name + ".png");
	}
}
