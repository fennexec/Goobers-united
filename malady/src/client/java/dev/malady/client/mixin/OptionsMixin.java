package dev.malady.client.mixin;

import net.minecraft.client.Options;
import com.mojang.blaze3d.platform.InputConstants;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Shift is for jogging, so that sneaking is on C by default, and saving a creative hotbar on V. */
@Mixin(Options.class)
abstract class OptionsMixin {
	@ModifyConstant(method = "<init>", constant = @Constant(intValue = InputConstants.KEY_LSHIFT))
	private int malady$sneak(int key) {
		return InputConstants.KEY_C;
	}

	@ModifyConstant(method = "<init>", constant = @Constant(intValue = InputConstants.KEY_C))
	private int malady$saveHotbar(int key) {
		return InputConstants.KEY_V;
	}
}
