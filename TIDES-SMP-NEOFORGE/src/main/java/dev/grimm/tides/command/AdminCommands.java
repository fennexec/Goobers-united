package dev.grimm.tides.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.grimm.tides.ability.AbilityRegistry;
import dev.grimm.tides.ability.LoadoutService;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.frame.FrameEffect;
import dev.grimm.tides.mythic.FrameSlots;
import dev.grimm.tides.patron.Resonance;
import dev.grimm.tides.patron.Wounds;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Arrays;
import java.util.Map;

/**
 * {@code /tides}: the operator's toolbox. Where a command acts on a player, that player is the last,
 * optional argument and defaults to yourself; the exception is the commands that hand things out
 * ({@code class}, {@code frame}), where the player comes first.
 */
public final class AdminCommands {

	private static final SuggestionProvider<CommandSourceStack> EFFECTS =
			Cmd.words(() -> Arrays.stream(FrameEffect.values()).map(FrameEffect::id).toList());
	private static final SuggestionProvider<CommandSourceStack> SETTINGS =
			Cmd.words(() -> TidesConfig.settings().keySet());

	private AdminCommands() {}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		var root = Commands.literal("tides").requires(Cmd.operator());

		// /tides class <targets> <class>: learn and choose all of a patron's abilities.
		root.then(Commands.literal("class").then(Commands.argument(Cmd.TARGETS, EntityArgument.players())
				.then(Commands.argument("class", StringArgumentType.word()).suggests(Cmd.CLASS_NAMES)
						.executes(AdminCommands::setClass))));

		// /tides learn|forget <targets> <ability>|all, /tides equip <targets> <ability>
		root.then(Commands.literal("learn").then(Commands.argument(Cmd.TARGETS, EntityArgument.players())
				.then(Commands.literal("all").executes(context -> learn(context, null)))
				.then(Commands.argument("ability", ResourceLocationArgument.id()).suggests(Cmd.ABILITY_IDS)
						.executes(context -> learn(context, ResourceLocationArgument.getId(context, "ability"))))));
		root.then(Commands.literal("forget").then(Commands.argument(Cmd.TARGETS, EntityArgument.players())
				.then(Commands.literal("all").executes(context -> forget(context, null)))
				.then(Commands.argument("ability", ResourceLocationArgument.id()).suggests(Cmd.ABILITY_IDS)
						.executes(context -> forget(context, ResourceLocationArgument.getId(context, "ability"))))));
		root.then(Commands.literal("equip").then(Commands.argument(Cmd.TARGETS, EntityArgument.players())
				.then(Commands.argument("ability", ResourceLocationArgument.id()).suggests(Cmd.ABILITY_IDS)
						.executes(context -> equip(context, ResourceLocationArgument.getId(context, "ability"))))));

		// /tides frame <targets> give <effect> | clear
		root.then(Commands.literal("frame").then(Commands.argument(Cmd.TARGETS, EntityArgument.players())
				.then(Commands.literal("give").then(Commands.argument("effect", StringArgumentType.word()).suggests(EFFECTS)
						.executes(AdminCommands::giveFrame)))
				.then(Commands.literal("clear").executes(context -> {
					int n = 0;
					for (ServerPlayer player : EntityArgument.getPlayers(context, Cmd.TARGETS)) {
						for (var id : FrameSlots.ids()) {
							var stack = EquipmentService.equipment(player).frame(id);
							if (!stack.isEmpty()) {
								EquipmentService.set(player, EquipmentService.equipment(player).withFrame(id, ItemStack.EMPTY));
								give(player, stack);
								n++;
							}
						}
					}
					int cleared = n;
					context.getSource().sendSuccess(() -> Cmd.ok("Took " + cleared + " Frame(s) out of their slots."), true);
					return n;
				}))));

		root.then(Cmd.forTargets(Commands.literal("cooldown"), (context, player) -> {
			dev.grimm.tides.platform.Attach.set(player, TidesAttachments.COOLDOWNS, Map.of());
			return Cmd.ok("Cooldowns cleared.");
		}));
		root.then(Cmd.forTargets(Commands.literal("reset"), (context, player) -> {
			TestKit.reset(player);
			return Cmd.ok("Reset.");
		}));
		root.then(Cmd.forTargets(Commands.literal("kit"), (context, player) -> {
			TestKit.give(player);
			return Cmd.ok("Test kit given.");
		}));
		root.then(Commands.literal("resonance")
				.then(Cmd.forTargets(Commands.literal("fill"), (context, player) -> setResonance(player, Resonance.max())))
				.then(Cmd.forTargets(Commands.argument("value", IntegerArgumentType.integer(0, 1000)),
						(context, player) -> setResonance(player, IntegerArgumentType.getInteger(context, "value")))));
		root.then(Commands.literal("wounds").then(Cmd.forTargets(
				Commands.argument("count", IntegerArgumentType.integer(0, 3)), (context, player) -> {
					Wounds.set(player, IntegerArgumentType.getInteger(context, "count"));
					return Cmd.ok(Wounds.get(player) + " wound(s).");
				})));
		root.then(Commands.literal("course").executes(context -> {
			int stations = TestCourse.build(context.getSource().getPlayerOrException());
			context.getSource().sendSuccess(() -> Cmd.ok("Built the test course east of you: " + stations
					+ " stations, 13 blocks apart. Walk east."), true);
			return stations;
		}));

		// /tides config reload | get <path> | set <path> <value>
		root.then(Commands.literal("config")
				.then(Commands.literal("reload").executes(context -> {
					TidesConfig.reload();
					context.getSource().sendSuccess(() -> Cmd.ok("Reloaded config/tides.json."), true);
					return 1;
				}))
				.then(Commands.literal("get").then(Commands.argument("path", StringArgumentType.word()).suggests(SETTINGS)
						.executes(context -> {
							String path = StringArgumentType.getString(context, "path");
							String value = TidesConfig.settings().get(path);
							if (value == null) {
								context.getSource().sendFailure(Cmd.ok("No such setting: " + path));
								return 0;
							}
							context.getSource().sendSuccess(() -> Cmd.ok(path + " = " + value), false);
							return 1;
						})))
				.then(Commands.literal("set").then(Commands.argument("path", StringArgumentType.word()).suggests(SETTINGS)
						.then(Commands.argument("value", StringArgumentType.greedyString()).executes(context -> {
							String path = StringArgumentType.getString(context, "path");
							String error = TidesConfig.set(path, StringArgumentType.getString(context, "value").trim());
							if (error != null) {
								context.getSource().sendFailure(Cmd.ok(error));
								return 0;
							}
							context.getSource().sendSuccess(() -> Cmd.ok(path + " = " + TidesConfig.settings().get(path)
									+ " (saved)"), true);
							return 1;
						})))));
		dispatcher.register(root);
	}

	private static Component setResonance(ServerPlayer player, int value) {
		int set = Math.min(value, Resonance.max());
		dev.grimm.tides.platform.Attach.set(player, TidesAttachments.RESONANCE, set);
		return Cmd.ok("Resonance " + set + "/" + Resonance.max() + ".");
	}

	/** Learn and choose a patron's whole kit, replacing whatever was chosen. */
	private static int setClass(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context)
			throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		String name = StringArgumentType.getString(context, "class");
		var patron = Cmd.classes().get(name);
		if (patron == null) {
			context.getSource().sendFailure(Cmd.ok("Unknown class '" + name + "'. Try: " + String.join(", ", Cmd.classes().keySet())));
			return 0;
		}
		int n = 0;
		for (ServerPlayer player : EntityArgument.getPlayers(context, Cmd.TARGETS)) {
			equipKit(player, patron);
			n++;
		}
		int count = n;
		context.getSource().sendSuccess(() -> Cmd.ok(count + " player(s) now have the " + name + "'s abilities."), true);
		return n;
	}

	/** Learn every ability of a patron and put each in its slot; a slot the patron has nothing for is emptied. */
	public static void equipKit(ServerPlayer player, dev.grimm.tides.patron.Patron patron) {
		var loadout = LoadoutService.loadout(player);
		for (var slot : dev.grimm.tides.patron.AbilitySlot.values()) {
			loadout = loadout.equip(slot, null);
		}
		for (var entry : AbilityRegistry.all()) {
			if (entry.patron().equals(patron)) {
				loadout = loadout.learn(entry.id()).equip(entry.slot(), entry.id());
			}
		}
		LoadoutService.set(player, loadout);
	}

	private static int learn(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context,
			net.minecraft.resources.ResourceLocation id) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		var entry = id == null ? null : Cmd.ability(id);
		if (id != null && entry == null) {
			context.getSource().sendFailure(Cmd.ok("Unknown ability '" + id + "'."));
			return 0;
		}
		int n = 0;
		for (ServerPlayer player : EntityArgument.getPlayers(context, Cmd.TARGETS)) {
			for (var learned : entry == null ? AbilityRegistry.all() : java.util.List.of(entry)) {
				if (LoadoutService.learn(player, learned.id()) != LoadoutService.Learned.NOTHING) {
					n++;
				}
			}
		}
		int count = n;
		context.getSource().sendSuccess(() -> Cmd.ok("Taught " + count + " abilit" + (count == 1 ? "y." : "ies.")), true);
		return n;
	}

	private static int forget(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context,
			net.minecraft.resources.ResourceLocation id) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		var entry = id == null ? null : Cmd.ability(id);
		if (id != null && entry == null) {
			context.getSource().sendFailure(Cmd.ok("Unknown ability '" + id + "'."));
			return 0;
		}
		int n = 0;
		for (ServerPlayer player : EntityArgument.getPlayers(context, Cmd.TARGETS)) {
			if (entry == null) {
				n += LoadoutService.loadout(player).known().size();
				LoadoutService.set(player, dev.grimm.tides.ability.Loadout.EMPTY);
			} else if (LoadoutService.forget(player, entry.id())) {
				n++;
			}
		}
		int count = n;
		context.getSource().sendSuccess(() -> Cmd.ok("Forgot " + count + " abilit" + (count == 1 ? "y." : "ies.")), true);
		return n;
	}

	/** Learn the ability if needed and put it in its slot, even in combat. */
	private static int equip(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context,
			net.minecraft.resources.ResourceLocation id) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		var entry = Cmd.ability(id);
		if (entry == null) {
			context.getSource().sendFailure(Cmd.ok("Unknown ability '" + id + "'."));
			return 0;
		}
		int n = 0;
		for (ServerPlayer player : EntityArgument.getPlayers(context, Cmd.TARGETS)) {
			LoadoutService.set(player, LoadoutService.loadout(player).learn(entry.id()).equip(entry.slot(), entry.id()));
			n++;
		}
		int count = n;
		context.getSource().sendSuccess(() -> Cmd.ok(count + " player(s) now have " + entry.id() + " as their "
				+ entry.slot().getSerializedName() + "."), true);
		return n;
	}

	private static int giveFrame(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context)
			throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		String name = StringArgumentType.getString(context, "effect");
		FrameEffect effect = Arrays.stream(FrameEffect.values()).filter(e -> e.id().equals(name)).findFirst().orElse(null);
		if (effect == null) {
			context.getSource().sendFailure(Cmd.ok("Unknown Frame '" + name + "'."));
			return 0;
		}
		int n = 0;
		for (ServerPlayer player : EntityArgument.getPlayers(context, Cmd.TARGETS)) {
			ItemStack stack = new ItemStack(TidesContent.FRAMES.get(effect).get());
			var equipment = EquipmentService.equipment(player);
			var free = FrameSlots.ids().stream().filter(id -> equipment.frame(id).isEmpty()).findFirst();
			if (free.isPresent()) {
				EquipmentService.set(player, equipment.withFrame(free.get(), stack));
			} else {
				give(player, stack);
			}
			n++;
		}
		int count = n;
		context.getSource().sendSuccess(() -> Cmd.ok("Gave " + name + " to " + count + " player(s)."), true);
		return n;
	}

	static void give(ServerPlayer player, ItemStack stack) {
		if (!player.getInventory().add(stack)) {
			net.minecraft.world.level.block.Block.popResource(player.level(), player.blockPosition(), stack);
		}
	}
}
