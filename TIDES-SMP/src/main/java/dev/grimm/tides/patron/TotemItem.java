package dev.grimm.tides.patron;

import dev.grimm.tides.content.TidesComponents;
import dev.grimm.tides.combat.CombatTracker;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.equipment.EquipmentService;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * A physical Totem of one patron. Its abilities are optional: an ability that has not been
 * designed yet is simply absent. The upgrade stage is stored on the item stack.
 */
public class TotemItem extends Item {

	/** The abilities of a Totem; {@code null} where none has been designed. */
	public record Abilities(@Nullable Ability passive, @Nullable Ability utility, @Nullable Ability active) {
		public static final Abilities NONE = new Abilities(null, null, null);
	}

	private final Patron patron;
	private final Abilities abilities;

	public TotemItem(Properties properties, Patron patron, Abilities abilities) {
		super(properties);
		this.patron = patron;
		this.abilities = abilities;
	}

	public Patron patron() {
		return patron;
	}

	public @Nullable Ability ability(AbilitySlot slot) {
		return switch (slot) {
			case PASSIVE -> abilities.passive();
			case UTILITY -> abilities.utility();
			case ACTIVE -> abilities.active();
		};
	}

	public static TotemStage stageOf(ItemStack stack) {
		return stack.getOrDefault(TidesComponents.TOTEM_STAGE, TotemStage.PASSIVE);
	}

	/** Using a Totem equips it if the Totem slot is empty. */
	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (player instanceof ServerPlayer serverPlayer) {
			if (CombatTracker.inCombat(serverPlayer)) {
				EquipmentMenu.refuseInCombat(serverPlayer);
				return InteractionResult.FAIL;
			}
			ItemStack held = player.getItemInHand(hand);
			if (!EquipmentService.equipment(serverPlayer).totem().isEmpty()) {
				serverPlayer.sendOverlayMessage(Component.translatable("message.tides.totem_slot_occupied"));
				return InteractionResult.FAIL;
			}
			EquipmentService.setTotem(serverPlayer, held.copyWithCount(1));
			held.shrink(1);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	@SuppressWarnings("deprecation")
	public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
			Consumer<Component> lines, TooltipFlag flag) {
		lines.accept(patron.displayName());
		lines.accept(Component.translatable("tooltip.tides.stage", stageOf(stack).displayName()));
		lines.accept(Component.translatable("tooltip." + patron.id().getNamespace() + ".ability." + patron.id().getPath())
				.withStyle(net.minecraft.ChatFormatting.GRAY));
	}
}
