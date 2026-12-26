package dev.bellum.wound;

import dev.bellum.Bellum;
import dev.bellum.ballistics.BulletSource;
import dev.malady.api.HealthEvents;
import dev.malady.injury.BodyPart;
import dev.malady.injury.ForeignBody;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;

import java.util.List;

/** What bullets leave in a body. For now each one stays where it went in. */
public final class BulletWounds {
	public static final InjuryType GUNSHOT = InjuryType.register(Bellum.id("gunshot"), new InjuryType.Properties()
			.bleeding(20, 2.5f).pain(45).impairment(0.6f).healing(1.4f).germs(6).closedBy(InjuryType.Closing.STITCHES).look(InjuryType.Look.HOLE).looksLike(InjuryType.DEEP_WOUND));
	public static final ForeignBody BULLET = ForeignBody.register(Bellum.id("bullet"), ForeignBody.Shape.SLUG, 12, 0xB8733F);

	private static final float SEVERITY_PER_DAMAGE = 7;

	private BulletWounds() {
	}

	public static void register() {
		HealthEvents.WOUNDS.register((player, source, damage) -> source instanceof BulletSource bullet
				? List.of(Injury.fresh(GUNSHOT, BodyPart.at(player, bullet.place()), damage * SEVERITY_PER_DAMAGE).lodged(BULLET, 1)) : null);
	}
}
