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
import dev.grimm.tides.platform.Reg;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/** The built-in patrons, their abilities and the items. See docs/ADDING_CONTENT.md to add more. */
public final class TidesContent {

	public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(TidesSMP.MOD_ID);
	private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, TidesSMP.MOD_ID);

	public static final Patron ARBITER = patron("arbiter", "Counter / Parry");
	public static final Patron BULWARK = patron("bulwark", "Defence / Protection");
	public static final Patron DRIFTER = patron("drifter", "Mobility / Grapple");
	public static final Patron MIRAGE = patron("mirage", "Evasion / Stealth");
	public static final Patron MARAUDER = patron("marauder", "Brawler / Resolve");
	public static final Patron FARSIGHT = patron("farsight", "Ranged / Marking");
	public static final Patron HERMIT = patron("hermit", "Spells / Brand");
	public static final Patron WRAITH = patron("wraith", "Summons / Return");

	/** Every Glyph, by the ability it teaches, in the order the abilities were registered. */
	public static final Map<ResourceLocation, DeferredItem<GlyphItem>> GLYPHS = new LinkedHashMap<>();

	static {
		registerKit(ITEMS, ARBITER, Arbiter.KIT, GLYPHS);
		registerKit(ITEMS, BULWARK, Bulwark.KIT, GLYPHS);
		registerKit(ITEMS, DRIFTER, Drifter.KIT, GLYPHS);
		registerKit(ITEMS, MIRAGE, Mirage.KIT, GLYPHS);
		registerKit(ITEMS, MARAUDER, Marauder.KIT, GLYPHS);
		registerKit(ITEMS, FARSIGHT, Farsight.KIT, GLYPHS);
		registerKit(ITEMS, HERMIT, Hermit.KIT, GLYPHS);
		registerKit(ITEMS, WRAITH, Wraith.KIT, GLYPHS);
	}

	public static final DeferredItem<Item> STOLEN_HEART = item(("stolen_heart"),
			p -> new StolenHeartItem(p.rarity(Rarity.RARE).stacksTo(16)));
	public static final DeferredItem<Item> RESONANCE_IN_A_BOTTLE = elixir("resonance_in_a_bottle",
			dev.grimm.tides.patron.Elixirs.Kind.RESONANCE_IN_A_BOTTLE);
	public static final DeferredItem<Item> ATTUNED_SOUL = elixir("attuned_soul", dev.grimm.tides.patron.Elixirs.Kind.ATTUNED_SOUL);
	public static final DeferredItem<Item> ASH_OF_MENDING = item(("ash_of_mending"),
			p -> new AshOfMendingItem(p.rarity(Rarity.UNCOMMON).stacksTo(16)));

	/** Every crafted Frame, by effect. */
	public static final Map<dev.grimm.tides.frame.FrameEffect, DeferredItem<dev.grimm.tides.frame.EffectFrameItem>> FRAMES = new java.util.EnumMap<>(
			dev.grimm.tides.frame.FrameEffect.class);

	static {
		for (var effect : dev.grimm.tides.frame.FrameEffect.values()) {
			FRAMES.put(effect, item(effect.id(),
					p -> new dev.grimm.tides.frame.EffectFrameItem(p, effect)));
		}
	}

	private TidesContent() {}

	public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB = TABS.register("tides", () -> CreativeModeTab.builder()
			.title(Component.translatable("itemGroup.tides"))
			.icon(() -> new ItemStack(GLYPHS.get(Bulwark.WINDBURST.id()).get()))
			.displayItems((parameters, output) -> net.minecraft.core.registries.BuiltInRegistries.ITEM.stream()
					.filter(item -> net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).getNamespace().equals(TidesSMP.MOD_ID))
					// Frames are unique: they are not handed out from a menu.
					.filter(item -> !(item instanceof FrameItem))
					.forEach(output::accept))
			.build());

	public static void init(IEventBus modBus) {
		ITEMS.register(modBus);
		TABS.register(modBus);
	}

	private static Patron patron(String name, String theme) {
		ResourceLocation id = TidesSMP.id(name);
		return Reg.queue(TidesRegistries.PATRON_KEY, id, new Patron(id, theme));
	}

	/**
	 * Register a patron's abilities, each with the Glyph that teaches it, into any mod's item register:
	 * another module passes its own. Call while mods are constructed, so that client and server agree.
	 */
	public static void registerKit(DeferredRegister.Items items, Patron patron, Kit kit,
			Map<ResourceLocation, DeferredItem<GlyphItem>> glyphs) {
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
			glyphs.put(ability.id(), items.register(glyphName(ability.id()),
					() -> new GlyphItem(new Item.Properties().stacksTo(16).rarity(rarity), ability.id())));
		}
	}

	/** {@code bulwark/windburst} gives the item {@code bulwark_windburst_glyph}. */
	public static String glyphName(ResourceLocation ability) {
		return ability.getPath().replace('/', '_') + "_glyph";
	}

	/** A drinkable elixir that leaves an empty bottle. */
	private static DeferredItem<Item> elixir(String name, dev.grimm.tides.patron.Elixirs.Kind kind) {
		return item(name, p -> new dev.grimm.tides.patron.ElixirItem(p.rarity(Rarity.RARE).stacksTo(16), kind));
	}

	private static <T extends Item> DeferredItem<T> item(String name, Function<Item.Properties, T> factory) {
		return ITEMS.register(name, () -> factory.apply(new Item.Properties()));
	}
}
