package dev.nextech.mod.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.nextech.api.ApiVersion;
import dev.nextech.api.NexTechApi;
import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.device.DeviceType;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.platform.Ids;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * {@code /nextech} administration and debugging commands (permission level 2).
 *
 * <pre>
 * /nextech version
 * /nextech device stats
 * /nextech device list [page]
 * /nextech device info &lt;uuid&gt;
 * /nextech device at &lt;pos&gt;
 * /nextech device orphans
 * /nextech device purge-orphans
 * /nextech data quarantine
 * /nextech chunk &lt;pos&gt;                       (read-only: load state, ticket level, tickets, players)
 * /nextech energy stats                       (read-only)
 * /nextech energy networks [page]             (read-only)
 * /nextech energy network &lt;pos&gt;              (read-only)
 * /nextech energy node &lt;pos&gt;                 (read-only)
 * /nextech energy verify                      (read-only)
 * /nextech energy switch &lt;pos&gt; open|close    (same path as a player using the switch)
 * /nextech energy breaker &lt;pos&gt; trip|reset  (same path as a player using the breaker)
 * /nextech cable info|place|remove &lt;pos&gt;, stats, reset-index   (CableCommands)
 * </pre>
 */
public final class NexTechCommands {
	private static final int PAGE_SIZE = 10;
	private static final SimpleCommandExceptionType NOT_RUNNING =
			new SimpleCommandExceptionType(Component.literal("The NexTech device manager is not running"));

	private NexTechCommands() {
	}

	/**
	 * Registers the commands.
	 *
	 * @param dispatcher the dispatcher
	 */
	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("nextech")
				.requires(source -> source.hasPermission(2))
				.then(Commands.literal("version").executes(NexTechCommands::version))
				.then(Commands.literal("device")
						.then(Commands.literal("stats").executes(NexTechCommands::stats))
						.then(Commands.literal("list")
								.executes(ctx -> list(ctx, 1))
								.then(Commands.argument("page", IntegerArgumentType.integer(1))
										.executes(ctx -> list(ctx, IntegerArgumentType.getInteger(ctx, "page")))))
						.then(Commands.literal("info")
								.then(Commands.argument("id", UuidArgument.uuid()).executes(NexTechCommands::info)))
						.then(Commands.literal("at")
								.then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(NexTechCommands::at)))
						.then(Commands.literal("orphans").executes(NexTechCommands::orphans))
						.then(Commands.literal("purge-orphans").executes(NexTechCommands::purgeOrphans))
						.then(OwnershipCommands.node()))
				.then(Commands.literal("data")
						.then(Commands.literal("quarantine").executes(NexTechCommands::quarantine)))
				.then(EnergyCommands.build().then(ClaimCommands.build()).then(StrandCommands.build()))
				.then(CableCommands.build())
				.then(LaptopCommands.build())
				.then(NetCommands.build())
				.then(ChunkCommands.build()));
	}

	private static DeviceManager manager() throws CommandSyntaxException {
		return NexTechRuntime.devices().orElseThrow(NOT_RUNNING::create);
	}

	private static void send(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendSuccess(() -> Component.literal(text), false);
	}

	private static int version(CommandContext<CommandSourceStack> ctx) {
		send(ctx, "NexTech API " + ApiVersion.string() + "; device types: " + NexTechApi.get().deviceTypes().entries().size()
				+ ", capabilities: " + NexTechApi.get().capabilities().entries().size());
		return 1;
	}

	private static int stats(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		DeviceManager m = manager();
		send(ctx, String.format("Devices: %d total, %d active, %d dormant, %d carried, %d orphaned; %d live hosts, %d pending; %d states; quarantine: %d registry, %d state",
				m.registry().size(), m.registry().count(DeviceStatus.ACTIVE), m.registry().count(DeviceStatus.DORMANT),
				m.registry().count(DeviceStatus.STOWED),
				m.registry().count(DeviceStatus.ORPHANED), m.liveHostCount(), m.pendingHostCount(), m.states().size(),
				m.registryData().quarantineSize(), m.states().quarantineSize()));
		return m.registry().size();
	}

	private static int list(CommandContext<CommandSourceStack> ctx, int page) throws CommandSyntaxException {
		List<DeviceRecord> all = manager().registry().snapshot();
		int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
		int p = Math.min(page, pages);
		send(ctx, "Devices (page " + p + "/" + pages + ", " + all.size() + " total):");
		for (DeviceRecord r : all.subList((p - 1) * PAGE_SIZE, Math.min(all.size(), p * PAGE_SIZE))) {
			send(ctx, " " + r.id() + " " + r.typeId() + " " + r.status() + " @ " + r.location());
		}
		return all.size();
	}

	private static int info(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		UUID uuid = UuidArgument.getUuid(ctx, "id");
		return describe(ctx, manager(), manager().find(new DeviceId(uuid)));
	}

	private static int at(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		BlockPos pos = BlockPosArgument.getBlockPos(ctx, "pos");
		DeviceManager m = manager();
		return describe(ctx, m, m.findAt(Ids.location(ctx.getSource().getLevel().dimension(), pos)));
	}

	private static int describe(CommandContext<CommandSourceStack> ctx, DeviceManager m, Optional<DeviceInfo> found) {
		if (found.isEmpty()) {
			ctx.getSource().sendFailure(Component.literal("No such device"));
			return 0;
		}
		DeviceInfo d = found.get();
		send(ctx, "Device " + d.id());
		send(ctx, " type: " + d.typeId() + (NexTechApi.get().deviceTypes().contains(d.typeId()) ? "" : " (UNREGISTERED)"));
		send(ctx, " status: " + d.status() + d.orphanReason().map(r -> " (" + r + ")").orElse(""));
		send(ctx, " location: " + d.location());
		send(ctx, " owner: " + d.owner().map(UUID::toString).orElse("none"));
		send(ctx, " created: tick " + d.createdAt() + ", last seen: tick " + d.lastSeenAt());
		Optional<DeviceType> type = NexTechApi.get().deviceTypes().get(d.typeId());
		if (type.isPresent()) {
			StringBuilder caps = new StringBuilder(" capabilities:");
			for (CapabilityKey<?> key : type.get().declaredCapabilities()) {
				boolean live = m.capability(d.id(), key).isPresent();
				caps.append(' ').append(key.id()).append(live ? " [live]" : " [declared]");
			}
			send(ctx, caps.toString());
		}
		m.capability(d.id(), dev.nextech.api.capability.NexTechCapabilities.DIAGNOSTICS)
				.ifPresent(diag -> diag.describe((label, value) -> send(ctx, "  " + label + ": " + value)));
		return 1;
	}

	private static int orphans(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		List<DeviceRecord> orphans = manager().orphans();
		send(ctx, orphans.size() + " orphaned device record(s):");
		for (DeviceRecord r : orphans) {
			send(ctx, " " + r.id() + " " + r.typeId() + " " + r.orphanCause() + " @ " + r.location());
		}
		return orphans.size();
	}

	private static int purgeOrphans(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		DeviceManager m = manager();
		// a purged record takes its state with it: say how much battery energy that destroys (BATTERY_BANKS §10)
		java.util.Map<DeviceId, Long> energy = new java.util.HashMap<>();
		for (DeviceId id : m.states().idsOfType(dev.nextech.mod.content.energy.EnergyDeviceTypes.BATTERY.id())) {
			energy.put(id, m.states().get(id, dev.nextech.mod.content.energy.BatteryBlockEntity.STATE).stored());
		}
		var gone = m.registry().purgeOrphans(r -> true);
		int purged = gone.size();
		long fe = gone.stream().mapToLong(r -> energy.getOrDefault(r.id(), 0L)).sum();
		if (fe > 0) {
			dev.nextech.mod.NexTechLog.ENERGY.warn("Operator {} purged orphaned devices: {} FE of battery energy destroyed", ctx.getSource().getTextName(), fe);
		}
		ctx.getSource().sendSuccess(() -> Component.literal("Purged " + purged + " orphaned device record(s)"
				+ (fe > 0 ? "; " + fe + " FE of battery energy destroyed" : "")), true);
		return purged;
	}

	private static int quarantine(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		DeviceManager m = manager();
		send(ctx, "Quarantined entries: registry " + m.registryData().quarantineSize() + ", device state " + m.states().quarantineSize()
				+ " (kept in the data files; see docs/DATA_SYSTEM.md)");
		return m.registryData().quarantineSize() + m.states().quarantineSize();
	}
}
