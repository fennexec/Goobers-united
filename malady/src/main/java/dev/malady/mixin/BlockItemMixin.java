package dev.malady.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.malady.device.Devices;
import dev.malady.device.HiddenDucts;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

/** A duct that a block is placed over goes on inside of it. */
@Mixin(BlockItem.class)
abstract class BlockItemMixin {
	@WrapMethod(method = "placeBlock")
	private boolean malady$cover(BlockPlaceContext context, BlockState state, Operation<Boolean> place) {
		BlockPos pos = context.getClickedPos();
		boolean duct = context.getLevel().getBlockState(pos).is(Devices.AIR_DUCT);
		boolean placed = place.call(context, state);
		if (duct && placed && context.getLevel() instanceof ServerLevel level) {
			HiddenDucts.put(level, pos);
		}
		return placed;
	}
}
