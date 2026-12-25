package dev.malady.test;

import dev.malady.api.HealthEvents;
import dev.malady.injury.BodyPart;
import dev.malady.injury.ForeignBody;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import net.fabricmc.api.ModInitializer;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageType;

import java.util.ArrayList;
import java.util.List;

/** As another mod would add wounds, with nothing but the API: bullets that stay in, and shrapnel. */
public final class TestFirearms implements ModInitializer {
	static final InjuryType GUNSHOT = InjuryType.register(id("gunshot"), new InjuryType.Properties()
			.bleeding(20, 2.5f).pain(45).impairment(0.6f).healing(1.4f).germs(6).closedBy(InjuryType.Closing.STITCHES).look(InjuryType.Look.HOLE).looksLike(InjuryType.DEEP_WOUND));
	static final InjuryType SHRAPNEL_WOUND = InjuryType.register(id("shrapnel_wound"), new InjuryType.Properties()
			.bleeding(12, 4).pain(30).impairment(0.4f).healing(2).germs(7).closedBy(InjuryType.Closing.STITCHES).look(InjuryType.Look.CUT).looksLike(InjuryType.LACERATION));
	static final ForeignBody BULLET = ForeignBody.register(id("bullet"), ForeignBody.Shape.SLUG, 12, 0xB08A4A);
	static final ForeignBody SHRAPNEL = ForeignBody.register(id("shrapnel"), ForeignBody.Shape.SHARD, 5, 0x9AA0A8);

	static final ResourceKey<DamageType> SHOT = ResourceKey.create(Registries.DAMAGE_TYPE, id("shot"));
	static final ResourceKey<DamageType> SPLINTERS = ResourceKey.create(Registries.DAMAGE_TYPE, id("splinters"));

	private static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath("malady-test", path);
	}

	@Override
	public void onInitialize() {
		HealthEvents.WOUNDS.register((player, source, damage) -> {
			var random = player.getRandom();
			if (source.is(SHOT)) {
				var from = source.getSourcePosition();
				BodyPart part = from == null ? BodyPart.hit(random) : BodyPart.at(player, from);
				return List.of(Injury.fresh(GUNSHOT, part, damage * 7).lodged(BULLET, 1));
			}
			if (source.is(SPLINTERS)) {
				List<Injury> wounds = new ArrayList<>();
				for (int i = 0; i < 3; i++) {
					wounds.add(Injury.fresh(SHRAPNEL_WOUND, BodyPart.hit(random), damage * 4).lodged(SHRAPNEL, 1 + random.nextInt(3)));
				}
				return wounds;
			}
			return null;
		});
	}
}
