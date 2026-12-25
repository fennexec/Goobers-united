package dev.malady.hearth;

import dev.malady.Malady;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.registry.FuelRegistryEvents;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.Function;

/** Wood and fire: felled trees, split logs, campfires, fireplaces and chimneys. All is made in the world, not in a crafting grid. */
public final class Hearths {
	public static final Item SPLIT_LOG = item("split_log", SplitLog::new);
	public static final Item TROWEL = item("trowel", Trowel::new);

	/** These have no items: they are made of what was there. */
	public static final Block NOTCHED_LOG = block("notched_log", NotchedLog::new, BlockBehaviour.Properties.of().strength(2).sound(SoundType.WOOD).noOcclusion().ignitedByLava().pushReaction(PushReaction.BLOCK));
	public static final Block CAMPFIRE = block("campfire", CampfireSite::new, BlockBehaviour.Properties.of().strength(0.8f).sound(SoundType.WOOD).noOcclusion().ignitedByLava()
			.lightLevel(state -> state.getValue(BlockStateProperties.LIT) ? 15 : 0));
	public static final Block FIREPLACE = block("fireplace", Fireplace::new, BlockBehaviour.Properties.of().strength(1.5f, 6).sound(SoundType.STONE).noOcclusion().requiresCorrectToolForDrops()
			.pushReaction(PushReaction.BLOCK).lightLevel(state -> state.getValue(BlockStateProperties.LIT) ? 14 : 0));
	public static final Block CHIMNEY = block("chimney", Chimney::new, BlockBehaviour.Properties.of().strength(1.5f, 6).sound(SoundType.STONE).noOcclusion().requiresCorrectToolForDrops()
			.pushReaction(PushReaction.BLOCK));

	public static final BlockEntityType<NotchedLog.Entity> NOTCHED_LOG_ENTITY = entity("notched_log", NotchedLog.Entity::new, NOTCHED_LOG);
	public static final BlockEntityType<CampfireSite.Entity> CAMPFIRE_ENTITY = entity("campfire", CampfireSite.Entity::new, CAMPFIRE);
	public static final BlockEntityType<Fireplace.Entity> FIREPLACE_ENTITY = entity("fireplace", Fireplace.Entity::new, FIREPLACE);
	public static final BlockEntityType<Chimney.Entity> CHIMNEY_ENTITY = entity("chimney", Chimney.Entity::new, CHIMNEY);

	public static final SoundEvent CHOP = sound("chop");
	/** As long as a door over two blocks takes, {@link Fireplace#slideTicks}. */
	public static final SoundEvent GLASS_SLIDE = sound("glass_slide");
	public static final SoundEvent TREE_CREAK = sound("tree_creak");
	public static final SoundEvent TREE_FALL = sound("tree_fall");

	/** A glowing bit that rises from a fire. */
	public static final SimpleParticleType SPARK = Registry.register(BuiltInRegistries.PARTICLE_TYPE, Malady.id("spark"), FabricParticleTypes.simple());

	private Hearths() {
	}

	/** Sparks fly when something falls into a fire, ash where one has burnt. */
	static void stir(ServerLevel level, Vec3 at, boolean burns, boolean ash) {
		if (burns) {
			level.sendParticles(SPARK, at.x, at.y, at.z, 14, 0.18, 0.08, 0.18, 0.03);
			level.sendParticles(ParticleTypes.SMOKE, at.x, at.y + 0.1, at.z, 4, 0.12, 0.05, 0.12, 0.01);
		} else if (ash) {
			level.sendParticles(ParticleTypes.ASH, at.x, at.y + 0.1, at.z, 20, 0.2, 0.1, 0.2, 0);
			level.sendParticles(ParticleTypes.DUST_PLUME, at.x, at.y, at.z, 3, 0.15, 0.02, 0.15, 0.01);
		}
	}

	/** On the client. */
	static void spark(Level level, double x, double y, double z, float strong) {
		RandomSource random = level.random;
		level.addParticle(SPARK, x, y, z, (random.nextDouble() - 0.5) * 0.03 * strong, (0.02 + 0.04 * random.nextDouble()) * strong, (random.nextDouble() - 0.5) * 0.03 * strong);
	}

	private static Item item(String id, Function<Item.Properties, Item> factory) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Malady.id(id));
		return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(new Item.Properties().setId(key)));
	}

	private static Block block(String id, Function<BlockBehaviour.Properties, Block> factory, BlockBehaviour.Properties properties) {
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, Malady.id(id));
		return Registry.register(BuiltInRegistries.BLOCK, key, factory.apply(properties.setId(key).noLootTable()));
	}

	private static <T extends BlockEntity> BlockEntityType<T> entity(String id, FabricBlockEntityTypeBuilder.Factory<T> factory, Block block) {
		return Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Malady.id(id), FabricBlockEntityTypeBuilder.create(factory, block).build());
	}

	private static SoundEvent sound(String id) {
		return Registry.register(BuiltInRegistries.SOUND_EVENT, Malady.id(id), SoundEvent.createVariableRangeEvent(Malady.id(id)));
	}

	public static List<Item> items() {
		return List.of(TROWEL, SPLIT_LOG);
	}

	public static void register() {
		Work.register();
		Felling.register();
		OldCampfires.register();
		FuelRegistryEvents.BUILD.register((builder, context) -> builder.add(SPLIT_LOG, 100));
	}

	/** A model that asks the block entity has to be made again once that has changed. */
	static void redraw(BlockEntity entity) {
		if (entity.getLevel() != null && entity.getLevel().isClientSide()) {
			entity.getLevel().sendBlockUpdated(entity.getBlockPos(), entity.getBlockState(), entity.getBlockState(), Block.UPDATE_IMMEDIATE);
		}
	}

	/** Into the empty hand, else into the inventory. */
	public static void give(ServerPlayer player, ItemStack stack) {
		if (stack.isEmpty()) {
			return;
		}
		if (player.getMainHandItem().isEmpty()) {
			player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
		} else if (!player.getInventory().add(stack)) {
			player.drop(stack, false);
		}
	}
}
