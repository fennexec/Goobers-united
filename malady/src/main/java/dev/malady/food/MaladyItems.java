package dev.malady.food;

import dev.malady.Malady;
import dev.malady.body.BodyStat;
import dev.malady.device.Devices;
import dev.malady.treatment.CareItem;
import dev.malady.wear.SmartWatch;
import dev.malady.wear.WearSlots;
import dev.malady.wear.Wearable;
import dev.malady.treatment.Medicine;
import dev.malady.water.Water;
import dev.malady.water.WaterFilter;
import dev.malady.water.WaterVessel;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.item.component.Consumables;
import net.minecraft.world.item.equipment.ArmorMaterial;
import net.minecraft.world.item.equipment.ArmorType;
import net.minecraft.world.item.equipment.EquipmentAssets;

import java.util.Map;
import java.util.function.Function;

/** Malady's items. */
public final class MaladyItems {
	/** As long as it takes to be seen. {@link Medicine} makes the sounds itself. */
	public static final Consumable PILL = Consumables.defaultFood().consumeSeconds(2).hasConsumeParticles(false)
			.sound(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.EMPTY)).build();

	/** Boiled water: a water bottle from a furnace, smoker or campfire. Never makes ill. */
	public static final Item CLEAN_WATER_BOTTLE = register("clean_water_bottle", Item::new, new Item.Properties().stacksTo(16)
			.component(DataComponents.CONSUMABLE, Consumables.DEFAULT_DRINK).craftRemainder(Items.GLASS_BOTTLE).usingConvertsTo(Items.GLASS_BOTTLE));

	/** The first one can make, without any metal. */
	public static final Item WATERSKIN = register("waterskin", properties -> new WaterVessel(properties, 3, true), drink());
	/** Of metal, so that it can lie on a campfire. */
	public static final Item CANTEEN = register("canteen", properties -> new WaterVessel(properties, 6, true), drink());
	/** From over a campfire, see {@link dev.malady.water.HangingBucketBlock}. */
	public static final Item CLEAN_WATER_BUCKET = register("clean_water_bucket", properties -> new WaterVessel(properties, Water.BUCKET, false),
			drink().component(Water.COMPONENT, new Water(Water.BUCKET, true)));
	public static final Item WATER_FILTER = register("water_filter", WaterFilter::new, new Item.Properties());

	public static final Item RAG = register("rag");
	/** What is left of a used rag, to be washed. */
	public static final Item DIRTY_RAG = register("dirty_rag");
	public static final Item BANDAGE = register("bandage");
	public static final Item DISINFECTANT = register("disinfectant");
	public static final Item TWEEZERS = register("tweezers", Item::new, new Item.Properties().durability(48));
	public static final Item SUTURE_KIT = register("suture_kit");
	public static final Item SPLINT = register("splint");
	/** To hear what is wrong in a chest. */
	public static final Item STETHOSCOPE = register("stethoscope", Item::new, new Item.Properties().stacksTo(1));
	public static final Item TOURNIQUET = register("tourniquet", Item::new, new Item.Properties().stacksTo(16));
	public static final Item GAUZE = register("gauze");
	public static final Item CHEST_SEAL = register("chest_seal", Item::new, new Item.Properties().stacksTo(16));
	/** Hollow, against the pressure of air around a lung. */
	public static final Item CHEST_NEEDLE = register("chest_needle", Item::new, new Item.Properties().stacksTo(16));
	/** For surgery, see {@link dev.malady.treatment.Operating}. */
	public static final Item SCALPEL = register("scalpel", Item::new, new Item.Properties().durability(24));
	public static final Item CLAMP = register("clamp", Item::new, new Item.Properties().durability(24));
	public static final Item BURN_SALVE = register("burn_salve");
	public static final Item PAINKILLERS = register("painkillers", properties -> new Medicine(properties, BodyStat.PAIN_RELIEF, 30, true), pills());
	public static final Item ANTIBIOTICS = register("antibiotics", properties -> new Medicine(properties, BodyStat.ANTIBIOTICS, 20, false), pills());

	public static final Item EMPTY_BLOOD_BAG = register("empty_blood_bag", properties -> new CareItem(properties, CareItem.Use.DRAW), new Item.Properties().stacksTo(16));
	/** Spoils outside a medical fridge. */
	public static final Item BLOOD_BAG = register("blood_bag", properties -> new CareItem(properties, CareItem.Use.GIVE), new Item.Properties().stacksTo(1));
	/** Has to be chilled in a medical fridge. */
	public static final Item COLD_PACK = register("cold_pack", properties -> new CareItem(properties, CareItem.Use.COOL), new Item.Properties().stacksTo(1));

	/** Knitted: warm in winter as long as it stays dry. */
	private static final ArmorMaterial WOOL = new ArmorMaterial(4, Map.of(ArmorType.HELMET, 1, ArmorType.CHESTPLATE, 1, ArmorType.LEGGINGS, 1, ArmorType.BOOTS, 1), 12,
			SoundEvents.ARMOR_EQUIP_LEATHER, 0, 0, ItemTags.WOOL, ResourceKey.create(EquipmentAssets.ROOT_ID, Malady.id("wool")));
	public static final Item WOOL_CAP = register("wool_cap", Item::new, new Item.Properties().humanoidArmor(WOOL, ArmorType.HELMET));
	public static final Item WOOL_COAT = register("wool_coat", Item::new, new Item.Properties().humanoidArmor(WOOL, ArmorType.CHESTPLATE));
	public static final Item WOOL_TROUSERS = register("wool_trousers", Item::new, new Item.Properties().humanoidArmor(WOOL, ArmorType.LEGGINGS));
	public static final Item WOOL_BOOTS = register("wool_boots", Item::new, new Item.Properties().humanoidArmor(WOOL, ArmorType.BOOTS));

	/** Reads the vital signs of whoever wears it, for patient monitors and laptops. */
	public static final Item SMART_WATCH = register("smart_watch", SmartWatch::new, new Item.Properties()
			.component(Wearable.COMPONENT, Wearable.in(WearSlots.LEFT_WRIST, WearSlots.RIGHT_WRIST)));
	/** Keeps one's breath out of the wounds one treats. */
	public static final Item SURGICAL_MASK = register("surgical_mask", Item::new, new Item.Properties().stacksTo(16)
			.component(Wearable.COMPONENT, Wearable.in(WearSlots.FACE).sound(SoundEvents.ARMOR_EQUIP_LEATHER)));

	/** Keeps neck and face warm. */
	public static final Item SCARF = register("scarf", Item::new, new Item.Properties().stacksTo(1)
			.component(Wearable.COMPONENT, Wearable.in(WearSlots.NECK).sound(SoundEvents.ARMOR_EQUIP_LEATHER)));
	/** Against glare, and a little against the sun's heat. */
	public static final Item SUNGLASSES = register("sunglasses", Item::new, new Item.Properties().stacksTo(1)
			.component(Wearable.COMPONENT, Wearable.in(WearSlots.EYES)));

	private MaladyItems() {
	}

	private static Item.Properties drink() {
		return new Item.Properties().component(DataComponents.CONSUMABLE, Consumables.DEFAULT_DRINK);
	}

	private static Item.Properties pills() {
		return new Item.Properties().component(DataComponents.CONSUMABLE, PILL);
	}

	private static Item register(String id) {
		return register(id, Item::new, new Item.Properties());
	}

	private static Item register(String id, Function<Item.Properties, Item> factory, Item.Properties properties) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Malady.id(id));
		return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(properties.setId(key)));
	}

	public static void register() {
		Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Malady.id("malady"), FabricItemGroup.builder()
				.title(Component.translatable("itemGroup.malady")).icon(() -> new ItemStack(BANDAGE))
				.displayItems((parameters, output) -> {
					for (Item item : new Item[] {CLEAN_WATER_BOTTLE, WATERSKIN, CANTEEN, CLEAN_WATER_BUCKET, WATER_FILTER, RAG, DIRTY_RAG, BANDAGE, DISINFECTANT, TWEEZERS, SUTURE_KIT, SPLINT, STETHOSCOPE, TOURNIQUET, GAUZE, CHEST_SEAL, CHEST_NEEDLE, SCALPEL, CLAMP, BURN_SALVE, PAINKILLERS, ANTIBIOTICS,
							COLD_PACK, EMPTY_BLOOD_BAG, BLOOD_BAG, SMART_WATCH, SURGICAL_MASK, SUNGLASSES, SCARF,
							WOOL_CAP, WOOL_COAT, WOOL_TROUSERS, WOOL_BOOTS}) {
						output.accept(item);
					}
					dev.malady.hearth.Hearths.items().forEach(output::accept);
					output.accept(dev.malady.hunting.Hunting.KNIFE);
					dev.malady.herbs.Herbs.items().forEach(output::accept);
					Devices.items().forEach(output::accept);
				}).build());
	}
}
