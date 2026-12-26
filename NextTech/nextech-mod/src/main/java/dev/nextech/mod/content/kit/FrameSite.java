package dev.nextech.mod.content.kit;

import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.MachineKit;
import dev.nextech.mod.api.machine.MachineKitBlock;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachineSize;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Where among placed machine frames a machine goes. The client asks the same to show it before the player acts.
 *
 * @param kit     the machine
 * @param control where its control block goes
 * @param facing  where its front faces
 * @param missing its cells where no frame is; it can be built when there are none
 */
public record FrameSite(MachineKit<?> kit, BlockPos control, Direction facing, List<BlockPos> missing) {

	/** @return how a machine is built, {@link BuildPlan#NONE} if there is no plan */
	public static BuildPlan plan(Level level, MachineKit<?> kit) {
		return level.registryAccess().lookup(BuildPlan.KEY).map(r -> r.getValue(kit.id())).orElse(BuildPlan.NONE);
	}

	/**
	 * Where a machine would go.
	 *
	 * @param level  the level
	 * @param frame  one of its blocks, a frame or a place for one
	 * @param kit    the machine
	 * @param player who looks: its front turns towards them if it fits so
	 * @return the place where the fewest frames are missing
	 */
	public static FrameSite find(BlockGetter level, BlockPos frame, MachineKit<?> kit, LivingEntity player) {
		// front towards the player, or else to the side that is nearest to that; from behind it would be the same box again
		List<Direction> fronts = Arrays.stream(Direction.orderedByNearest(player)).filter(d -> d.getAxis().isHorizontal()).limit(2).map(Direction::getOpposite).toList();
		List<BlockPos> cells = kit.size().cells();
		FrameSite best = null;
		for (Direction facing : fronts) {
			for (BlockPos aimed : cells) {
				BlockPos control = frame.subtract(MachineSize.place(BlockPos.ZERO, facing, aimed));
				List<BlockPos> missing = new ArrayList<>();
				for (BlockPos cell : cells) {
					BlockPos pos = MachineSize.place(control, facing, cell);
					if (!level.getBlockState(pos).is(KitContent.FRAME)) {
						missing.add(pos);
						if (best != null && missing.size() >= best.missing.size()) {
							break;
						}
					}
				}
				if (best == null || missing.size() < best.missing.size()) {
					best = new FrameSite(kit, control, facing, List.copyOf(missing));
					if (missing.isEmpty()) {
						return best;
					}
				}
			}
		}
		return best;
	}

	/** Whether an item is a material of any machine that is built in frames. */
	static boolean isMaterial(Level level, ItemStack stack) {
		return MachineKit.all().stream().filter(MachineKit::framed).flatMap(k -> plan(level, k).steps().stream()).flatMap(s -> s.parts().stream())
				.flatMap(p -> p.needs().stream()).anyMatch(n -> n.item().test(stack));
	}

	/** A player has chosen in the menu what a box of frames becomes. */
	public static void choose(ServerPlayer player, Assembly.Choice choice) {
		ServerLevel level = player.level();
		MachineKit<?> kit = MachineKit.all().stream().filter(k -> k.framed() && k.id().equals(choice.kit())).findFirst().orElse(null);
		if (kit == null || !player.isAlive() || player.isSpectator() || !player.getAbilities().mayBuild || !level.isLoaded(choice.frame())
				|| !player.canInteractWithBlock(choice.frame(), 2) || !level.getBlockState(choice.frame()).is(KitContent.FRAME) || plan(level, kit).steps().isEmpty()) {
			return;
		}
		FrameSite site = find(level, choice.frame(), kit, player);
		if (!site.missing.isEmpty()) {
			MachineSize size = kit.size();
			tell(player, Component.empty().append(kit.block().getName()).append(": box of " + size.width() + " x " + size.depth() + ", " + size.height() + " high. Frames missing: " + site.missing.size()));
		} else if (kit.size().cells().stream().allMatch(c -> level.mayInteract(player, MachineSize.place(site.control, site.facing, c)))) {
			site.build(level, player).ifPresent(machine -> {
				level.playSound(null, site.control, SoundEvents.SMITHING_TABLE_USE, SoundSource.BLOCKS, 0.7f, 0.8f);
				if (machine instanceof BuildingSite one) {
					one.byRoutine(player);
				}
			});
		}
	}

	private static void tell(Player player, Component text) {
		player.displayClientMessage(text, true);
	}

	/**
	 * Turns the frames into the machine, without pieces yet.
	 *
	 * @param level the level
	 * @param owner whose it is
	 * @return the machine
	 */
	public java.util.Optional<MachineKitBlockEntity> build(Level level, @Nullable LivingEntity owner) {
		for (BlockPos cell : kit.size().cells()) {
			if (!cell.equals(BlockPos.ZERO)) {
				level.setBlock(MachineSize.place(control, facing, cell), MachineSpaceBlock.of(facing, cell), Block.UPDATE_ALL);
			}
		}
		BlockState state = kit.block().defaultBlockState().setValue(MachineKitBlock.FACING, facing);
		level.setBlock(control, state, Block.UPDATE_ALL);
		kit.block().setPlacedBy(level, control, state, owner, ItemStack.EMPTY); // whose device it is
		return level.getBlockEntity(control) instanceof MachineKitBlockEntity machine ? java.util.Optional.of(machine) : java.util.Optional.empty();
	}

	/**
	 * Turns a machine without pieces back into its frames.
	 *
	 * @param level   the level
	 * @param machine the machine
	 */
	public static void takeDown(Level level, MachineKitBlockEntity machine) {
		BlockPos control = machine.getBlockPos();
		Direction facing = machine.facing();
		List<BlockPos> cells = machine.kit().size().cells();
		level.removeBlock(control, false); // its other cells go with it
		for (BlockPos cell : cells) {
			BlockPos pos = MachineSize.place(control, facing, cell);
			if (level.getBlockState(pos).canBeReplaced()) {
				level.setBlock(pos, KitContent.FRAME.at(level, pos), Block.UPDATE_ALL);
			}
		}
	}
}
