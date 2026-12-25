package dev.grimm.tides.client.mixin;

import dev.grimm.tides.client.render.TotemManifestationLayer;
import dev.grimm.tides.equipment.EquipmentService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Puts the synchronised Totem into the player's render state. */
@Mixin(AvatarRenderer.class)
public class AvatarRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
			at = @At("TAIL"))
	private void tides$extractTotem(Avatar entity, AvatarRenderState state, float partialTick, CallbackInfo ci) {
		ItemStackRenderState rendered = null;
		Identifier glow = null;
		if (entity instanceof Player player) {
			ItemStack totem = EquipmentService.equipment(player).totem();
			if (!totem.isEmpty()) {
				rendered = new ItemStackRenderState();
				Minecraft.getInstance().getItemModelResolver()
						.updateForLiving(rendered, totem, ItemDisplayContext.GROUND, player);
				if (EquipmentService.equipment(player).avatar()) {
					Identifier texture = BuiltInRegistries.ITEM.getKey(totem.getItem())
							.withPath(path -> "textures/entity/totem_glow/" + path + ".png");
					// A Totem added without a rim texture simply has none.
					if (Minecraft.getInstance().getResourceManager().getResource(texture).isPresent()) {
						glow = texture;
					}
				}
			}
		}
		// Render states are reused, so this is always written.
		state.setData(TotemManifestationLayer.TOTEM, rendered);
		state.setData(TotemManifestationLayer.GLOW, glow);
	}
}
