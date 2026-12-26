package dev.malady.injury;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import dev.malady.Malady;
import dev.malady.anatomy.Organ;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Kinds of injury. All values are for the worst case, severity 100. Worlds are saved with the ids: never rename one.
 * Other mods add theirs with {@link #register}.
 */
public final class InjuryType implements StringRepresentable {
	/** What it takes until the wound is closed. */
	public enum Closing {
		/** Nothing: it only needs time. */
		NONE,
		STITCHES,
		BURN_SALVE,
		WARMTH,
		/** It is a broken bone: also nobody runs on it, and a dressing helps the head and the torso. */
		SPLINT
	}

	/** How it is drawn from near, where it is treated by hand. */
	public enum Look {
		BRUISE, BURN, FROSTBITE, BITE, SCRATCHES, CUT, DEEP_CUT,
		/** Small and round, as of a bullet. */
		HOLE
	}

	private static final Map<String, InjuryType> ALL = Collections.synchronizedMap(new LinkedHashMap<>());

	public static final InjuryType BRUISE = own("bruise", new Properties().pain(15).impairment(0.4f).healing(12).merges().look(Look.BRUISE));
	public static final InjuryType SCRATCH = own("scratch", new Properties().bleeding(1.5f, 8).pain(8).impairment(0.1f).healing(12).germs(1).merges().look(Look.SCRATCHES));
	public static final InjuryType LACERATION = own("laceration", new Properties().bleeding(13, 4).pain(25).impairment(0.4f).healing(2.2f).germs(5.5f).closedBy(Closing.STITCHES).look(Look.CUT));
	public static final InjuryType DEEP_WOUND = own("deep_wound", new Properties().bleeding(20, 3).pain(40).impairment(0.6f).healing(1.5f).germs(6).closedBy(Closing.STITCHES).look(Look.DEEP_CUT));
	public static final InjuryType BITE = own("bite", new Properties().bleeding(8, 4).pain(30).impairment(0.4f).healing(2).germs(14).closedBy(Closing.STITCHES).look(Look.BITE));
	public static final InjuryType BURN = own("burn", new Properties().pain(45).impairment(0.4f).healing(2).germs(5).merges().closedBy(Closing.BURN_SALVE).look(Look.BURN));
	public static final InjuryType BROKEN_BONE = own("broken_bone", new Properties().pain(60).impairment(1).healing(0.8f).merges().closedBy(Closing.SPLINT).look(Look.BRUISE));
	public static final InjuryType FROSTBITE = own("frostbite", new Properties().pain(35).impairment(0.5f).healing(1.5f).germs(3).merges().closedBy(Closing.WARMTH).look(Look.FROSTBITE));

	/** Bright blood in spurts: seconds count. Closes by itself only when nothing flows through it. */
	public static final InjuryType TORN_ARTERY = own("torn_artery", new Properties().bleeding(40, 2).pain(25).impairment(0.3f).healing(2.5f).merges().of(Organ.ARTERY));
	/** Air gets in beside it and presses it together. */
	public static final InjuryType HURT_LUNG = own("hurt_lung", new Properties().bleeding(5, 0.8f).pain(35).impairment(0.5f).healing(1.6f).merges().look(Look.HOLE).of(Organ.LEFT_LUNG));
	public static final InjuryType HURT_HEART = own("hurt_heart", new Properties().bleeding(22, 0.6f).pain(45).impairment(0.6f).healing(1.2f).merges().of(Organ.HEART));
	public static final InjuryType HURT_LIVER = own("hurt_liver", new Properties().bleeding(16, 0.5f).pain(35).impairment(0.3f).healing(1.4f).merges().of(Organ.LIVER));
	public static final InjuryType HURT_KIDNEY = own("hurt_kidney", new Properties().bleeding(15, 0.5f).pain(60).impairment(0.3f).healing(1.4f).merges().of(Organ.LEFT_KIDNEY));
	public static final InjuryType HURT_STOMACH = own("hurt_stomach", new Properties().bleeding(4, 1.2f).pain(35).impairment(0.3f).healing(1.4f).germs(7).merges().of(Organ.STOMACH));
	public static final InjuryType HURT_GUTS = own("hurt_guts", new Properties().bleeding(4, 1.2f).pain(35).impairment(0.3f).healing(1.4f).germs(8).merges().of(Organ.GUTS));
	/** The legs give way until it is better. */
	public static final InjuryType HURT_SPINE = own("hurt_spine", new Properties().pain(60).impairment(0.4f).healing(1.6f).merges().closedBy(Closing.SPLINT).look(Look.BRUISE).of(Organ.SPINE));

	public static final Codec<InjuryType> CODEC = Codec.STRING.comapFlatMap(id -> {
		InjuryType type = byId(id);
		return type == null ? DataResult.error(() -> "Unknown injury " + id) : DataResult.success(type);
	}, InjuryType::getSerializedName);

	/** By id, so that the order in which mods are loaded does not matter. */
	static final StreamCodec<ByteBuf, InjuryType> STREAM_CODEC = ByteBufCodecs.STRING_UTF8.map(id -> {
		InjuryType type = byId(id);
		if (type == null) {
			throw new IllegalArgumentException("Unknown injury " + id + ": the server and the client need the same mods");
		}
		return type;
	}, InjuryType::getSerializedName);

	/** What an injury does. Without anything it is there, does nothing and heals within eight minutes. */
	public static final class Properties {
		private float bleeding;
		private float clotting = 4;
		private float pain;
		private float impairment;
		private float healing = 12;
		private float germs;
		private boolean merges;
		private Closing closing = Closing.NONE;
		private Look look = Look.CUT;
		private InjuryType pictures;
		private Organ organ;

		/**
		 * @param amount   blood lost at first, % a minute; the worst of Malady is 20
		 * @param clotting by how much that falls each minute
		 */
		public Properties bleeding(float amount, float clotting) {
			bleeding = amount;
			this.clotting = clotting;
			return this;
		}

		/** 0 to 100. */
		public Properties pain(float pain) {
			this.pain = pain;
			return this;
		}

		/** How much of the body part's use is lost, 0 to 1. */
		public Properties impairment(float lost) {
			impairment = lost;
			return this;
		}

		/** Severity healed each minute without treatment. */
		public Properties healing(float healing) {
			this.healing = healing;
			return this;
		}

		/** How fast it gets infected if nothing is done, a minute; the body copes with 3. With 0 the skin is whole: nothing to clean or to bandage. */
		public Properties germs(float germs) {
			this.germs = germs;
			return this;
		}

		public Properties closedBy(Closing closing) {
			this.closing = closing;
			return this;
		}

		/** Several on one part grow into one, as burns do. */
		public Properties merges() {
			merges = true;
			return this;
		}

		public Properties look(Look look) {
			this.look = look;
			return this;
		}

		/**
		 * It is an injury of an organ, which no bandage reaches: dressed, it means packed, sealed or tied off. All but arteries and the spine have to be found first.
		 * Germs then come from inside, as from the guts.
		 */
		public Properties of(Organ organ) {
			this.organ = organ;
			return this;
		}

		/** On the body it looks like this one, instead of having textures of its own. */
		public Properties looksLike(InjuryType other) {
			pictures = other;
			return this;
		}
	}

	private final ResourceLocation id;
	private final float bleeding;
	private final float clotting;
	private final float pain;
	private final float impairment;
	private final float healing;
	private final float germs;
	private final boolean merges;
	private final Closing closing;
	private final Look look;
	private final ResourceLocation pictures;
	private final Organ organ;

	private InjuryType(ResourceLocation id, Properties properties) {
		this.id = id;
		bleeding = properties.bleeding;
		clotting = properties.clotting;
		pain = properties.pain;
		impairment = properties.impairment;
		healing = properties.healing;
		germs = properties.germs;
		merges = properties.merges;
		closing = properties.closing;
		look = properties.look;
		organ = properties.organ;
		pictures = properties.pictures == null ? id : properties.pictures.pictures;
	}

	private static InjuryType own(String path, Properties properties) {
		return register(Malady.id(path), properties);
	}

	/**
	 * While mods are initialized, on both sides. Its name is the translation {@code malady.injury.<namespace>.<path>}. Unless it
	 * {@linkplain Properties#looksLike looks like} another one, its textures are {@code <namespace>:textures/entity/wound/<path>_<small|large>_<closed>_<a|b>.png},
	 * laid out like a skin; closed goes from 0 to 4, and is always 0 for what is closed by nothing or by a splint.
	 */
	public static InjuryType register(ResourceLocation id, Properties properties) {
		InjuryType type = new InjuryType(id, properties);
		if (ALL.putIfAbsent(type.getSerializedName(), type) != null) {
			throw new IllegalArgumentException("there is an injury " + id + " already");
		}
		return type;
	}

	/** Malady's first, then those of other mods. */
	public static InjuryType[] values() {
		synchronized (ALL) {
			return ALL.values().toArray(InjuryType[]::new);
		}
	}

	/** One of Malady's by the name of its constant. */
	public static InjuryType valueOf(String name) {
		InjuryType type = byId(name.toLowerCase(Locale.ROOT));
		if (type == null) {
			throw new IllegalArgumentException("no injury " + name);
		}
		return type;
	}

	/** By what {@link #getSerializedName} gives, or null. */
	@Nullable
	public static InjuryType byId(String id) {
		return ALL.get(id);
	}

	public ResourceLocation id() {
		return id;
	}

	/** What worlds are saved with: Malady's own have no namespace. */
	@Override
	public String getSerializedName() {
		return id.getNamespace().equals(Malady.ID) ? id.getPath() : id.toString();
	}

	public Component title() {
		return Component.translatable("malady.injury." + (id.getNamespace().equals(Malady.ID) ? id.getPath() : id.toLanguageKey()));
	}

	@Override
	public String toString() {
		return getSerializedName();
	}

	public Closing closing() {
		return closing;
	}

	public Look look() {
		return look;
	}

	/** Whose textures are seen on the body: see {@link #register}. */
	public ResourceLocation pictures() {
		return pictures;
	}

	/** Whose injury it is, or null for one of skin, flesh or a limb's bone. Of two that are alike it is always the left one. */
	@Nullable
	public Organ organ() {
		return organ;
	}

	/** Whether nobody sees it from outside, see {@link Injury#known}. */
	public boolean hidden() {
		return organ != null && organ != Organ.ARTERY && organ != Organ.SPINE;
	}

	/** Whether it is a broken bone of some kind. */
	public boolean bone() {
		return closing == Closing.SPLINT;
	}

	boolean merges() {
		return merges;
	}

	/** Blood lost at first, % a minute. */
	float bleeding() {
		return bleeding;
	}

	/** By how much the bleeding falls each minute. */
	float clotting() {
		return clotting;
	}

	float pain() {
		return pain;
	}

	/** How much of the body part's use is lost, 0 to 1. */
	float impairment() {
		return impairment;
	}

	/** Severity healed each minute without treatment. */
	float healing() {
		return healing;
	}

	/** How fast it gets infected if nothing is done, a minute. */
	float germs() {
		return germs;
	}
}
