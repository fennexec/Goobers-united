package dev.nextech.client.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The picture of a sprite, to find the one colour that stands for a fluid. */
@Mixin(SpriteContents.class)
public interface SpriteContentsAccessor {
	/** @return the picture; not to be changed or closed */
	@Accessor("originalImage")
	NativeImage nextech$image();
}
