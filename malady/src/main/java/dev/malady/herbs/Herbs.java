package dev.malady.herbs;

import dev.malady.Malady;
import dev.malady.body.BodyStat;
import dev.malady.food.MaladyItems;
import dev.malady.treatment.Remedy;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.registry.CompostingChanceRegistry;
import net.fabricmc.fabric.api.registry.FlammableBlockRegistry;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

import java.util.List;
import java.util.function.Function;

/** Medicine before there is any: plants that grow wild, and a mortar to grind them in. Each remedy is a weaker one of what can be crafted later. */
public final class Herbs {
	/** Against pain. */
	public static final Block FEVERFEW = plant("feverfew", MobEffects.REGENERATION, 4);
	/** Against infections. */
	public static final Block THYME = plant("thyme", MobEffects.RESISTANCE, 6);
	/** For open wounds. */
	public static final Block YARROW = plant("yarrow", MobEffects.ABSORPTION, 6);
	/** For burns. */
	public static final Block CALENDULA = plant("calendula", MobEffects.FIRE_RESISTANCE, 5);

	public static final Block MORTAR = block("mortar", Mortar::new, BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(0.8f, 3).sound(SoundType.STONE).noOcclusion().pushReaction(PushReaction.DESTROY));
	public static final Item MORTAR_ITEM = blockItem("mortar", MORTAR);
	public static final BlockEntityType<Mortar.Entity> MORTAR_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Malady.id("mortar"),
			FabricBlockEntityTypeBuilder.create(Mortar.Entity::new, MORTAR).build());

	/** 18 % less pain, painkillers 30, and a little cooler. */
	public static final Item FEVERFEW_PASTE = item("feverfew_paste", properties -> new Remedy(properties, BodyStat.PAIN_RELIEF, 18, 0.3f), eaten());
	/** Works for a minute, antibiotics for two. */
	public static final Item THYME_PASTE = item("thyme_paste", properties -> new Remedy(properties, BodyStat.ANTIBIOTICS, 10, 0), eaten());
	/** Used on wounds, see {@link dev.malady.treatment.Treatment}. */
	public static final Item YARROW_POULTICE = item("yarrow_poultice", Item::new, new Item.Properties().stacksTo(16));
	public static final Item CALENDULA_SALVE = item("calendula_salve", Item::new, new Item.Properties().stacksTo(16));

	public static final SoundEvent POUND = sound("mortar_pound");
	public static final SoundEvent GRIND = sound("mortar_grind");

	private Herbs() {
	}

	private static Item.Properties eaten() {
		return new Item.Properties().stacksTo(16).component(DataComponents.CONSUMABLE, MaladyItems.PILL);
	}

	private static Block plant(String id, Holder<MobEffect> stewEffect, float seconds) {
		Block plant = block(id, properties -> new HerbBlock(stewEffect, seconds, properties), BlockBehaviour.Properties.of().mapColor(MapColor.PLANT).noCollision().instabreak().sound(SoundType.GRASS)
				.offsetType(BlockBehaviour.OffsetType.XZ).pushReaction(PushReaction.DESTROY).ignitedByLava());
		Item item = blockItem(id, plant);
		block("potted_" + id, properties -> new FlowerPotBlock(plant, properties), BlockBehaviour.Properties.of().instabreak().noOcclusion().pushReaction(PushReaction.DESTROY));
		CompostingChanceRegistry.INSTANCE.add(item, 0.65f);
		FlammableBlockRegistry.getDefaultInstance().add(plant, 60, 100);
		return plant;
	}

	private static Block block(String id, Function<BlockBehaviour.Properties, Block> factory, BlockBehaviour.Properties properties) {
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, Malady.id(id));
		return Registry.register(BuiltInRegistries.BLOCK, key, factory.apply(properties.setId(key)));
	}

	private static Item blockItem(String id, Block block) {
		return item(id, properties -> new BlockItem(block, properties), new Item.Properties().useBlockDescriptionPrefix());
	}

	private static Item item(String id, Function<Item.Properties, Item> factory, Item.Properties properties) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Malady.id(id));
		Item item = Registry.register(BuiltInRegistries.ITEM, key, factory.apply(properties.setId(key)));
		if (item instanceof BlockItem block) {
			block.registerBlocks(Item.BY_BLOCK, item);
		}
		return item;
	}

	private static SoundEvent sound(String id) {
		return Registry.register(BuiltInRegistries.SOUND_EVENT, Malady.id(id), SoundEvent.createVariableRangeEvent(Malady.id(id)));
	}

	public static List<Item> items() {
		return List.of(MORTAR_ITEM, FEVERFEW.asItem(), THYME.asItem(), YARROW.asItem(), CALENDULA.asItem(), FEVERFEW_PASTE, THYME_PASTE, YARROW_POULTICE, CALENDULA_SALVE);
	}

	/** Where each grows is in the biome tags malady:grows/..., so that data packs can change it. */
	public static void register() {
		for (Herb herb : Herb.values()) {
			String id = herb.getSerializedName();
			BiomeModifications.addFeature(BiomeSelectors.tag(TagKey.create(Registries.BIOME, Malady.id("grows/" + id))), GenerationStep.Decoration.VEGETAL_DECORATION,
					ResourceKey.create(Registries.PLACED_FEATURE, Malady.id(id)));
		}
	}
}
