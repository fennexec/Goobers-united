package dev.grimm.tides.devtools.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Where the game thinks the pointer is, in window pixels. Development only. */
@Mixin(MouseHandler.class)
public interface MouseHandlerAccessor {

	@Accessor("xpos")
	void tides$setXpos(double x);

	@Accessor("ypos")
	void tides$setYpos(double y);
}
