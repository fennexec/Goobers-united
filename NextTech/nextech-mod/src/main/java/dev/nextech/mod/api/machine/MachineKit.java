package dev.nextech.mod.api.machine;

import dev.nextech.api.device.DeviceType;
import dev.nextech.mod.content.kit.KitContent;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;

/**
 * A kind of machine, made in one call: its block, item, block entity, screen, laptop entry and pipe connections.
 *
 * <pre>{@code
 * public static final MachineKit<OilHeater> HEATER = MachineKit.register(id("oil_heater"), MyPlugin.HEATER, new MachineSize(2, 2, 1), OilHeater::new);
 * }</pre>
 *
 * <p>{@code OilHeater} extends {@link MachineKitBlockEntity} and says what the machine does. The data file
 * {@code data/<mod>/nextech/build_plan/oil_heater.json} ({@link BuildPlan}) says how it is built and what it looks like; no
 * client code is needed. You add: the block state, the name {@code block.<mod>.oil_heater}, and recipes of its materials, if they are new.
 *
 * <p>A machine of more than one block has no item: a player puts up a box of machine frames of its size and chooses
 * it in the menu they open. A machine of one block has an item of its own.
 *
 * @param <T> its block entity
 */
public final class MachineKit<T extends MachineKitBlockEntity> {
	private static final List<MachineKit<?>> ALL = new CopyOnWriteArrayList<>();

	private final ResourceLocation id;
	private final DeviceType deviceType;
	private final MachineSize size;
	private final MachineKitBlock block;
	private final @Nullable Item item;
	private final BlockEntityType<T> blockEntityType;
	private final boolean site;

	private MachineKit(ResourceLocation id, DeviceType deviceType, MachineSize size, BiFunction<BlockPos, BlockState, T> machine, BlockBehaviour.Properties properties, boolean site) {
		this.id = id;
		this.site = site;
		this.deviceType = deviceType;
		this.size = size;
		ResourceKey<net.minecraft.world.level.block.Block> key = ResourceKey.create(Registries.BLOCK, id);
		ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
		block = Registry.register(BuiltInRegistries.BLOCK, key, new MachineKitBlock(this, properties.setId(key)));
		item = framed() ? null : Registry.register(BuiltInRegistries.ITEM, itemKey, new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
		blockEntityType = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id, FabricBlockEntityTypeBuilder.create(machine::apply, block).build());
	}

	/**
	 * Registers a machine of metal, as hard as NexTech's own. Call it while your mod initialises.
	 *
	 * @param id         its permanent id; worlds are saved with it, and its build plan has the same
	 * @param deviceType its device type, which your plugin registers; it needs the capabilities of what the machine does
	 *                   (docs/MACHINE_KIT.md §2)
	 * @param size       the space it takes; never make it larger later, placed machines would not fit
	 * @param machine    makes its block entity
	 * @param <T>        its block entity
	 * @return the kind of machine
	 */
	public static <T extends MachineKitBlockEntity> MachineKit<T> register(ResourceLocation id, DeviceType deviceType, MachineSize size,
			BiFunction<BlockPos, BlockState, T> machine) {
		return register(id, deviceType, size, machine, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).sound(SoundType.METAL).strength(2.5f, 6));
	}

	/**
	 * Registers a machine with block properties of its own.
	 *
	 * @param id         its permanent id
	 * @param deviceType its device type
	 * @param size       the space it takes
	 * @param machine    makes its block entity
	 * @param properties the block's properties, without an id
	 * @param <T>        its block entity
	 * @return the kind of machine
	 */
	public static <T extends MachineKitBlockEntity> MachineKit<T> register(ResourceLocation id, DeviceType deviceType, MachineSize size,
			BiFunction<BlockPos, BlockState, T> machine, BlockBehaviour.Properties properties) {
		return register(id, deviceType, size, machine, properties, false);
	}

	/**
	 * Lets players build an ordinary block of yours in one machine frame, piece by piece, by a build plan like a large machine's. When the
	 * last piece holds, your block takes its place, facing the same way if it has a horizontal facing. The block itself needs no change.
	 *
	 * @param id      the id of the building site and its build plan, such as {@code mymod:drill_site}; give {@code block.mymod.drill_site} the
	 *                name of your block, and it a block state like any machine of the kit
	 * @param becomes your block
	 * @return the site
	 */
	public static MachineKit<?> registerSite(ResourceLocation id, net.minecraft.world.level.block.Block becomes) {
		return register(id, dev.nextech.mod.content.kit.BuildingSite.TYPE, MachineSize.ONE, (pos, state) -> new dev.nextech.mod.content.kit.BuildingSite(becomes, pos, state),
				BlockBehaviour.Properties.of().mapColor(MapColor.METAL).sound(SoundType.METAL).strength(1.5f, 6), true);
	}

	private static <T extends MachineKitBlockEntity> MachineKit<T> register(ResourceLocation id, DeviceType deviceType, MachineSize size,
			BiFunction<BlockPos, BlockState, T> machine, BlockBehaviour.Properties properties, boolean site) {
		MachineKit<T> kit = new MachineKit<>(id, deviceType, size, machine, properties.noOcclusion().pushReaction(PushReaction.BLOCK)
				.isRedstoneConductor((s, l, p) -> false).isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false).isValidSpawn((s, l, p, e) -> false), site);
		FluidStorage.SIDED.registerForBlockEntity((m, side) -> m.pipes(BlockPos.ZERO, side), kit.blockEntityType);
		ALL.add(kit);
		return kit;
	}

	/** @return every kind of machine registered so far, of all mods */
	public static List<MachineKit<?>> all() {
		return List.copyOf(ALL);
	}

	/** @return its id */
	public ResourceLocation id() {
		return id;
	}

	/** @return its device type */
	public DeviceType deviceType() {
		return deviceType;
	}

	/** @return the space it takes */
	public MachineSize size() {
		return size;
	}

	/** @return its control block */
	public MachineKitBlock block() {
		return block;
	}

	/** @return whether it is built in a box of NexTech's machine frames: every machine of more than one block is, and every building site */
	public boolean framed() {
		return site || !size.equals(MachineSize.ONE);
	}

	/** @return the item it begins with: the machine frame, or its own for a machine of one block */
	public Item item() {
		return item == null ? KitContent.FRAME_ITEM : item;
	}

	/** @return its block entity's type */
	public BlockEntityType<T> blockEntityType() {
		return blockEntityType;
	}
}
