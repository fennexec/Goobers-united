package dev.nextech.mod.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.nextech.core.energy.StorageMode;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.BatteryClaim;
import dev.nextech.mod.content.energy.EnergyContent;
import dev.nextech.mod.device.state.BatteryClaims;
import dev.nextech.mod.device.state.BatteryClaims.Claim;
import dev.nextech.mod.device.state.BatteryClaims.State;
import dev.nextech.mod.platform.Ids;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * {@code /nextech energy claims} (docs/BATTERY_BANKS.md §3.3, §10): operator inspection and recovery of
 * charged-battery claims. {@code list} and {@code show} are read-only. {@code give} hands out another
 * item for an ISSUED claim (always safe: copies compete for one redemption). {@code restore} and
 * {@code purge} change what energy exists: each needs {@code --confirm}, says how many FE it creates or
 * destroys, and is logged. Without {@code --confirm} a purge is a dry run.
 */
final class ClaimCommands {
	private static final long TICKS_PER_DAY = 24_000;
	private static final SimpleCommandExceptionType NOT_RUNNING =
			new SimpleCommandExceptionType(Component.literal("The NexTech device store is not running"));

	private ClaimCommands() {
	}

	static LiteralArgumentBuilder<CommandSourceStack> build() {
		return Commands.literal("claims")
				.then(Commands.literal("list")
						.executes(ctx -> list(ctx, null, 0)).then(olderThan(null))
						.then(Commands.literal("issued").executes(ctx -> list(ctx, "issued", 0)).then(olderThan("issued")))
						.then(Commands.literal("redeemed").executes(ctx -> list(ctx, "redeemed", 0)).then(olderThan("redeemed")))
						.then(Commands.literal("quarantined").executes(ctx -> list(ctx, "quarantined", 0))))
				.then(Commands.literal("show")
						.then(Commands.argument("claim", StringArgumentType.word()).executes(ClaimCommands::show)))
				.then(Commands.literal("give")
						.then(Commands.argument("claim", StringArgumentType.word())
								.then(Commands.argument("player", EntityArgument.player()).executes(ClaimCommands::give))))
				.then(Commands.literal("restore")
						.then(Commands.argument("quarantined", IntegerArgumentType.integer(1))
								.then(Commands.argument("stored", LongArgumentType.longArg(0, BatteryBlockEntity.CAPACITY))
										.then(Commands.argument("mode", StringArgumentType.word())
												.executes(ctx -> restore(ctx, false))
												.then(Commands.literal("--confirm").executes(ctx -> restore(ctx, true)))))))
				.then(Commands.literal("purge")
						.then(Commands.literal("--state")
								.then(purgeState("issued", State.ISSUED))
								.then(purgeState("redeemed", State.REDEEMED))));
	}

	private static LiteralArgumentBuilder<CommandSourceStack> olderThan(String filter) {
		return Commands.literal("--older-than").then(Commands.argument("days", IntegerArgumentType.integer(0))
				.executes(ctx -> list(ctx, filter, IntegerArgumentType.getInteger(ctx, "days"))));
	}

	/** Gives a player an item for an ISSUED claim (into the inventory, or at their feet if it is full). */
	static void hand(ServerPlayer player, Claim c) {
		ItemStack stack = new ItemStack(EnergyContent.BATTERY);
		stack.set(EnergyContent.BATTERY_CLAIM, new BatteryClaim(c.id(), c.stored(), c.mode()));
		if (!player.getInventory().add(stack)) {
			player.drop(stack, false);
		}
	}

	private static LiteralArgumentBuilder<CommandSourceStack> purgeState(String name, State state) {
		RequiredArgumentBuilder<CommandSourceStack, Integer> days = Commands.argument("days", IntegerArgumentType.integer(0))
				.executes(ctx -> purge(ctx, state, IntegerArgumentType.getInteger(ctx, "days"), false))
				.then(Commands.literal("--confirm").executes(ctx -> purge(ctx, state, IntegerArgumentType.getInteger(ctx, "days"), true)));
		return Commands.literal(name)
				.executes(ctx -> purge(ctx, state, 0, false))
				.then(Commands.literal("--confirm").executes(ctx -> purge(ctx, state, 0, true)))
				.then(Commands.literal("--older-than").then(days));
	}

	private static BatteryClaims claims() throws CommandSyntaxException {
		return NexTechRuntime.devices().orElseThrow(NOT_RUNNING::create).states().claims();
	}

	private static long now(CommandContext<CommandSourceStack> ctx) {
		return ctx.getSource().getServer().overworld().getGameTime();
	}

	private static void send(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendSuccess(() -> Component.literal(text), false);
	}

	private static String describe(Claim c, long now) {
		StringBuilder b = new StringBuilder();
		b.append(c.id()).append(' ').append(c.state()).append(' ').append(String.format(Locale.ROOT, "%,d FE", c.stored()))
				.append(c.state() == State.REDEEMED ? " (tombstone)" : "").append(' ').append(BatteryBlockEntity.label(c.mode()))
				.append(" from ").append(c.source()).append(" at ").append(c.sourceLocation())
				.append(c.sourceOwner() == null ? "" : " owner " + c.sourceOwner())
				.append(", issued ").append(Math.max(0, now - c.issuedAt()) / TICKS_PER_DAY).append(" d ago");
		if (c.redeemedBy() != null) {
			b.append(", redeemed by ").append(c.redeemedBy()).append(" at ").append(c.redeemedLocation());
		}
		return b.toString();
	}

	private static int list(CommandContext<CommandSourceStack> ctx, String filter, int days) throws CommandSyntaxException {
		BatteryClaims claims = claims();
		long now = now(ctx);
		int n = 0;
		if (!"quarantined".equals(filter)) {
			List<Claim> shown = claims.all().stream()
					.filter(c -> filter == null || c.state().name().equalsIgnoreCase(filter))
					.filter(c -> days == 0 || c.issuedAt() <= now - days * TICKS_PER_DAY)
					.sorted(Comparator.comparing(Claim::issuedAt).thenComparing(Claim::id)).toList();
			long fe = 0;
			for (Claim c : shown) {
				send(ctx, describe(c, now));
				if (c.state() == State.ISSUED) {
					fe += c.stored();
				}
			}
			n += shown.size();
			send(ctx, String.format(Locale.ROOT, "%d claim(s); %,d FE held by ISSUED claims", shown.size(), fe));
		}
		if (filter == null || "quarantined".equals(filter)) {
			for (int i = 0; i < claims.quarantineSize(); i++) {
				send(ctx, "quarantined #" + (i + 1) + ": " + claims.quarantined(i));
			}
			n += claims.quarantineSize();
			send(ctx, claims.quarantineSize() + " quarantined claim(s)");
		}
		return n;
	}

	private static int show(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		BatteryClaims claims = claims();
		String arg = StringArgumentType.getString(ctx, "claim");
		if (arg.startsWith("#")) {
			try {
				int i = Integer.parseInt(arg.substring(1)) - 1;
				if (i >= 0 && i < claims.quarantineSize()) {
					send(ctx, "quarantined #" + (i + 1) + ": " + claims.quarantined(i));
					return 1;
				}
			} catch (NumberFormatException ignored) {
				// fall through
			}
			ctx.getSource().sendFailure(Component.literal("No quarantined claim " + arg));
			return 0;
		}
		UUID id = parse(ctx, arg);
		if (id == null) {
			return 0;
		}
		Claim c = claims.get(id).orElse(null);
		if (c == null) {
			ctx.getSource().sendFailure(Component.literal("No claim " + id));
			return 0;
		}
		send(ctx, describe(c, now(ctx)));
		return 1;
	}

	private static int give(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		BatteryClaims claims = claims();
		UUID id = parse(ctx, StringArgumentType.getString(ctx, "claim"));
		if (id == null) {
			return 0;
		}
		Claim c = claims.get(id).orElse(null);
		if (c == null || c.state() != State.ISSUED) {
			ctx.getSource().sendFailure(Component.literal("Claim " + id + " is not ISSUED; nothing to give"));
			return 0;
		}
		ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
		hand(player, c);
		NexTechLog.ENERGY.info("{} gave {} an item for claim {} ({} FE)", ctx.getSource().getTextName(), player.getName().getString(), id, c.stored());
		send(ctx, "Gave " + player.getName().getString() + " a battery for claim " + id + " (redeemable once, whichever copy is placed first)");
		return 1;
	}

	private static int restore(CommandContext<CommandSourceStack> ctx, boolean confirm) throws CommandSyntaxException {
		BatteryClaims claims = claims();
		int index = IntegerArgumentType.getInteger(ctx, "quarantined") - 1;
		long stored = LongArgumentType.getLong(ctx, "stored");
		StorageMode mode = mode(StringArgumentType.getString(ctx, "mode"));
		if (mode == null) {
			ctx.getSource().sendFailure(Component.literal("Mode must be one of normal, charge_only, discharge_only, off"));
			return 0;
		}
		if (!confirm) {
			send(ctx, String.format(Locale.ROOT, "Dry run: would create an ISSUED claim of %,d FE (%s) from quarantined #%d. Add --confirm.",
					stored, BatteryBlockEntity.label(mode), index + 1));
			return 0;
		}
		Claim c;
		try {
			BlockPos pos = BlockPos.containing(ctx.getSource().getPosition());
			c = claims.restore(index, stored, mode, Ids.location(ctx.getSource().getLevel().dimension(), pos), now(ctx));
		} catch (IllegalArgumentException e) {
			ctx.getSource().sendFailure(Component.literal(e.getMessage()));
			return 0;
		}
		NexTechLog.ENERGY.warn("Operator assertion by {}: quarantined claim #{} restored as ISSUED claim {}: {} FE created ({})",
				ctx.getSource().getTextName(), index + 1, c.id(), stored, BatteryBlockEntity.label(mode));
		send(ctx, String.format(Locale.ROOT, "Restored as ISSUED claim %s: %,d FE created. Use 'claims give' for an item.", c.id(), stored));
		return 1;
	}

	private static int purge(CommandContext<CommandSourceStack> ctx, State state, int days, boolean confirm) throws CommandSyntaxException {
		BatteryClaims claims = claims();
		long now = now(ctx);
		long cutoff = now - days * TICKS_PER_DAY;
		List<Claim> victims = claims.all().stream()
				.filter(c -> c.state() == state)
				.filter(c -> (state == State.REDEEMED ? c.redeemedAt() : c.issuedAt()) <= cutoff)
				.sorted(Comparator.comparing(Claim::id)).toList();
		long fe = state == State.ISSUED ? victims.stream().mapToLong(Claim::stored).sum() : 0;
		String what = state == State.ISSUED
				? String.format(Locale.ROOT, "%,d FE destroyed", fe)
				: "no energy (tombstones only; copies of these claims will then read as unknown)";
		if (!confirm) {
			send(ctx, String.format(Locale.ROOT, "Dry run: %d %s claim(s) older than %d day(s); purging would mean %s. Add --confirm.",
					victims.size(), state.name().toLowerCase(Locale.ROOT), days, what));
			return 0;
		}
		for (Claim c : victims) {
			claims.purge(c.id());
			if (state == State.ISSUED) {
				NexTechLog.ENERGY.warn("Operator {} purged ISSUED claim {}: {} FE destroyed", ctx.getSource().getTextName(), c.id(), c.stored());
			}
		}
		NexTechLog.ENERGY.warn("Operator {} purged {} {} claim(s): {}", ctx.getSource().getTextName(), victims.size(), state, what);
		send(ctx, String.format(Locale.ROOT, "Purged %d %s claim(s): %s", victims.size(), state.name().toLowerCase(Locale.ROOT), what));
		return victims.size();
	}

	private static UUID parse(CommandContext<CommandSourceStack> ctx, String s) {
		try {
			return UUID.fromString(s);
		} catch (IllegalArgumentException e) {
			ctx.getSource().sendFailure(Component.literal("Not a claim id: " + s));
			return null;
		}
	}

	static StorageMode mode(String s) {
		return switch (s.toLowerCase(Locale.ROOT)) {
			case "normal", "both" -> StorageMode.BOTH;
			case "charge_only", "input_only" -> StorageMode.INPUT_ONLY;
			case "discharge_only", "output_only" -> StorageMode.OUTPUT_ONLY;
			case "off", "disabled" -> StorageMode.DISABLED;
			default -> null;
		};
	}
}
