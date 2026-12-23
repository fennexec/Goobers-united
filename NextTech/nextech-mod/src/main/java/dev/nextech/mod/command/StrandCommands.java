package dev.nextech.mod.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.energy.BatteryBlockEntity;
import dev.nextech.mod.content.energy.EnergyDeviceTypes;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.state.BatteryClaims.Claim;
import dev.nextech.mod.energy.EnergyWorld;
import dev.nextech.mod.energy.StrandedEnergy;
import dev.nextech.mod.energy.StrandedEnergy.Reclaim;
import dev.nextech.mod.energy.StrandedEnergy.Strand;
import dev.nextech.mod.energy.StrandedEnergy.StrandClass;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Locale;

/**
 * {@code /nextech energy strand} (docs/BATTERY_BANKS.md §10): battery energy whose device is not loaded, and
 * moving it into a claimed item. Operators only (the {@code /nextech} root). {@code list} and a reclaim
 * without {@code --confirm} change nothing; nothing here loads a chunk.
 */
final class StrandCommands {
	/** Records per page: every battery in an unloaded chunk is DORMANT, so a listing can be long. */
	private static final int PAGE_SIZE = 10;
	private static final SimpleCommandExceptionType NOT_RUNNING =
			new SimpleCommandExceptionType(Component.literal("The NexTech device store is not running"));

	private StrandCommands() {
	}

	static LiteralArgumentBuilder<CommandSourceStack> build() {
		return Commands.literal("strand")
				.then(listOf(listOf(listOf(Commands.literal("list"), null), StrandClass.ORPHANED), StrandClass.DORMANT))
				.then(Commands.literal("reclaim").then(Commands.argument("device", UuidArgument.uuid())
						.executes(ctx -> reclaim(ctx, false, false))
						.then(Commands.literal("--confirm").executes(ctx -> reclaim(ctx, false, true)))
						.then(Commands.literal("--uncertain").executes(ctx -> reclaim(ctx, true, false))
								.then(Commands.literal("--confirm").executes(ctx -> reclaim(ctx, true, true))))));
	}

	/** Adds "[page]" (and, for a class, its name) to the list command. */
	private static LiteralArgumentBuilder<CommandSourceStack> listOf(LiteralArgumentBuilder<CommandSourceStack> list, StrandClass only) {
		LiteralArgumentBuilder<CommandSourceStack> at = only == null ? list : Commands.literal(only.name().toLowerCase(Locale.ROOT));
		at.executes(ctx -> list(ctx, only, 1)).then(Commands.argument("page", IntegerArgumentType.integer(1))
				.executes(ctx -> list(ctx, only, IntegerArgumentType.getInteger(ctx, "page"))));
		return only == null ? at : list.then(at);
	}

	private static DeviceManager devices() throws CommandSyntaxException {
		return NexTechRuntime.devices().orElseThrow(NOT_RUNNING::create);
	}

	private static void send(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendSuccess(() -> Component.literal(text), false);
	}

	private static String chunk(DeviceLocation l) {
		return "chunk " + (l.x() >> 4) + " " + (l.z() >> 4) + " in " + l.dimension();
	}

	private static String describe(Strand s, long now) {
		StringBuilder b = new StringBuilder();
		b.append(s.device()).append(' ').append(s.kind()).append(' ').append(String.format(Locale.ROOT, "%,d FE", s.state().stored())).append(' ')
				.append(BatteryBlockEntity.label(s.state().mode())).append(": ").append(s.evidence());
		s.location().ifPresent(l -> b.append("; at ").append(l));
		s.record().ifPresent(r -> {
			r.owner().ifPresent(o -> b.append(", owner ").append(o));
			b.append(", last seen ").append(String.format(Locale.ROOT, "%.1f", Math.max(0, now - r.lastSeenAt()) / 24_000.0)).append(" d ago");
		});
		s.decides().ifPresent(l -> b.append("; loading ").append(chunk(l)).append(" would decide"));
		return b.toString();
	}

	private static int list(CommandContext<CommandSourceStack> ctx, StrandClass only, int page) throws CommandSyntaxException {
		DeviceManager devices = devices();
		long now = ctx.getSource().getServer().overworld().getGameTime();
		List<Strand> all = StrandedEnergy.list(ctx.getSource().getServer(), devices);
		List<Strand> shown = all.stream().filter(s -> only == null || s.kind() == only).toList(); // ORPHANED first
		int pages = Math.max(1, (shown.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		int at = Math.min(page, pages);
		for (Strand s : shown.subList((at - 1) * PAGE_SIZE, Math.min(shown.size(), at * PAGE_SIZE))) {
			send(ctx, describe(s, now));
		}
		if (pages > 1) {
			send(ctx, "Page " + at + " of " + pages);
		}
		long orphans = all.stream().filter(s -> s.kind() == StrandClass.ORPHANED).count();
		send(ctx, String.format(Locale.ROOT, "%d battery record(s) with energy not loaded: %d ORPHANED (%,d FE), %d DORMANT (%,d FE)", all.size(), orphans,
				fe(all, StrandClass.ORPHANED), all.size() - orphans, fe(all, StrandClass.DORMANT)));
		return shown.size();
	}

	private static long fe(List<Strand> all, StrandClass kind) {
		return all.stream().filter(s -> s.kind() == kind).mapToLong(s -> s.state().stored()).sum();
	}

	private static int reclaim(CommandContext<CommandSourceStack> ctx, boolean uncertain, boolean confirm) throws CommandSyntaxException {
		DeviceManager devices = devices();
		EnergyWorld world = NexTechRuntime.energy().orElseThrow(NOT_RUNNING::create);
		DeviceId id = new DeviceId(UuidArgument.getUuid(ctx, "device"));
		if (!devices.states().idsOfType(EnergyDeviceTypes.BATTERY.id()).contains(id)) {
			ctx.getSource().sendFailure(Component.literal("No battery state for device " + id));
			return 0;
		}
		Strand s = StrandedEnergy.classify(ctx.getSource().getServer(), devices, id);
		String refusal = StrandedEnergy.refusal(world, devices, s, uncertain);
		if (refusal != null) {
			ctx.getSource().sendFailure(Component.literal("Not reclaimed: " + refusal + s.decides().map(l -> " (" + chunk(l) + ")").orElse("")));
			return 0;
		}
		if (s.kind() == StrandClass.DORMANT) {
			send(ctx, "UNCERTAIN: " + s.evidence() + ", so this battery may still be in the world; if it is, it will be empty when it loads"
					+ s.decides().map(l -> ". Loading " + chunk(l) + " would decide").orElse(""));
		}
		if (!confirm) {
			send(ctx, String.format(Locale.ROOT, "Dry run: would move %,d FE (%s) of %s %s into a new claim. Add --confirm.", s.state().stored(),
					BatteryBlockEntity.label(s.state().mode()), s.kind(), id));
			return 0;
		}
		Reclaim r = StrandedEnergy.reclaim(ctx.getSource().getServer(), world, devices, id, uncertain);
		if (r.refusal() != null) {
			ctx.getSource().sendFailure(Component.literal("Not reclaimed: " + r.refusal()));
			return 0;
		}
		Claim c = r.claim();
		NexTechLog.ENERGY.warn("Operator {} reclaimed {} FE of {} battery {}{} into claim {}", ctx.getSource().getTextName(), c.stored(), s.kind(), id,
				uncertain ? " (--uncertain)" : "", c.id());
		ServerPlayer player = ctx.getSource().getPlayer();
		if (player != null) {
			ClaimCommands.hand(player, c);
		}
		send(ctx, String.format(Locale.ROOT, "Reclaimed %,d FE of %s into claim %s%s", c.stored(), id, c.id(),
				player != null ? ": you have the item" : "; hand it out with 'nextech energy claims give " + c.id() + " <player>'"));
		return 1;
	}
}
