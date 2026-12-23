package dev.nextech.mod.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.core.device.DeviceRecord;
import dev.nextech.core.device.OwnershipState;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.OwnershipService;
import dev.nextech.mod.device.state.OwnershipStore;
import dev.nextech.mod.platform.Ids;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * {@code /nextech device ownership …} (docs/BATTERY_BANKS.md §8.6): list, inspect and resolve
 * ownership. Records only: nothing loads or force-loads a chunk. Level 2 (the {@code /nextech} root).
 * Confirmation is the literal last word {@code confirm} (Brigadier has no {@code --flags}).
 */
final class OwnershipCommands {
	static final int PAGE = 20;
	static final int AREA_LIMIT = 256;
	private static final UUID CONSOLE = new UUID(0, 0);
	private static final SimpleCommandExceptionType NOT_RUNNING =
			new SimpleCommandExceptionType(Component.literal("The NexTech device manager is not running"));

	private OwnershipCommands() {
	}

	static LiteralArgumentBuilder<CommandSourceStack> node() {
		return Commands.literal("ownership")
				.then(Commands.literal("list")
						.executes(ctx -> list(ctx, "unknown", 1))
						.then(Commands.argument("filter", StringArgumentType.word())
								.suggests((c, b) -> {
									b.suggest("unknown");
									b.suggest("conflicts");
									b.suggest("quarantined");
									return b.buildFuture();
								})
								.executes(ctx -> list(ctx, StringArgumentType.getString(ctx, "filter"), 1))
								.then(Commands.argument("page", IntegerArgumentType.integer(1))
										.executes(ctx -> list(ctx, StringArgumentType.getString(ctx, "filter"), IntegerArgumentType.getInteger(ctx, "page"))))))
				.then(Commands.literal("show")
						.then(Commands.argument("device", StringArgumentType.word()).executes(OwnershipCommands::show)))
				.then(Commands.literal("resolve")
						.then(Commands.argument("device", StringArgumentType.word())
								.then(Commands.literal("owner").then(Commands.argument("player", StringArgumentType.word())
										.executes(ctx -> resolve(ctx, true, false))
										.then(Commands.literal("confirm").executes(ctx -> resolve(ctx, true, true)))))
								.then(Commands.literal("unowned")
										.executes(ctx -> resolve(ctx, false, false))
										.then(Commands.literal("confirm").executes(ctx -> resolve(ctx, false, true))))))
				.then(Commands.literal("resolve-area")
						.then(Commands.argument("from", BlockPosArgument.blockPos()).then(Commands.argument("to", BlockPosArgument.blockPos())
								.then(Commands.literal("owner").then(Commands.argument("player", StringArgumentType.word())
										.executes(ctx -> area(ctx, true, false))
										.then(Commands.literal("confirm").executes(ctx -> area(ctx, true, true)))))
								.then(Commands.literal("unowned")
										.executes(ctx -> area(ctx, false, false))
										.then(Commands.literal("confirm").executes(ctx -> area(ctx, false, true)))))));
	}

	private static DeviceManager manager() throws CommandSyntaxException {
		return NexTechRuntime.devices().orElseThrow(NOT_RUNNING::create);
	}

	private static void send(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendSuccess(() -> Component.literal(text), false);
	}

	private static int fail(CommandContext<CommandSourceStack> ctx, String text) {
		ctx.getSource().sendFailure(Component.literal(text));
		return 0;
	}

	private static UUID operator(CommandSourceStack source) {
		ServerPlayer player = source.getPlayer();
		return player == null ? CONSOLE : player.getUUID();
	}

	private static Optional<DeviceId> device(CommandContext<CommandSourceStack> ctx) {
		try {
			return Optional.of(DeviceId.parse(StringArgumentType.getString(ctx, "device")));
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

	/**
	 * Resolves a player to a UUID: a UUID as written, an online player's name, or a name known to
	 * the server's existing name-to-id cache (as vanilla commands do; on a cache miss that cache may
	 * ask the profile service).
	 */
	static Optional<UUID> player(MinecraftServer server, String text) {
		try {
			return Optional.of(UUID.fromString(text));
		} catch (IllegalArgumentException ignored) {
			// a name
		}
		ServerPlayer online = server.getPlayerList().getPlayerByName(text);
		if (online != null) {
			return Optional.of(online.getUUID());
		}
		return server.services().nameToIdCache().get(text).map(NameAndId::id);
	}

	// ------------------------------------------------------------------ list

	private static int list(CommandContext<CommandSourceStack> ctx, String filter, int page) throws CommandSyntaxException {
		DeviceManager m = manager();
		OwnershipService service = m.ownership();
		OwnershipStore store = service.store();
		List<String> lines = new ArrayList<>();
		switch (filter) {
			case "unknown" -> {
				for (DeviceRecord r : m.registry().snapshot()) {
					if (r.ownership() == OwnershipState.OWNERSHIP_UNKNOWN) {
						lines.add(r.id() + " " + r.typeId() + " at " + r.location() + " [" + service.evidenceStatus(r.id())
								+ (service.unknownPending(r.id()) ? "; unknown not yet confirmed on disk" : "") + "]");
					}
				}
			}
			case "conflicts" -> {
				Set<DeviceId> ids = new LinkedHashSet<>();
				for (DeviceId id : store.conflictDevices()) {
					if (!store.openConflicts(id).isEmpty()) {
						ids.add(id);
					}
				}
				for (DeviceRecord r : m.registry().snapshot()) {
					if (service.hasFallbackEvidence(r.id())) {
						ids.add(r.id());
					}
				}
				ids.addAll(service.notRetained());
				ids.addAll(store.quarantinedConflictDevices());
				for (DeviceId id : ids) {
					int open = store.openConflicts(id).size();
					String what = store.quarantinedConflictDevices().contains(id) ? "conflict entry quarantined"
							: service.notRetained().contains(id) ? "evidence not recorded; ownership unknown, re-checked after a restart"
							: service.hasFallbackEvidence(id) ? "conflict not recorded; evidence retained in the records"
							: open + " open conflict(s), conflict recorded";
					lines.add(id + " " + what + (open > OwnershipStore.OPEN_WARNING ? " (WARN: many open)" : ""));
				}
			}
			case "quarantined" -> store.quarantinedConflictDevices().forEach(id -> lines.add(id + " conflict entry quarantined"));
			default -> {
				return fail(ctx, "Filter must be unknown, conflicts or quarantined");
			}
		}
		int pages = Math.max(1, (lines.size() + PAGE - 1) / PAGE);
		int p = Math.min(page, pages);
		send(ctx, "Ownership " + filter + ": " + lines.size() + " (page " + p + "/" + pages + ")");
		lines.stream().skip((long) (p - 1) * PAGE).limit(PAGE).forEach(l -> send(ctx, "  " + l));
		return lines.size();
	}

	// ------------------------------------------------------------------ show

	private static int show(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		DeviceManager m = manager();
		Optional<DeviceId> id = device(ctx);
		if (id.isEmpty()) {
			return fail(ctx, "Not a device id");
		}
		OwnershipService service = m.ownership();
		OwnershipStore store = service.store();
		Optional<DeviceRecord> rec = m.registry().get(id.get());
		send(ctx, "Device " + id.get() + ": " + rec.map(r -> r.ownership() + r.owner().map(o -> " " + o).orElse("") + " at " + r.location()
				+ " (" + r.status() + ")").orElse("no registry record"));
		CompoundTag extra = m.registryData().extra(id.get());
		if (!extra.isEmpty()) {
			send(ctx, "  registry fallback fields: " + extra);
		}
		store.snapshot(id.get()).ifPresentOrElse(s -> send(ctx, "  snapshot (" + (store.confirmedOnDisk(store.snapshotKey(id.get()))
				? "confirmed on disk" : "pending in memory") + "): " + s.encode()), () -> send(ctx, store.snapshotMalformed(id.get())
				? "  snapshot: malformed, quarantined" : "  snapshot: none"));
		send(ctx, "  evidence: " + service.evidenceStatus(id.get()) + (service.unknownPending(id.get()) ? "; unknown not yet confirmed on disk" : ""));
		if (store.quarantinedConflictDevices().contains(id.get())) {
			send(ctx, "  conflict record quarantined (see /nextech data quarantine); ownership unchanged by it");
		}
		for (OwnershipStore.Entry e : store.conflicts(id.get())) {
			send(ctx, "  #" + e.seq() + " " + (e.open() ? "OPEN" : "RESOLVED") + " " + e.reason() + " seen " + e.seen() + "x, "
					+ (store.confirmedOnDisk(OwnershipStore.entryKey(id.get(), e.seq())) ? "confirmed on disk" : "pending in memory")
					+ ": " + e.detail());
			if (e.fEvidence() != null) {
				send(ctx, "     snapshot evidence: " + e.fEvidence());
			}
			if (e.rEvidence() != null) {
				send(ctx, "     registry evidence: " + e.rEvidence());
			}
			if (e.claim() != null) {
				send(ctx, "     claim evidence: " + e.claim());
			}
			if (e.resolution() != null) {
				send(ctx, "     resolution: " + e.resolution());
			}
		}
		m.liveHost(id.get()).flatMap(DeviceHostBlockEntity::placementClaim)
				.ifPresent(c -> send(ctx, "  host placement claim: " + DeviceHostBlockEntity.encodeClaim(c)));
		service.inspected(id.get(), operator(ctx.getSource()));
		return 1;
	}

	// ------------------------------------------------------------------ resolve

	private static int resolve(CommandContext<CommandSourceStack> ctx, boolean owned, boolean confirm) throws CommandSyntaxException {
		DeviceManager m = manager();
		Optional<DeviceId> id = device(ctx);
		if (id.isEmpty()) {
			return fail(ctx, "Not a device id");
		}
		UUID owner = null;
		if (owned) {
			Optional<UUID> p = player(ctx.getSource().getServer(), StringArgumentType.getString(ctx, "player"));
			if (p.isEmpty()) {
				return fail(ctx, "Unknown player (give a UUID or a known name)");
			}
			owner = p.get();
		}
		if (!confirm) {
			send(ctx, "Would resolve " + id.get() + " to " + (owned ? "KNOWN_OWNER " + owner : "KNOWN_UNOWNED") + "; repeat with 'confirm'");
			return 0;
		}
		String refused = m.ownership().resolve(id.get(), operator(ctx.getSource()), ctx.getSource().getTextName(),
				owned ? OwnershipState.KNOWN_OWNER : OwnershipState.KNOWN_UNOWNED, owner, m.liveHost(id.get()).orElse(null));
		if (refused != null) {
			return fail(ctx, "Refused: " + refused);
		}
		UUID shown = owner;
		ctx.getSource().sendSuccess(() -> Component.literal("Ownership of " + id.get() + " resolved to "
				+ (shown != null ? "KNOWN_OWNER " + shown : "KNOWN_UNOWNED")), true);
		return 1;
	}

	private static int area(CommandContext<CommandSourceStack> ctx, boolean owned, boolean confirm) throws CommandSyntaxException {
		DeviceManager m = manager();
		BlockPos a = BlockPosArgument.getBlockPos(ctx, "from");
		BlockPos b = BlockPosArgument.getBlockPos(ctx, "to");
		UUID owner = null;
		if (owned) {
			Optional<UUID> p = player(ctx.getSource().getServer(), StringArgumentType.getString(ctx, "player"));
			if (p.isEmpty()) {
				return fail(ctx, "Unknown player (give a UUID or a known name)");
			}
			owner = p.get();
		}
		DeviceLocation min = Ids.location(ctx.getSource().getLevel().dimension(), BlockPos.min(a, b));
		DeviceLocation max = Ids.location(ctx.getSource().getLevel().dimension(), BlockPos.max(a, b));
		OwnershipService service = m.ownership();
		List<DeviceRecord> candidates = new ArrayList<>();
		List<DeviceId> skipped = new ArrayList<>();
		for (DeviceRecord r : m.registry().snapshot()) {
			DeviceLocation l = r.location();
			if (r.ownership() != OwnershipState.OWNERSHIP_UNKNOWN || !l.dimension().equals(min.dimension())
					|| l.x() < min.x() || l.y() < min.y() || l.z() < min.z() || l.x() > max.x() || l.y() > max.y() || l.z() > max.z()) {
				continue;
			}
			if (!service.store().openConflicts(r.id()).isEmpty() || service.hasFallbackEvidence(r.id()) || service.notRetained().contains(r.id())) {
				skipped.add(r.id());
			} else if (candidates.size() < AREA_LIMIT) {
				candidates.add(r);
			}
		}
		send(ctx, (confirm ? "Resolving " : "Would resolve ") + candidates.size() + " device(s) (limit " + AREA_LIMIT + "); "
				+ skipped.size() + " with conflicts skipped (resolve them one by one after show)");
		if (!confirm) {
			candidates.stream().limit(PAGE).forEach(r -> send(ctx, "  " + r.id() + " at " + r.location()));
			skipped.stream().limit(PAGE).forEach(id -> send(ctx, "  skipped " + id));
			return 0;
		}
		int done = 0;
		for (DeviceRecord r : candidates) {
			String refused = service.resolve(r.id(), operator(ctx.getSource()), ctx.getSource().getTextName(),
					owned ? OwnershipState.KNOWN_OWNER : OwnershipState.KNOWN_UNOWNED, owner, m.liveHost(r.id()).orElse(null));
			if (refused == null) {
				done++;
			} else {
				send(ctx, "  " + r.id() + ": " + refused);
			}
		}
		int count = done;
		ctx.getSource().sendSuccess(() -> Component.literal("Resolved " + count + " device(s)"), true);
		return done;
	}
}
