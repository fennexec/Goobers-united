package dev.grimm.tides.command;

import com.mojang.brigadier.CommandDispatcher;
import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.equipment.EquipmentMenu;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.frame.EffectFrameItem;
import dev.grimm.tides.frame.Frames;
import dev.grimm.tides.network.TidesNetworking;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.Resonance;
import dev.grimm.tides.patron.Wounds;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;
import java.util.Map;

/**
 * {@code /abilities}: everything a player may do. With no argument it opens the abilities menu; the
 * rest answer "what is my state" and use abilities without a key. Operators may add a player.
 */
public final class PlayerCommands {

	private PlayerCommands() {}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		var root = Commands.literal("abilities").executes(context -> {
			EquipmentMenu.open(context.getSource().getPlayerOrException());
			return 1;
		});
		// utility = R, active = V; skill and ultimate are the friendlier names for the same.
		for (var names : new Object[][] {{"utility", AbilitySlot.UTILITY}, {"skill", AbilitySlot.UTILITY},
				{"active", AbilitySlot.ACTIVE}, {"ultimate", AbilitySlot.ACTIVE}}) {
			AbilitySlot slot = (AbilitySlot) names[1];
			root.then(Commands.literal((String) names[0]).executes(context ->
					TidesNetworking.useAbility(context.getSource().getPlayerOrException(), slot)
							== AbilityService.Result.SUCCESS ? 1 : 0));
		}
		root.then(Cmd.forTargets(Commands.literal("info"), (context, player) -> info(player)));
		root.then(Cmd.forTargets(Commands.literal("frames"), (context, player) -> frames(player)));
		root.then(Cmd.forTargets(Commands.literal("cooldowns"), (context, player) -> cooldowns(player)));
		dispatcher.register(root);
	}

	private static Component info(ServerPlayer player) {
		var loadout = dev.grimm.tides.ability.LoadoutService.loadout(player);
		Component[] chosen = new Component[AbilitySlot.values().length];
		for (AbilitySlot slot : AbilitySlot.values()) {
			var entry = dev.grimm.tides.ability.LoadoutService.equipped(player, slot);
			chosen[slot.ordinal()] = entry == null ? Component.translatable("command.tides.info.empty") : entry.name();
		}
		return Component.translatable("command.tides.info", chosen[0], chosen[1], chosen[2], loadout.known().size(),
				Resonance.value(player), Resonance.max(), Wounds.get(player), EquipmentService.equipment(player).frames().size());
	}

	private static Component frames(ServerPlayer player) {
		var equipment = EquipmentService.equipment(player);
		var out = Component.translatable("command.tides.frames.header");
		boolean any = false;
		for (var stack : equipment.frames().values()) {
			if (stack.getItem() instanceof EffectFrameItem frame) {
				any = true;
				boolean works = Frames.active(player, frame.effect());
				out.append(Component.literal("\n ").append(stack.getHoverName().copy().withStyle(
								works ? ChatFormatting.GREEN : ChatFormatting.RED))
						.append(Component.literal(" - ").withStyle(ChatFormatting.GRAY))
						.append(Component.translatable("tooltip.tides.frame." + frame.effect().id()))
						.append(works ? Component.empty() : Component.translatable("command.tides.frames.inactive")
								.withStyle(ChatFormatting.RED)));
			} else if (!stack.isEmpty()) {
				any = true;
				out.append(Component.literal("\n ").append(stack.getHoverName()));
			}
		}
		return any ? out : Component.translatable("command.tides.frames.none");
	}

	private static Component cooldowns(ServerPlayer player) {
		long now = player.level().getGameTime();
		Map<ResourceLocation, Long> running = dev.grimm.tides.platform.Attach.get(player, TidesAttachments.COOLDOWNS, Map.of());
		var out = Component.translatable("command.tides.cooldowns.header");
		boolean any = false;
		for (var entry : new java.util.TreeMap<>(running).entrySet()) {
			long left = entry.getValue() - now;
			if (left > 0) {
				any = true;
				out.append(Component.literal(String.format(Locale.ROOT, "\n %s: %.1f s", entry.getKey().getPath(), left / 20.0)));
			}
		}
		return any ? out : Component.translatable("command.tides.cooldowns.none");
	}
}
