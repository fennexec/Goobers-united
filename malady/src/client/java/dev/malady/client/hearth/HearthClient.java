package dev.malady.client.hearth;

import dev.malady.hearth.CampfireSite;
import dev.malady.hearth.FallPayload;
import dev.malady.hearth.Fireplace;
import dev.malady.hearth.Hearths;
import dev.malady.hearth.NotchedLog;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.CampfireRenderer;
import net.minecraft.client.renderer.blockentity.state.CampfireRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** What belongs to wood and fire on the client. */
public final class HearthClient {
	private HearthClient() {
	}

	public static void register() {
		WorkClient.register();
		SparkParticle.register();
		ModelLoadingPlugin.register(plugin -> plugin.modifyBlockModelAfterBake().register((model, context) -> {
			BlockState state = context.state();
			if (state.is(Hearths.NOTCHED_LOG)) {
				return new HearthModel<>(model, NotchedLog.Look.class, Drawings::notched, NotchedLog.Look::log);
			}
			if (state.is(Hearths.CAMPFIRE)) {
				return new HearthModel<>(model, CampfireSite.Look.class, Drawings::campfire, look -> null);
			}
			if (state.is(Hearths.FIREPLACE)) {
				return new HearthModel<>(model, Fireplace.Look.class, Drawings::fireplace, Fireplace.Look::material);
			}
			return state.is(Hearths.CHIMNEY) ? new HearthModel<>(model, BlockState.class, Drawings::chimney, look -> look) : model;
		}));
		BlockEntityRendererProvider<CampfireBlockEntity, CampfireRenderState> food = CampfireRenderer::new;
		BlockEntityRendererRegistry.register(Hearths.CAMPFIRE_ENTITY, food);
		BlockEntityRendererRegistry.register(Hearths.FIREPLACE_ENTITY, DoorRenderer::new);
		ClientPlayNetworking.registerGlobalReceiver(FallPayload.TYPE, (payload, context) -> FallingTrees.add(context.client().level, payload));
		ClientTickEvents.END_CLIENT_TICK.register(FallingTrees::tick);
		ClientTickEvents.END_CLIENT_TICK.register(WorkClient::tick);
		ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
			String hint = stack.is(Hearths.SPLIT_LOG) ? "malady.split_log.hint" : stack.is(Hearths.TROWEL) ? "malady.trowel.hint"
					: stack.is(ItemTags.AXES) ? "malady.axe.hint" : stack.is(ItemTags.LOGS_THAT_BURN) ? "malady.log.hint" : null;
			if (hint != null) {
				lines.add(Component.translatable(hint).withStyle(ChatFormatting.DARK_GRAY));
			}
		});
	}
}
