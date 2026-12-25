package dev.malady.client.herbs;

import dev.malady.herbs.Herb;
import dev.malady.herbs.Herbs;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.BlockRenderLayerMap;
import net.minecraft.ChatFormatting;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;

/** What belongs to herbs and the mortar on the client. */
public final class HerbClient {
	private HerbClient() {
	}

	public static void register() {
		for (Herb herb : Herb.values()) {
			BlockRenderLayerMap.putBlock(herb.plant(), ChunkSectionLayer.CUTOUT);
			BlockRenderLayerMap.putBlock(BuiltInRegistries.BLOCK.getValue(BuiltInRegistries.BLOCK.getKey(herb.plant()).withPrefix("potted_")), ChunkSectionLayer.CUTOUT);
		}
		BlockEntityRendererRegistry.register(Herbs.MORTAR_ENTITY, MortarRenderer::new);
		ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
			if (Herbs.items().contains(stack.getItem())) {
				lines.add(Component.translatable("malady." + BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath() + ".hint").withStyle(ChatFormatting.DARK_GRAY));
			}
		});
	}
}
