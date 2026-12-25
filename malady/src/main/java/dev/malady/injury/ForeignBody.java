package dev.malady.injury;

import dev.malady.Malady;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Something that can be stuck in a wound. Worlds are saved with the ids: never rename one. Other mods add theirs with {@link #register}.
 *
 * @param shape  how it looks, and how it comes out
 * @param pain   that each of them adds, 0 to 100
 * @param colour of a slug or a shard, 0xRRGGBB
 */
public record ForeignBody(ResourceLocation id, Shape shape, float pain, int colour) {
	public enum Shape {
		/** Long, and most of it is outside: an arrow. */
		SHAFT,
		/** Small, round and deep inside: a bullet. */
		SLUG,
		/** Small and sharp, often several: a splinter. */
		SHARD;

		/** Whether it is easily overlooked, and hard to get hold of without tweezers. */
		public boolean small() {
			return this != SHAFT;
		}
	}

	private static final Map<String, ForeignBody> ALL = Collections.synchronizedMap(new LinkedHashMap<>());
	/** Also stands for tridents and all that is not known better. */
	public static final ForeignBody ARROW = register(Malady.id("arrow"), Shape.SHAFT, 10, 0x8A6236);

	/** While mods are initialized, on both sides. Its name is the translation {@code malady.foreign_body.<namespace>.<path>}: "bullet inside". */
	public static ForeignBody register(ResourceLocation id, Shape shape, float pain, int colour) {
		ForeignBody body = new ForeignBody(id, shape, pain, colour & 0xFFFFFF);
		if (ALL.putIfAbsent(id.toString(), body) != null) {
			throw new IllegalArgumentException("there is a foreign body " + id + " already");
		}
		return body;
	}

	public static ForeignBody[] values() {
		synchronized (ALL) {
			return ALL.values().toArray(ForeignBody[]::new);
		}
	}

	/** By its whole id, or null. */
	@Nullable
	public static ForeignBody byId(String id) {
		return ALL.get(id);
	}

	public Component title() {
		return Component.translatable("malady.foreign_body." + id.toLanguageKey());
	}
}
