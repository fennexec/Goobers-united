package dev.malady.client.hunting;

import dev.malady.Malady;
import dev.malady.client.screen.PetScreen;
import dev.malady.hearth.Work;
import dev.malady.hunting.PetHurt;
import dev.malady.hunting.Pets;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;

import java.util.ArrayList;
import java.util.List;

/** Tells what a hurt pet needs, and opens the close-up when one begins to help it. */
final class PetView {
	private PetView() {
	}

	static void register() {
		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Malady.id("pet"), PetView::render);
		var first = Malady.id("before_pets"); // Pets answers the click, and nobody after it is asked
		UseEntityCallback.EVENT.addPhaseOrdering(first, Event.DEFAULT_PHASE);
		UseEntityCallback.EVENT.register(first, (player, level, hand, target, hit) -> {
			if (level.isClientSide() && hand == InteractionHand.MAIN_HAND && !player.isSpectator() && !player.isShiftKeyDown() && Work.of(player) == null && target instanceof LivingEntity pet) {
				Treatment treatment = Pets.fits(pet, player.getMainHandItem());
				Minecraft client = Minecraft.getInstance();
				if (treatment != null && client.screen == null) {
					client.setScreen(new PetScreen(pet, treatment));
				}
			}
			return InteractionResult.PASS; // Pets decides
		});
	}

	private static void render(GuiGraphics graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null || client.options.hideGui || client.screen != null || !(client.hitResult instanceof EntityHitResult hit)) {
			return;
		}
		PetHurt hurt = Pets.hurt(hit.getEntity());
		if (hurt == null) {
			return;
		}
		List<CarcassView.Line> lines = new ArrayList<>();
		lines.add(new CarcassView.Line(hit.getEntity().getDisplayName(), 0xFFFFFF));
		lines.add(new CarcassView.Line(Component.translatable("malady.pet.blood", hurt.blood()), hurt.blood() < 40 ? 0xFF6050 : hurt.blood() < 75 ? 0xE8A090 : 0xB8B4B0));
		Treatment ready = Pets.fits(hit.getEntity(), client.player.getMainHandItem());
		for (Treatment need : hurt.needs()) {
			boolean held = need == ready || need == Treatment.BANDAGE && ready == Treatment.RAG;
			lines.add(new CarcassView.Line(Component.translatable("malady.pet.need." + need.id()), held ? 0xF2D27A : 0xD8B060));
		}
		if (hurt.needs().isEmpty()) {
			lines.add(new CarcassView.Line(Component.translatable("malady.pet.rest"), 0x9CD08C));
		} else if (ready != null) {
			lines.add(new CarcassView.Line(Component.translatable("malady.pet.hint"), 0x9A948A));
		}
		CarcassView.panel(graphics, client, lines, 255);
	}
}
