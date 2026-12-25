package dev.grimm.tides.content;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.block.ShrineBlock;
import dev.grimm.tides.block.ShrineBlockEntity;
import dev.grimm.tides.domain.DomainStructures;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;

public final class TidesBlocks {

	private static final ResourceKey<Block> SHRINE_KEY =
			ResourceKey.create(Registries.BLOCK, TidesSMP.id("totem_shrine"));

	public static final Block TOTEM_SHRINE = Registry.register(BuiltInRegistries.BLOCK, SHRINE_KEY,
			new ShrineBlock(BlockBehaviour.Properties.of().setId(SHRINE_KEY).strength(3.5F, 6).noOcclusion()
					.pushReaction(PushReaction.IMMOVEABLE)
					.lightLevel(state -> state.getValue(ShrineBlock.CHARGE) * 6)));

	public static final BlockEntityType<ShrineBlockEntity> SHRINE_ENTITY = Registry.register(
			BuiltInRegistries.BLOCK_ENTITY_TYPE, TidesSMP.id("totem_shrine"),
			FabricBlockEntityTypeBuilder.create(ShrineBlockEntity::new, TOTEM_SHRINE).build());

	private static final ResourceKey<Item> SHRINE_ITEM_KEY =
			ResourceKey.create(Registries.ITEM, TidesSMP.id("totem_shrine"));

	public static final Item TOTEM_SHRINE_ITEM = Registry.register(BuiltInRegistries.ITEM, SHRINE_ITEM_KEY,
			new BlockItem(TOTEM_SHRINE, new Item.Properties().setId(SHRINE_ITEM_KEY).useBlockDescriptionPrefix()));

	private TidesBlocks() {}

	public static void init() {
		DomainStructures.register(ShrineBlock.structure(TOTEM_SHRINE));
	}
}
