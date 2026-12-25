package dev.malady.mixin;

import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Whoever hangs on an edge does not fly, and must not be kicked for it. */
@Mixin(ServerGamePacketListenerImpl.class)
public interface FloatingAccessor {
	@Accessor("aboveGroundTickCount")
	void malady$setAboveGround(int ticks);
}
