package dev.bellum.ballistics;

import dev.bellum.gun.Cartridge;
import dev.malady.injury.BodyPart;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;

/** What armor does against bullets: by the piece that covers a part, not by Minecraft's sum over all. */
final class Armor {
	/** Joules that a piece as good as diamond stops, and more for each point of toughness. */
	private static final double BEST = 900;
	private static final double TOUGH = 40;
	/** How much better it holds a bullet that opens up on it: iron stops such a 9 mm even at the muzzle. */
	private static final double OPENED = 1.6;

	private Armor() {
	}

	/** Which piece covers a part. Boots cover too little of a leg to count for more than the leggings. */
	private static EquipmentSlot slot(LivingEntity body, BodyPart part) {
		if (!body.getItemBySlot(EquipmentSlot.BODY).isEmpty()) { // of horses and wolves
			return part == BodyPart.TORSO ? EquipmentSlot.BODY : null;
		}
		return switch (part) {
			case HEAD -> EquipmentSlot.HEAD;
			case RIGHT_LEG, LEFT_LEG -> EquipmentSlot.LEGS;
			default -> EquipmentSlot.CHEST;
		};
	}

	/** Joules it takes to get through what covers a part; 0 if nothing does. */
	static double stops(LivingEntity body, BodyPart part, Cartridge cartridge, RandomSource random) {
		EquipmentSlot slot = slot(body, part);
		if (slot == null) {
			return 0;
		}
		double[] worth = new double[2];
		body.getItemBySlot(slot).forEachModifier(slot, (attribute, modifier) -> {
			if (attribute.is(Attributes.ARMOR)) {
				worth[0] += modifier.amount();
			} else if (attribute.is(Attributes.ARMOR_TOUGHNESS)) {
				worth[1] += modifier.amount();
			}
		});
		double most = switch (slot) { // of diamond
			case HEAD -> 3;
			case LEGS -> 6;
			case BODY -> 11;
			default -> 8;
		};
		double good = Math.min(1.2, worth[0] / most);
		return good <= 0 ? 0 : (BEST * good * good * good + TOUGH * worth[1]) * (0.9 + 0.2 * random.nextDouble()) * (cartridge.opens() ? OPENED : 1);
	}

	/** Each bullet that hits it costs it something. */
	static void wear(LivingEntity body, BodyPart part, double joules) {
		EquipmentSlot slot = slot(body, part);
		if (slot != null) {
			ItemStack piece = body.getItemBySlot(slot);
			piece.hurtAndBreak(1 + (int) (joules / 100), body, slot);
		}
	}
}
