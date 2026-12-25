package dev.grimm.tides.content;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.lifesteal.StolenHeartItem;
import dev.grimm.tides.mythic.FrameItem;
import dev.grimm.tides.patron.AshOfMendingItem;
import dev.grimm.tides.patron.Patron;
import dev.grimm.tides.patron.RuneOfFateItem;
import dev.grimm.tides.patron.abilities.Arbiter;
import dev.grimm.tides.patron.abilities.Bulwark;
import dev.grimm.tides.patron.abilities.Drifter;
import dev.grimm.tides.patron.abilities.Mirage;
import dev.grimm.tides.patron.SoulItem;
import dev.grimm.tides.patron.TotemItem;
import dev.grimm.tides.patron.TotemStage;
import dev.grimm.tides.patron.UpgradeItem;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;

import java.util.function.Function;

/** The built-in patrons and items. See docs/ADDING_CONTENT.md to add more. */
public final class TidesContent {

	public static final Patron ARBITER = patron("arbiter", "Counter / Parry", 1, 0.10F);
	public static final Patron BULWARK = patron("bulwark", "Defence / Protection", 2, 0.05F);
	public static final Patron DRIFTER = patron("drifter", "Mobility / Grapple", 1, 0.10F);
	public static final Patron MIRAGE = patron("mirage", "Evasion / Stealth", 1, 0.10F);

	public static final Patron MARAUDER = patron("marauder", "Brawler / Resolve", 1, 0.10F);
	public static final Patron FARSIGHT = patron("farsight", "Ranged / Marking", 1, 0.10F);
	public static final Patron HERMIT = patron("hermit", "Spells / Brand", 1, 0.10F);
	public static final Patron WRAITH = patron("wraith", "Summons / Return", 1, 0.10F);

	public static final TotemItem MARAUDER_TOTEM = totem("marauder_totem", MARAUDER, dev.grimm.tides.patron.abilities.Marauder.ABILITIES);
	public static final TotemItem FARSIGHT_TOTEM = totem("farsight_totem", FARSIGHT, dev.grimm.tides.patron.abilities.Farsight.ABILITIES);
	public static final TotemItem HERMIT_TOTEM = totem("hermit_totem", HERMIT, dev.grimm.tides.patron.abilities.Hermit.ABILITIES);
	public static final TotemItem WRAITH_TOTEM = totem("wraith_totem", WRAITH, dev.grimm.tides.patron.abilities.Wraith.ABILITIES);

	public static final TotemItem ARBITER_TOTEM = totem("arbiter_totem", ARBITER, Arbiter.ABILITIES);
	public static final TotemItem BULWARK_TOTEM = totem("bulwark_totem", BULWARK, Bulwark.ABILITIES);
	public static final TotemItem DRIFTER_TOTEM = totem("drifter_totem", DRIFTER, Drifter.ABILITIES);
	public static final TotemItem MIRAGE_TOTEM = totem("mirage_totem", MIRAGE, Mirage.ABILITIES);




	public static final Item SEED_OF_LIFE = item(TidesSMP.id("seed_of_life"),
			p -> new UpgradeItem(p.rarity(Rarity.RARE), TotemStage.PASSIVE, TotemStage.UTILITY));
	public static final Item DEMON_HEART = item(TidesSMP.id("demon_heart"),
			p -> new UpgradeItem(p.rarity(Rarity.EPIC), TotemStage.UTILITY, TotemStage.ACTIVE));
	public static final Item SOUL_OF_THE_END = item(TidesSMP.id("soul_of_the_end"),
			p -> new SoulItem(p.rarity(Rarity.EPIC).stacksTo(1)));

	public static final Item STOLEN_HEART = item(TidesSMP.id("stolen_heart"),
			p -> new StolenHeartItem(p.rarity(Rarity.RARE).stacksTo(16)));

	public static final Item RUNE_OF_FATE = item(TidesSMP.id("rune_of_fate"),
			p -> new RuneOfFateItem(p.rarity(Rarity.RARE).stacksTo(16)));


	public static final Item RESONANCE_IN_A_BOTTLE = elixir("resonance_in_a_bottle",
			dev.grimm.tides.patron.Elixirs.Kind.RESONANCE_IN_A_BOTTLE);
	public static final Item ATTUNED_SOUL = elixir("attuned_soul", dev.grimm.tides.patron.Elixirs.Kind.ATTUNED_SOUL);

	public static final Item ASH_OF_MENDING = item(TidesSMP.id("ash_of_mending"),
			p -> new AshOfMendingItem(p.rarity(Rarity.UNCOMMON).stacksTo(16)));

	/** Every crafted Frame, by effect. */
	public static final java.util.Map<dev.grimm.tides.frame.FrameEffect, Item> FRAMES = new java.util.EnumMap<>(
			dev.grimm.tides.frame.FrameEffect.class);
	static {
		for (var effect : dev.grimm.tides.frame.FrameEffect.values()) {
			FRAMES.put(effect, item(TidesSMP.id(effect.id()),
					p -> new dev.grimm.tides.frame.EffectFrameItem(p, effect)));
		}
	}

	private TidesContent() {}

	public static void init() {
		Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, TidesSMP.id("tides"), FabricCreativeModeTab.builder()
				.title(Component.translatable("itemGroup.tides"))
				.icon(() -> new ItemStack(ARBITER_TOTEM))
				.displayItems((parameters, output) -> BuiltInRegistries.ITEM.stream()
						.filter(item -> BuiltInRegistries.ITEM.getKey(item).getNamespace().equals(TidesSMP.MOD_ID))
						// Frames are unique: they are not handed out from a menu.
						.filter(item -> !(item instanceof FrameItem))

						.forEach(output::accept))
				.build());
	}

	private static Patron patron(String name, String theme, int domainHearts, float domainRegeneration) {
		Identifier id = TidesSMP.id(name);
		return Registry.register(TidesRegistries.PATRONS, id, new Patron(id, theme, domainHearts, domainRegeneration));
	}

	private static TotemItem totem(String name, Patron patron, TotemItem.Abilities abilities) {
		return registerTotem(TidesSMP.id(name), patron, abilities);
	}

	/** Register a new Totem for any patron, including one added by another module. */
	public static TotemItem registerTotem(Identifier id, Patron patron, TotemItem.Abilities abilities) {
		return item(id, p -> new TotemItem(p.stacksTo(1).rarity(Rarity.UNCOMMON), patron, abilities));
	}

	/** A drinkable elixir that leaves an empty bottle. */
	private static Item elixir(String name, dev.grimm.tides.patron.Elixirs.Kind kind) {
		return item(TidesSMP.id(name), p -> new dev.grimm.tides.patron.ElixirItem(p.rarity(Rarity.RARE).stacksTo(16)
				.usingConvertsTo(net.minecraft.world.item.Items.GLASS_BOTTLE)
				.component(net.minecraft.core.component.DataComponents.CONSUMABLE,
						net.minecraft.world.item.component.Consumable.builder().consumeSeconds(1.6F)
								.animation(net.minecraft.world.item.ItemUseAnimation.DRINK)
								.sound(net.minecraft.sounds.SoundEvents.GENERIC_DRINK).build()), kind));
	}

	private static <T extends Item> T item(Identifier id, Function<Item.Properties, T> factory) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id);
		return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(new Item.Properties().setId(key)));
	}
}
