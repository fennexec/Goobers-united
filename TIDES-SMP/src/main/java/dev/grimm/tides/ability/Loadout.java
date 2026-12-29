package dev.grimm.tides.ability;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.grimm.tides.patron.AbilitySlot;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One player's abilities: every one they have learned from a Glyph, in the order learned, and the
 * one chosen for each slot. Replace the whole record through {@link LoadoutService}.
 */
public record Loadout(List<Identifier> known, Map<AbilitySlot, Identifier> equipped) {

	public static final Loadout EMPTY = new Loadout(List.of(), Map.of());

	public static final Codec<Loadout> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Identifier.CODEC.listOf().optionalFieldOf("known", List.of()).forGetter(Loadout::known),
			Codec.unboundedMap(AbilitySlot.CODEC, Identifier.CODEC).optionalFieldOf("equipped", Map.of())
					.forGetter(Loadout::equipped)
	).apply(instance, Loadout::new));

	public static final StreamCodec<ByteBuf, Loadout> STREAM_CODEC = StreamCodec.composite(
			Identifier.STREAM_CODEC.apply(ByteBufCodecs.list()), Loadout::known,
			ByteBufCodecs.map(HashMap::new, AbilitySlot.STREAM_CODEC, Identifier.STREAM_CODEC),
			loadout -> new HashMap<>(loadout.equipped()),
			Loadout::new);

	public Loadout {
		known = List.copyOf(known);
		equipped = equipped.isEmpty() ? Map.of() : Map.copyOf(new EnumMap<>(equipped));
	}

	public boolean knows(Identifier ability) {
		return known.contains(ability);
	}

	public @Nullable Identifier equipped(AbilitySlot slot) {
		return equipped.get(slot);
	}

	public boolean isEquipped(Identifier ability) {
		return equipped.containsValue(ability);
	}

	public Loadout learn(Identifier ability) {
		if (knows(ability)) {
			return this;
		}
		List<Identifier> more = new ArrayList<>(known);
		more.add(ability);
		return new Loadout(more, equipped);
	}

	/** Forget an ability, taking it out of its slot too. */
	public Loadout forget(Identifier ability) {
		List<Identifier> fewer = new ArrayList<>(known);
		fewer.remove(ability);
		Map<AbilitySlot, Identifier> slots = new HashMap<>(equipped);
		slots.values().removeIf(ability::equals);
		return new Loadout(fewer, slots);
	}

	/** Put an ability in a slot, or empty the slot with {@code null}. */
	public Loadout equip(AbilitySlot slot, @Nullable Identifier ability) {
		Map<AbilitySlot, Identifier> slots = new HashMap<>(equipped);
		if (ability == null) {
			slots.remove(slot);
		} else {
			slots.put(slot, ability);
		}
		return new Loadout(known, slots);
	}
}
