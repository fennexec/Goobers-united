package dev.grimm.tides.content;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.ability.AbilityRegistry;
import dev.grimm.tides.ability.GlyphItem;
import dev.grimm.tides.lifesteal.StolenHeartItem;
import dev.grimm.tides.mythic.FrameItem;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.AshOfMendingItem;
import dev.grimm.tides.patron.Kit;
import dev.grimm.tides.patron.Patron;
import dev.grimm.tides.patron.abilities.Arbiter;
import dev.grimm.tides.patron.abilities.Bulwark;
import dev.grimm.tides.patron.abilities.Drifter;
import dev.grimm.tides.patron.abilities.Farsight;
import dev.grimm.tides.patron.abilities.Hermit;
import dev.grimm.tides.patron.abilities.Marauder;
import dev.grimm.tides.patron.abilities.Mirage;
import dev.grimm.tides.patron.abilities.Wraith;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/** The built-in patrons, their abilities and the items. See docs/ADDING_CONTENT.md to add more. */
public final class TidesContent {

	public static final Patron ARBITER = patron("arbiter", "Counter / Parry");
	public static final Patron BULWARK = patron("bulwark", "Defence / Protection");
	public static final Patron DRIFTER = patron("drifter", "Mobility / Grapple");
	public static final Patron MIRAGE = patron("mirage", "Evasion / Stealth");
	public static final Patron MARAUDER = patron("marauder", "Brawler / Resolve");
	public static final Patron FARSIGHT = patron("farsight", "Ranged / Marking");
	public static final Patron HERMIT = patron("hermit", "Spells / Brand");
	public static final Patron WRAITH = patron("wraith", "Summons / Return");

	/** Every Glyph, by the ability it teaches, in the order the abilities were registered. */
	public static final Map<ResourceLocation, GlyphItem> GLYPHS = new LinkedHashMap<>();

	static {
		registerKit(ARBITER, Arbiter.KIT, GLYPHS);
		registerKit(BULWARK, Bulwark.KIT, GLYPHS);
		registerKit(DRIFTER, Drifter.KIT, GLYPHS);
		registerKit(MIRAGE, Mirage.KIT, GLYPHS);
		registerKit(MARAUDER, Marauder.KIT, GLYPHS);
		registerKit(FARSIGHT, Farsight.KIT, GLYPHS);
		registerKit(HERMIT, Hermit.KIT, GLYPHS);
		registerKit(WRAITH, Wraith.KIT, GLYPHS);
	}

	public static final Item STOLEN_HEART = item(TidesSMP.id("stolen_heart"),
			p -> new StolenHeartItem(p.rarity(Rarity.RARE).stacksTo(16)));
	public static final Item RESONANCE_IN_A_BOTTLE = elixir("resonance_in_a_bottle",
			dev.grimm.tides.patron.Elixirs.Kind.RESONANCE_IN_A_BOTTLE);
	public static final Item ATTUNED_SOUL = elixir("attuned_soul", dev.grimm.tides.patron.Elixirs.Kind.ATTUNED_SOUL);
	public static final Item ASH_OF_MENDING = item(TidesSMP.id("ash_of_mending"),
			p -> new AshOfMendingItem(p.rarity(Rarity.UNCOMMON).stacksTo(16)));

	/** Every crafted Frame, by effect. */
	public static final Map<dev.grimm.tides.frame.FrameEffect, Item> FRAMES = new java.util.EnumMap<>(
			dev.grimm.tides.frame.FrameEffect.class);
	static {
		for (var effect : dev.grimm.tides.frame.FrameEffect.values()) {
			FRAMES.put(effect, item(TidesSMP.id(effect.id()),
					p -> new dev.grimm.tides.frame.EffectFrameItem(p, effect)));
		}
	}

	private TidesContent() {}

	public static void init() {
		Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, TidesSMP.id("tides"), FabricItemGroup.builder()
				.title(Component.translatable("itemGroup.tides"))
				.icon(() -> new ItemStack(GLYPHS.get(Bulwark.WINDBURST.id())))
				.displayItems((parameters, output) -> BuiltInRegistries.ITEM.stream()
						.filter(item -> BuiltInRegistries.ITEM.getKey(item).getNamespace().equals(TidesSMP.MOD_ID))
						// Frames are unique: they are not handed out from a menu.
						.filter(item -> !(item instanceof FrameItem))
						.forEach(output::accept))
				.build());
	}

	private static Patron patron(String name, String theme) {
		ResourceLocation id = TidesSMP.id(name);
		return Registry.register(TidesRegistries.PATRONS, id, new Patron(id, theme));
	}

	/**
	 * Register a patron's abilities, each with the Glyph that teaches it, from any mod: another module
	 * passes its own map. Call during mod initialisation, so that client and server agree.
	 */
	public static void registerKit(Patron patron, Kit kit, Map<ResourceLocation, GlyphItem> glyphs) {
		for (AbilitySlot slot : AbilitySlot.values()) {
			Ability ability = kit.get(slot);
			if (ability == null) {
				continue;
			}
			AbilityRegistry.register(patron, slot, ability);
			Rarity rarity = switch (slot) {
				case PASSIVE -> Rarity.UNCOMMON;
				case UTILITY -> Rarity.RARE;
				case ACTIVE -> Rarity.EPIC;
			};
			glyphs.put(ability.id(), item(ability.id().withPath(glyphName(ability.id())),
					p -> new GlyphItem(p.stacksTo(16).rarity(rarity), ability.id())));
		}
	}

	/** {@code bulwark/windburst} gives the item {@code bulwark_windburst_glyph}. */
	public static String glyphName(ResourceLocation ability) {
		return ability.getPath().replace('/', '_') + "_glyph";
	}

	/** A drinkable elixir that leaves an empty bottle. */
	private static Item elixir(String name, dev.grimm.tides.patron.Elixirs.Kind kind) {
		return item(TidesSMP.id(name), p -> new dev.grimm.tides.patron.ElixirItem(p.rarity(Rarity.RARE).stacksTo(16)
				// Without these a right click does nothing.
				.component(net.minecraft.core.component.DataComponents.CONSUMABLE,
						net.minecraft.world.item.component.Consumables.DEFAULT_DRINK)
				.usingConvertsTo(net.minecraft.world.item.Items.GLASS_BOTTLE), kind));
	}

	private static <T extends Item> T item(ResourceLocation id, Function<Item.Properties, T> factory) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id);
		return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(new Item.Properties().setId(key)));
	}
}
