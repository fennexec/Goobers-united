package dev.malady.test;

import com.mojang.serialization.Codec;
import dev.malady.api.Ailment;
import dev.malady.api.Health;
import dev.malady.api.HealthEvents;
import dev.malady.api.Rate;
import dev.malady.body.BodyStat;
import dev.malady.wear.Wearing;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** As another mod would add an illness, with nothing but the API: a flu that comes from salty water and goes over to others without a mask. */
public final class TestIllness implements ModInitializer {
	private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("malady-test", "flu");
	/** 0 to 3. Known to all, for the icon. */
	static final AttachmentType<Float> FLU = AttachmentRegistry.create(ID, builder -> builder.persistent(Codec.FLOAT)
			.syncWith(ByteBufCodecs.FLOAT, AttachmentSyncPredicate.all()));

	@Override
	public void onInitialize() {
		Ailment.register(ID, Ailment.Side.NEED, player -> player.getAttachedOrElse(FLU, 0f));
		HealthEvents.DRANK_FROM_WATER.register((player, water, salty) -> {
			if (salty) {
				player.setAttached(FLU, 1f);
			}
		});
		HealthEvents.RATES.register((player, rates) -> {
			float flu = player.getAttachedOrElse(FLU, 0f);
			if (flu > 0) {
				rates.fever(flu);
				rates.ache(10 * flu);
				rates.multiply(Rate.THIRST, 2);
				rates.multiply(Rate.BREATH, 0.5f);
			}
		});
		HealthEvents.CONSUMED.register((player, stack) -> {
			if (stack.is(net.minecraft.world.item.Items.HONEY_BOTTLE)) {
				player.removeAttached(FLU);
			}
		});
	}

	/** A cough. */
	static void cough(ServerPlayer player) {
		if (Wearing.wears(player, Wearing.COVERS_BREATH)) {
			return;
		}
		for (ServerPlayer near : player.level().getEntitiesOfClass(ServerPlayer.class, player.getBoundingBox().inflate(2), other -> other != player)) {
			if (Health.active(near) && !Wearing.wears(near, Wearing.COVERS_BREATH)) {
				near.setAttached(FLU, 1f);
				Health.change(near, body -> body.add(BodyStat.STAMINA, -10));
			}
		}
	}
}
