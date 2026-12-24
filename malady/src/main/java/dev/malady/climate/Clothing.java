package dev.malady.climate;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.malady.Malady;
import dev.malady.wear.Wearing;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/**
 * How well something keeps warm and dry when worn. From {@code data/<namespace>/malady/clothing/*.json}, so data packs and other mods can add theirs.
 *
 * @param warmth  by how many °C it may be colder
 * @param dryness the part of the rain that it keeps off, 0 to 1; a whole set adds up
 */
public record Clothing(HolderSet<Item> items, float warmth, float dryness) {
	public static final ResourceKey<Registry<Clothing>> REGISTRY = ResourceKey.createRegistryKey(Malady.id("clothing"));

	public static final Codec<Clothing> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			RegistryCodecs.homogeneousList(Registries.ITEM).fieldOf("items").forGetter(Clothing::items),
			Codec.floatRange(0, 50).optionalFieldOf("warmth", 0f).forGetter(Clothing::warmth),
			Codec.floatRange(0, 1).optionalFieldOf("dryness", 0f).forGetter(Clothing::dryness)
	).apply(instance, Clothing::new));

	private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

	/** What an item does. Any other thing that is worn there keeps a little warm. */
	public static Optional<Clothing> of(ItemStack stack, HolderLookup.Provider registries) {
		if (stack.isEmpty()) {
			return Optional.empty();
		}
		Optional<Clothing> described = registries.lookup(REGISTRY).flatMap(lookup ->
				lookup.listElements().map(holder -> holder.value()).filter(clothing -> stack.is(clothing.items())).findFirst());
		if (described.isPresent()) {
			return described;
		}
		var worn = stack.get(DataComponents.EQUIPPABLE);
		return worn == null || !java.util.List.of(SLOTS).contains(worn.slot()) ? Optional.empty()
				: Optional.of(new Clothing(HolderSet.direct(stack.getItemHolder()), 1, 0));
	}

	/** All that a player wears. */
	record Outfit(Map<EquipmentSlot, Float> warmth, float dryness) {
		static final Outfit NONE = new Outfit(Map.of(), 0);

		static Outfit of(Player player) {
			Map<EquipmentSlot, Float> warmth = new EnumMap<>(EquipmentSlot.class);
			float dryness = 0;
			for (EquipmentSlot slot : SLOTS) {
				var clothing = Clothing.of(player.getItemBySlot(slot), player.level().registryAccess());
				if (clothing.isPresent()) {
					warmth.put(slot, clothing.get().warmth);
					dryness += clothing.get().dryness;
				}
			}
			for (var worn : Wearing.all(player).entrySet()) { // counts together with the armor there
				var clothing = Clothing.of(worn.getValue(), player.level().registryAccess());
				if (clothing.isPresent()) {
					warmth.merge(worn.getKey().warms(), clothing.get().warmth, Float::sum);
					dryness += clothing.get().dryness;
				}
			}
			return new Outfit(warmth, Math.min(1, dryness));
		}

		float at(EquipmentSlot slot) {
			return warmth.getOrDefault(slot, 0f);
		}

		float total() {
			float sum = 0;
			for (float each : warmth.values()) {
				sum += each;
			}
			return sum;
		}
	}
}
