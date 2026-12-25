package dev.grimm.tides.ability;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.domain.DomainService;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesEquipment;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilityContext;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.TotemItem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.ArrayList;
import java.util.List;

/**
 * Makes a player's attributes match their Totem and Domain. Run every tick: anything no longer
 * earned is removed, so bonuses never stack or linger. The modifiers are saved with the player, so
 * extra health survives a relog.
 */
public final class AttributeBonuses {

	private static final String PREFIX = "bonus/";

	private AttributeBonuses() {}

	public static void apply(ServerPlayer player) {
		TidesEquipment equipment = EquipmentService.equipment(player);
		List<Ability.Bonus> wanted = new ArrayList<>();
		if (equipment.totem().getItem() instanceof TotemItem totem && !player.isSpectator()) {
			boolean domain = DomainService.isInOwnDomain(player);
			Ability passive = totem.ability(AbilitySlot.PASSIVE);
			if (passive != null) {
				wanted.addAll(passive.bonuses(new AbilityContext(player, TotemItem.stageOf(equipment.totem()),
						equipment.avatar(), domain)));
			}
			if (domain) {
				wanted.add(new Ability.Bonus(Attributes.MAX_HEALTH, "domain", totem.patron().domainHearts() * 2.0,
						AttributeModifier.Operation.ADD_VALUE));
			}
		}

		dev.grimm.tides.frame.Frames.bonuses(player, wanted);

		BuiltInRegistries.ATTRIBUTE.listElements().forEach(attribute -> {
			AttributeInstance instance = player.getAttribute(attribute);
			if (instance == null) {
				return;
			}
			for (AttributeModifier current : List.copyOf(instance.getModifiers())) {
				if (current.id().getNamespace().equals(TidesSMP.MOD_ID) && current.id().getPath().startsWith(PREFIX)
						&& wanted.stream().noneMatch(b -> b.attribute().value() == attribute.value() && id(b).equals(current.id()))) {
					instance.removeModifier(current.id());
				}
			}
		});
		for (Ability.Bonus bonus : wanted) {
			AttributeInstance instance = player.getAttribute(bonus.attribute());
			if (instance == null) {
				continue;
			}
			AttributeModifier modifier = new AttributeModifier(id(bonus), bonus.amount(), bonus.operation());
			if (!modifier.equals(instance.getModifier(id(bonus)))) {
				instance.addOrReplacePermanentModifier(modifier);
			}
		}
		if (player.getHealth() > player.getMaxHealth()) {
			player.setHealth(player.getMaxHealth());
		}
	}

	private static Identifier id(Ability.Bonus bonus) {
		return TidesSMP.id(PREFIX + bonus.key());
	}
}
