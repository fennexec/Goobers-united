package dev.nextech.mod.content.kit;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.id.NamespacedId;
import com.mojang.serialization.Codec;
import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.content.fluid.FluidContent;
import dev.nextech.mod.content.machine.MachineContent;
import dev.nextech.mod.api.machine.MachineKit;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A block that is put together in one machine frame like a large machine, and then becomes an ordinary block: while it is built it is a machine
 * of the kit, afterwards nothing is left of that. So the block itself needs no change and costs nothing more.
 */
public final class BuildingSite extends MachineKitBlockEntity {
	/** The device type of all sites. */
	public static final DeviceType TYPE = DeviceType.builder(NamespacedId.of("nextech", "building_site")).capability(NexTechCapabilities.MACHINE).build();

	/** So many of a kind a player builds by hand; from then on they do it in one go. */
	public static final int LEARN = 3;
	/** On a player: how many of each block they have built by hand. */
	public static final AttachmentType<Map<String, Integer>> BUILT = AttachmentRegistry.create(ResourceLocation.fromNamespaceAndPath("nextech", "built"),
			b -> b.persistent(Codec.unboundedMap(Codec.STRING, Codec.INT)).copyOnDeath());

	private final Block becomes;
	private @Nullable Player routine;

	/**
	 * Made by {@link MachineKit#registerSite}.
	 *
	 * @param becomes the finished block
	 * @param pos     where
	 * @param state   the control block's state
	 */
	public BuildingSite(Block becomes, BlockPos pos, BlockState state) {
		super(pos, state);
		this.becomes = becomes;
	}

	/** Registers the sites of NexTech's own blocks. */
	public static void register() {
		for (Block block : new Block[] {FluidContent.MELTER, FluidContent.MIXER, FluidContent.BOTTLER, MachineContent.CRUSHER, MachineContent.ELECTRIC_FURNACE,
				EnergyContent.SOLAR_PANEL, EnergyContent.BATTERY, EnergyContent.GENERATOR}) {
			ResourceLocation id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block);
			MachineKit.registerSite(id.withSuffix("_site"), block);
		}
	}

	/**
	 * A player who knows how puts everything together at once, if they carry all it takes.
	 *
	 * @param player who
	 */
	void byRoutine(Player player) {
		if (player.getAttachedOrElse(BUILT, Map.of()).getOrDefault(kit().id().toString(), 0) < LEARN) {
			return;
		}
		List<BuildPlan.Need> needs = plan().steps().stream().flatMap(s -> s.parts().getFirst().needs().stream()).toList();
		if (player.isCreative() || Materials.take(player.getInventory(), needs) != null) {
			routine = player;
			complete();
		} else {
			player.displayClientMessage(Component.literal("To build it in one go you need: ").append(Materials.missing(player.getInventory(), needs)), true);
		}
	}

	@Override
	protected void completed(@Nullable Player by) {
		if (level == null) {
			return;
		}
		Player builder = by == null ? routine : by;
		if (by != null) {
			Map<String, Integer> built = new HashMap<>(by.getAttachedOrElse(BUILT, Map.of()));
			if (built.merge(kit().id().toString(), 1, Integer::sum) == LEARN) {
				by.displayClientMessage(Component.literal("You know how to build this now: choose it with all materials in your inventory, and it is done in one go"), false);
			}
			by.setAttached(BUILT, Map.copyOf(built));
		}
		BlockState state = becomes.defaultBlockState();
		if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
			state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing());
		}
		state = Block.updateFromNeighbourShapes(state, level, worldPosition);
		keepNothing(); // its materials are in the block now
		level.setBlock(worldPosition, state, Block.UPDATE_ALL);
		becomes.setPlacedBy(level, worldPosition, state, builder, new ItemStack(becomes));
	}
}
