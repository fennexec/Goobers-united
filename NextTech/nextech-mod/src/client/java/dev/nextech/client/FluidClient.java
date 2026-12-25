package dev.nextech.client;

import dev.nextech.mod.api.StoredFluid;
import dev.nextech.mod.content.fluid.FluidContent;
import dev.nextech.mod.sync.PipeContentsPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandlerRegistry;
import net.fabricmc.fabric.api.client.render.fluid.v1.SimpleFluidRenderHandler;
import net.fabricmc.fabric.api.client.rendering.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.event.registry.RegistryEntryAddedCallback;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/** Registers what the client shows of fluids. */
final class FluidClient {
	private FluidClient() {
	}

	private static void look(StoredFluid fluid) {
		FluidRenderHandlerRegistry.INSTANCE.register(fluid, new SimpleFluidRenderHandler(fluid.texture(), fluid.texture(), fluid.colour()));
	}

	static void register() {
		BlockRenderLayerMap.putBlock(FluidContent.GLASS_PIPE, ChunkSectionLayer.CUTOUT);
		BlockRenderLayerMap.putBlock(FluidContent.TANK, ChunkSectionLayer.CUTOUT);
		BlockEntityRenderers.register(FluidContent.TANK_BLOCK_ENTITY, TankRenderer::new);
		for (Block machine : new Block[] {FluidContent.MELTER, FluidContent.MIXER, FluidContent.BOTTLER}) {
			BlockRenderLayerMap.putBlock(machine, ChunkSectionLayer.CUTOUT);
		}
		BlockEntityRenderers.register(FluidContent.FLUID_MACHINE_BLOCK_ENTITY, FluidMachineRenderer::new);
		MenuScreens.register(FluidContent.MELTER_MENU, FluidMachineScreen::new);
		MenuScreens.register(FluidContent.MIXER_MENU, FluidMachineScreen::new);
		MenuScreens.register(FluidContent.BOTTLER_MENU, FluidMachineScreen::new);
		StoredFluid.all().forEach(FluidClient::look);
		RegistryEntryAddedCallback.event(BuiltInRegistries.FLUID).register((raw, id, fluid) -> { // of mods that start after NexTech
			if (fluid instanceof StoredFluid stored) {
				look(stored);
			}
		});
		ClientTickEvents.END_CLIENT_TICK.register(PipeRenderer::tick);
		ClientPlayNetworking.registerGlobalReceiver(PipeContentsPayload.TYPE, (payload, context) -> {
			LevelChunk chunk = context.client().level == null ? null
					: context.client().level.getChunkSource().getChunk(payload.chunk().x, payload.chunk().z, ChunkStatus.FULL, false);
			if (chunk != null) {
				payload.pipes().forEach(pipe -> pipe.apply(chunk));
			}
		});
	}
}
