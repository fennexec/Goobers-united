package dev.nextech.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.nextech.client.Assembling;
import dev.nextech.client.HandLaptop;
import dev.nextech.client.Reach;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

/** Shows a laptop in the hands ({@link HandLaptop}), hands that build a machine ({@link Assembling}), and the arm reaching for a device's lid or lever ({@link Reach}) in place of the usual swing; a held item is lowered meanwhile. */
@Mixin(ItemInHandRenderer.class)
abstract class ItemInHandRendererMixin {
	@WrapMethod(method = "renderArmWithItem")
	private void nextech$reach(AbstractClientPlayer player, float partial, float pitch, InteractionHand hand, float swing, ItemStack item,
			float equip, PoseStack pose, SubmitNodeCollector out, int light, Operation<Void> original) {
		if (Assembling.firstPerson(player, partial, hand, pose, out, light)) {
			return;
		}
		if (HandLaptop.firstPerson(player, partial, hand, swing, equip, pose, out, light)) {
			return;
		}
		float amount = hand == InteractionHand.MAIN_HAND && !player.isInvisible() ? Reach.amount(partial) : 0;
		if (amount <= 0) {
			original.call(player, partial, pitch, hand, swing, item, equip, pose, out, light);
			return;
		}
		if (!item.isEmpty()) {
			original.call(player, partial, pitch, hand, 0f, item, Math.max(equip, amount), pose, out, light);
		}
		Reach.draw(player, amount, pose, out, light);
	}
}
