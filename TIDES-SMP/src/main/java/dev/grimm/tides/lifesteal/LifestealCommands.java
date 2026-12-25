package dev.grimm.tides.lifesteal;

import com.mojang.brigadier.CommandDispatcher;
import dev.grimm.tides.config.TidesConfig;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** {@code /hearts} shows your own; operators can correct anyone's with {@code /hearts set}. */
public final class LifestealCommands {

	private LifestealCommands() {}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("hearts")
				.executes(context -> {
					ServerPlayer player = context.getSource().getPlayerOrException();
					TidesConfig.Lifesteal rules = TidesConfig.get().lifesteal;
					context.getSource().sendSuccess(() -> Component.translatable("message.tides.lifesteal.status",
							LifestealService.hearts(player), rules.minHearts, rules.maxHearts), false);
					return LifestealService.hearts(player);
				})
				.then(Commands.literal("set")
						.requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
						.then(Commands.argument("player", EntityArgument.player())
								.then(Commands.argument("hearts", IntegerArgument.integer(1, 100)).executes(context -> {
									ServerPlayer target = EntityArgument.getPlayer(context, "player");
									LifestealService.setHearts(target, IntegerArgument.getInteger(context, "hearts"));
									context.getSource().sendSuccess(() -> Component.translatable(
											"message.tides.lifesteal.set", target.getDisplayName(),
											LifestealService.hearts(target)), true);
									return 1;
								})))));
	}
}
