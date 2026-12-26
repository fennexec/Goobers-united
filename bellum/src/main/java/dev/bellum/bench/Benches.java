package dev.bellum.bench;

import dev.bellum.Bellum;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

public final class Benches {
	public static final Bench BENCH = Registry.register(BuiltInRegistries.BLOCK, Bellum.id("gunsmith_bench"),
			new Bench(BlockBehaviour.Properties.of().mapColor(MapColor.PODZOL).strength(2.5f).sound(SoundType.WOOD).noOcclusion().setId(ResourceKey.create(Registries.BLOCK, Bellum.id("gunsmith_bench")))));
	public static final BlockItem ITEM = Registry.register(BuiltInRegistries.ITEM, Bellum.id("gunsmith_bench"),
			new BlockItem(BENCH, new Item.Properties().useBlockDescriptionPrefix().setId(ResourceKey.create(Registries.ITEM, Bellum.id("gunsmith_bench")))));
	public static final BlockEntityType<BenchEntity> ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Bellum.id("gunsmith_bench"), FabricBlockEntityTypeBuilder.create(BenchEntity::new, BENCH).build());

	private Benches() {
	}

	public static void register() {
	}
}
