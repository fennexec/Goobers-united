package dev.malady.client.hunting;

import dev.malady.Malady;
import dev.malady.anatomy.Anatomy;
import dev.malady.hunting.Hunting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/** What is seen of the hunt. */
public final class HuntingClient {
	/** How a body is moved before it is turned over, in blocks: up, and to its own right. The same as in {@link Anatomy#body}. */
	public record Lying(float up, float aside) {
	}

	public static final RenderStateDataKey<Lying> KEY = RenderStateDataKey.create(() -> "malady lying");

	/** How much one looks through the hide, 0 to 1. */
	public static final RenderStateDataKey<Float> GLASS = RenderStateDataKey.create(() -> "malady glass");

	private HuntingClient() {
	}

	public static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(Blood::tick);
		ClientTickEvents.END_CLIENT_TICK.register(CarcassView::tick);
		PetView.register();
		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Malady.id("carcass"), CarcassView::render);
		ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
			if (stack.is(Hunting.KNIFE)) {
				lines.add(Component.translatable("malady.hunting_knife.hint").withStyle(ChatFormatting.GRAY));
			}
		});
	}

	/** Null for those that stand. */
	@Nullable
	public static Lying lying(LivingEntity body, float partialTick) {
		boolean dead = Hunting.carcass(body) != null;
		if (!dead && !Hunting.down(body)) {
			return null;
		}
		Anatomy anatomy = Anatomy.of(body);
		if (anatomy == null) {
			return null;
		}
		float grown = body.getAgeScale();
		if (!dead) {
			return new Lying(-(float) anatomy.sinks() * grown, 0);
		}
		float fallen = Math.min(1, (float) Math.sqrt(Math.max(0, body.deathTime + partialTick - 1) / 20 * 1.6f));
		return new Lying((float) anatomy.thick() / 2 * grown * fallen, (float) anatomy.tall() / 2 * grown * fallen);
	}
}
