package dev.malady.body;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** {@code /malady body get|set|reset}, for operators. */
public final class BodyCommand {
	private BodyCommand() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		RequiredArgumentBuilder<CommandSourceStack, EntitySelector> set = argument("player", EntityArgument.player());
		for (BodyStat stat : BodyStat.values()) {
			set.then(literal(stat.id()).then(argument("value", FloatArgumentType.floatArg(stat.min(), stat.max())).executes(context ->
					set(context.getSource(), EntityArgument.getPlayer(context, "player"), stat, FloatArgumentType.getFloat(context, "value")))));
		}
		LiteralArgumentBuilder<CommandSourceStack> body = literal("body")
				.then(literal("get").then(argument("player", EntityArgument.player())
						.executes(context -> get(context.getSource(), EntityArgument.getPlayer(context, "player")))))
				.then(literal("set").then(set))
				.then(literal("reset").then(argument("player", EntityArgument.player())
						.executes(context -> reset(context.getSource(), EntityArgument.getPlayer(context, "player")))));
		dispatcher.register(literal("malady").requires(source -> source.hasPermission(2)).then(body));
	}

	private static int get(CommandSourceStack source, ServerPlayer player) {
		Body body = Bodies.get(player);
		source.sendSuccess(() -> Component.translatable("commands.malady.body.title", player.getDisplayName()), false);
		for (BodyStat stat : BodyStat.values()) {
			source.sendSuccess(() -> Component.translatable("commands.malady.body.value", stat.id(), format(body.get(stat))), false);
		}
		return 1;
	}

	private static int set(CommandSourceStack source, ServerPlayer player, BodyStat stat, float value) {
		Bodies.update(player, body -> body.with(stat, value));
		source.sendSuccess(() -> Component.translatable("commands.malady.body.set", stat.id(), player.getDisplayName(), format(value)), true);
		return 1;
	}

	private static int reset(CommandSourceStack source, ServerPlayer player) {
		Bodies.update(player, body -> Body.HEALTHY);
		source.sendSuccess(() -> Component.translatable("commands.malady.body.reset", player.getDisplayName()), true);
		return 1;
	}

	private static String format(float value) {
		return String.format(Locale.ROOT, "%.1f", value);
	}
}
