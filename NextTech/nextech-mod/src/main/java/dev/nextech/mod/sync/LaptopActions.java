package dev.nextech.mod.sync;

import dev.nextech.mod.content.network.LaptopBlockEntity;
import dev.nextech.mod.content.network.LaptopState;
import dev.nextech.mod.content.network.TerminalState;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import dev.nextech.mod.NexTechLog;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.laptop.AppSession;
import dev.nextech.mod.laptop.AppSessions;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import dev.nextech.mod.laptop.AppView;
import dev.nextech.mod.laptop.LaptopApp;
import dev.nextech.mod.laptop.LaptopApps;
import java.util.UUID;

/**
 * Server side of the laptop screen: checks and applies {@link LaptopActionPayload}s, then answers
 * with a fresh {@link LaptopScreenPayload}. A request is ignored unless the player is alive, in
 * the laptop's dimension, within {@link #REACH} blocks of it, and its chunk is loaded (nothing is
 * ever loaded for it). Everything but a refresh needs the laptop to be on; renaming needs its
 * owner or an operator. Each player may act every {@link #ACTION_TICKS} ticks and refresh every
 * {@link #REFRESH_TICKS} ticks. On top of that every request, of any kind, costs one from the
 * player's budget: {@link #BURST} at most, {@link #PER_TICK} more each tick. A normal screen never gets
 * near it; what a flooding client sends beyond it is dropped unread.
 */
public final class LaptopActions {
	/** How far a player may be from the laptop, blocks. */
	public static final double REACH = 8;
	/** Least ticks between two actions of one player. */
	public static final int ACTION_TICKS = 5;
	/** Least ticks between two refreshes of one player. */
	public static final int REFRESH_TICKS = 5;
	/** Most requests of one player handled at once. */
	public static final int BURST = 100;
	/** Requests a player's budget regains per tick. */
	public static final int PER_TICK = 5;
	private static final int WARN_TICKS = 1200;

	/** What is left of a player's request budget. */
	private static final class Budget {
		private long left = BURST;
		private long tick;
		private long warned = Long.MIN_VALUE / 2;
	}

	private static final Map<UUID, Budget> BUDGETS = new HashMap<>();

	/** Each player's last tick of: a refresh, an action, a window opened or focused, an answer to a read mark or view. */
	private static final Map<UUID, long[]> LAST = new HashMap<>();
	/** Each player's running app windows (on one laptop at a time: a player uses one laptop screen). */
	private static final Map<UUID, AppSessions> SESSIONS = new HashMap<>();
	/** The conversation each player's Messages window shows (its messages are sent with every snapshot). */
	private static final Map<UUID, dev.nextech.core.messaging.ConversationId> CHATS = new HashMap<>();
	/** The file each player's Files window has open (M10; its content is sent only for the laptop that has it). */
	private static final Map<UUID, UUID> FILES = new HashMap<>();
	/** How often abandoned sessions are swept, ticks. */
	public static final int SWEEP_TICKS = 20;

	private LaptopActions() {
	}

	private static long[] never() {
		long[] last = new long[4];
		java.util.Arrays.fill(last, Long.MIN_VALUE / 2);
		return last;
	}

	/** Registers the receiver. */
	public static void register() {
		ServerPlayNetworking.registerGlobalReceiver(LaptopActionPayload.TYPE, (payload, context) -> handle(context.player(), payload));
		ServerPlayNetworking.registerGlobalReceiver(LaptopAppActionPayload.TYPE, (payload, context) -> handleApp(context.player(), payload));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			LAST.remove(handler.getPlayer().getUUID());
			BUDGETS.remove(handler.getPlayer().getUUID());
			SESSIONS.remove(handler.getPlayer().getUUID());
			CHATS.remove(handler.getPlayer().getUUID());
			FILES.remove(handler.getPlayer().getUUID());
		});
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			SESSIONS.clear(); // an integrated server can start again in the same JVM
			LAST.clear();
			BUDGETS.clear();
			CHATS.clear();
			FILES.clear();
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (server.getTickCount() % SWEEP_TICKS == 0) {
				sweep(server);
			}
		});
	}

	/**
	 * Drops sessions nobody can be using any more: the player left or died, walked out of reach or
	 * changed dimension, or the laptop switched off, was removed or unloaded. Runs every
	 * {@link #SWEEP_TICKS} ticks, so a screen that closed without saying so (a crash, a lost
	 * packet) cannot keep a session, or the laptop it points to, alive.
	 *
	 * @param server the server
	 * @return how many players' sessions were dropped
	 */
	public static int sweep(MinecraftServer server) {
		int before = SESSIONS.size();
		SESSIONS.entrySet().removeIf(e -> {
			AppSessions s = e.getValue();
			ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
			return player == null || player != s.player() || !valid(player, s.laptop());
		});
		return before - SESSIONS.size();
	}

	/** Takes one request from the player's budget. The server's own tick counts, so a frozen world does not lock anyone out. */
	private static boolean affordable(ServerPlayer player) {
		long tick = player.level().getServer().getTickCount();
		Budget b = BUDGETS.computeIfAbsent(player.getUUID(), u -> new Budget());
		b.left = Math.min(BURST, b.left + (tick - b.tick) * PER_TICK);
		b.tick = tick;
		if (b.left > 0) {
			b.left--;
			return true;
		}
		if (tick - b.warned >= WARN_TICKS) {
			b.warned = tick;
			NexTechLog.MAIN.warn("{} sends laptop requests far faster than a screen does; the excess is ignored", player.getName().getString());
		}
		return false;
	}

	private static boolean valid(ServerPlayer player, LaptopBlockEntity laptop) {
		return player.isAlive() && !laptop.isRemoved() && laptop.isOn() && laptop.getLevel() == player.level()
				&& player.distanceToSqr(Vec3.atCenterOf(laptop.getBlockPos())) <= (REACH + 2) * (REACH + 2);
	}

	/**
	 * A built-in laptop request (also called by tests as the network receiver does).
	 *
	 * @param player  the sender
	 * @param payload the request
	 */
	public static void handle(ServerPlayer player, LaptopActionPayload payload) {
		if (!affordable(player)) {
			return;
		}
		LaptopBlockEntity laptop = reachable(player, payload.pos());
		if (laptop == null) {
			return;
		}
		if (payload.action() == LaptopActionPayload.Action.FOLD) {
			if (payload.pos().equals(LaptopActionPayload.HELD)) {
				dev.nextech.mod.content.network.HeldLaptops.end(player);
			}
			return;
		}
		if (payload.action() == LaptopActionPayload.Action.DESK) {
			laptop.setDesk(payload.text()); // only what the lid shows; checked there, sent on at most once a tick
			return;
		}
		long now = player.level().getGameTime();
		long[] last = LAST.computeIfAbsent(player.getUUID(), u -> never());
		if (payload.action() == LaptopActionPayload.Action.REFRESH || payload.action() == LaptopActionPayload.Action.OPEN_CHAT) {
			select(player, laptop, payload.text(), payload.action() == LaptopActionPayload.Action.OPEN_CHAT);
		}
		if (payload.action() == LaptopActionPayload.Action.FILE_OPEN) {
			Optional<UUID> file = uuid(payload.text());
			if (file.isPresent()) {
				FILES.put(player.getUUID(), file.get());
			} else {
				FILES.remove(player.getUUID());
			}
		}
		if (note(player, laptop, payload) || payload.action() == LaptopActionPayload.Action.OPEN_CHAT
				|| payload.action() == LaptopActionPayload.Action.FILE_OPEN) {
			// Only this player's own view or this laptop's read marks changed: always applied; the answer is rate limited,
			// apart from actions: the screen sends these by itself (an alert for the app in front), and must not cost a click.
			if (now - last[3] >= ACTION_TICKS) {
				last[3] = now;
				ServerPlayNetworking.send(player, snapshot(player, laptop));
			}
			return;
		}
		boolean refresh = payload.action() == LaptopActionPayload.Action.REFRESH;
		int slot = refresh ? 0 : 1;
		if (now - last[slot] < (refresh ? REFRESH_TICKS : ACTION_TICKS)) {
			return;
		}
		last[slot] = now;
		if (!refresh && laptop.isOn()) {
			apply(player, laptop, payload);
		}
		ServerPlayNetworking.send(player, snapshot(player, laptop));
		if (refresh) {
			sendApp(player, laptop);
		}
	}

	/**
	 * An app request: same checks as any laptop action (alive, near, loaded), then the laptop must
	 * be on; the app gets the request and checks the rest itself. Window lifecycle requests
	 * ({@code open}, {@code focus}, {@code blur}, {@code close}, {@code close_all}) only change this
	 * player's own session bookkeeping, so they always apply; the view sent in answer, and every
	 * button action, are rate limited.
	 *
	 * @param player  the sender (the only player whose sessions this touches)
	 * @param payload the request
	 */
	public static void handleApp(ServerPlayer player, LaptopAppActionPayload payload) {
		if (!affordable(player)) {
			return;
		}
		LaptopBlockEntity laptop = reachable(player, payload.pos());
		if (laptop == null) {
			return;
		}
		UUID id = player.getUUID();
		String action = payload.action();
		AppSessions sessions = SESSIONS.get(id);
		if (sessions != null && (sessions.laptop() != laptop || sessions.player() != player)) {
			SESSIONS.remove(id); // another laptop (or a stale player object): its windows are gone
			sessions = null;
		}
		switch (action) {
			case LaptopAppActionPayload.CLOSE_ALL -> {
				SESSIONS.remove(id);
				return;
			}
			case LaptopAppActionPayload.CLOSE -> {
				if (sessions != null) {
					sessions.close(payload.app());
					if (sessions.isEmpty()) {
						SESSIONS.remove(id);
					}
				}
				return;
			}
			case LaptopAppActionPayload.BLUR -> {
				if (sessions != null) {
					sessions.blur();
				}
				return;
			}
			default -> {
			}
		}
		if (!laptop.isOn()) {
			SESSIONS.remove(id);
			return;
		}
		Optional<LaptopApp> app = LaptopApps.find(payload.app());
		if (app.isEmpty()) {
			return;
		}
		long now = player.level().getGameTime();
		long[] last = LAST.computeIfAbsent(id, u -> never());
		boolean lifecycle = action.equals(LaptopAppActionPayload.OPEN) || action.equals(LaptopAppActionPayload.FOCUS);
		int slot = lifecycle ? 2 : 1;
		boolean limited = now - last[slot] < ACTION_TICKS;
		if (limited && !lifecycle) {
			return;
		}
		if (sessions == null) {
			sessions = new AppSessions(player, laptop);
			SESSIONS.put(id, sessions);
		}
		AppSession session = action.equals(LaptopAppActionPayload.OPEN) ? sessions.open(app.get().id()) : sessions.focus(app.get().id());
		if (limited) {
			return; // the next refresh sends the view
		}
		last[slot] = now;
		if (!lifecycle) {
			try {
				app.get().act(session, action, payload.fields());
			} catch (RuntimeException e) {
				NexTechLog.MAIN.error("Laptop app {} failed on action {}", app.get().id(), action, e);
				session.feedback("That did not work (the server logged the error)", false);
			}
		}
		sendApp(player, laptop);
	}

	/** Sends the player's focused app window's view, if they have one on this laptop and it is on. */
	private static void sendApp(ServerPlayer player, LaptopBlockEntity laptop) {
		AppSessions sessions = SESSIONS.get(player.getUUID());
		if (sessions == null || sessions.laptop() != laptop) {
			return;
		}
		if (!laptop.isOn() || laptop.isRemoved()) {
			SESSIONS.remove(player.getUUID());
			return;
		}
		Optional<AppSession> session = sessions.active();
		if (session.isEmpty()) {
			return;
		}
		Optional<LaptopApp> app = LaptopApps.find(session.get().app());
		if (app.isEmpty()) {
			sessions.close(session.get().app());
			return;
		}
		AppView view;
		try {
			LaptopApp shown = app.get();
			AppSession open = session.get();
			view = NexTechRuntime.energy().map(e -> e.reading(() -> shown.view(open))).orElseGet(() -> shown.view(open));
		} catch (RuntimeException e) {
			NexTechLog.MAIN.error("Laptop app {} failed to build its view", app.get().id(), e);
			view = AppView.builder(app.get().title()).feedback("This app failed (the server logged the error)", false).build();
		}
		ServerPlayNetworking.send(player, new LaptopAppPayload(laptop.address(), session.get().app(), view));
	}

	/**
	 * The player's focused app window's session (tests).
	 *
	 * @param player the player
	 * @return the session
	 */
	public static Optional<AppSession> session(ServerPlayer player) {
		return sessions(player).flatMap(AppSessions::active);
	}

	/**
	 * All of the player's app window sessions (tests).
	 *
	 * @param player the player
	 * @return their sessions, empty if none runs
	 */
	public static Optional<AppSessions> sessions(ServerPlayer player) {
		return Optional.ofNullable(SESSIONS.get(player.getUUID()));
	}

	/**
	 * Records which conversation the player's Messages window shows: a key this laptop has, a
	 * reachable laptop's or a saved contact's (a new conversation); anything else shows the list. Opening one marks it
	 * read on this laptop.
	 */
	private static void select(ServerPlayer player, LaptopBlockEntity laptop, String key, boolean open) {
		Optional<dev.nextech.core.messaging.ConversationId> id = dev.nextech.core.messaging.ConversationId.decode(key);
		if (id.isEmpty()) {
			CHATS.remove(player.getUUID());
			return;
		}
		CHATS.put(player.getUUID(), id.get());
		if (open && laptop.isOn()) {
			laptop.markRead(id.get());
		}
	}

	/**
	 * Opens a laptop's screen for a player, with the conversation and file they last looked at.
	 *
	 * @param player the player
	 * @param laptop the laptop
	 */
	public static void open(ServerPlayer player, LaptopBlockEntity laptop) {
		ServerPlayNetworking.send(player, laptop.snapshot(player, true, Optional.ofNullable(CHATS.get(player.getUUID())),
				Optional.ofNullable(FILES.get(player.getUUID()))));
	}

	/** @return the snapshot for this player, with the conversation their Messages window shows */
	private static LaptopScreenPayload snapshot(ServerPlayer player, LaptopBlockEntity laptop) {
		return laptop.snapshot(player, false, Optional.ofNullable(CHATS.get(player.getUUID())), Optional.ofNullable(FILES.get(player.getUUID())));
	}

	private static Optional<UUID> uuid(String text) {
		try {
			UUID u = UUID.fromString(text.trim());
			return u.toString().equals(text.trim()) ? Optional.of(u) : Optional.empty();
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

	/** @return the file id before the first line break, and the rest (empty if malformed) */
	private static Optional<java.util.Map.Entry<UUID, String>> idAndRest(String text) {
		int split = text.indexOf('\n');
		return split < 0 ? Optional.empty() : uuid(text.substring(0, split)).map(id -> java.util.Map.entry(id, text.substring(split + 1)));
	}

	/**
	 * The conversation a player's Messages window shows (tests).
	 *
	 * @param player the player
	 * @return its id
	 */
	public static Optional<dev.nextech.core.messaging.ConversationId> chat(ServerPlayer player) {
		return Optional.ofNullable(CHATS.get(player.getUUID()));
	}

	/**
	 * Applies a notification request to the sender's own view of the laptop's notifications.
	 *
	 * @return whether the request was one
	 */
	static boolean note(ServerPlayer player, LaptopBlockEntity laptop, LaptopActionPayload payload) {
		var log = laptop.notifications();
		UUID id = player.getUUID();
		switch (payload.action()) {
			case NOTE_READ -> {
				if (payload.number() < 0) {
					log.markAllRead(id, payload.text().isEmpty() ? null : payload.text());
				} else {
					log.markRead(id, payload.number());
				}
			}
			case NOTE_DISMISS -> log.dismiss(id, payload.number());
			case NOTE_CLEAR -> log.clear(id);
			default -> {
				return false;
			}
		}
		return true;
	}

	private static void apply(ServerPlayer player, LaptopBlockEntity laptop, LaptopActionPayload payload) {
		switch (payload.action()) {
			case PING -> laptop.ping(payload.target());
			case MESSAGE -> {
				String text = LaptopBlockEntity.clean(payload.text(), LaptopState.MAX_TEXT);
				if (payload.target().isPresent() && !text.isEmpty()) {
					laptop.message(payload.target().get(), text);
				}
			}
			case SIGNAL -> {
				if (payload.number() >= 0 && payload.number() < TerminalState.CHANNELS) {
					laptop.signal(payload.number());
				}
			}
			case RENAME -> {
				if (laptop.mayConfigure(player)) {
					laptop.rename(payload.text());
				}
			}
			case CLEAR_INBOX -> laptop.clearInbox();
			case RETRY -> dev.nextech.core.messaging.ConversationId.decode(payload.text()).ifPresent(id -> {
				if (id.kind() == dev.nextech.core.messaging.ConversationId.Kind.GROUP) {
					payload.target().ifPresent(recipient -> laptop.retryRecipient(id, payload.number(), recipient));
				} else {
					laptop.retry(id, payload.number());
				}
			});
			case GROUP_CREATE -> {
				String[] parts = payload.text().split("\n", 2);
				java.util.List<UUID> members = new java.util.ArrayList<>();
				boolean ok = parts.length == 2;
				if (ok) {
					for (String id : parts[1].trim().split(" +")) {
						if (members.size() >= dev.nextech.core.messaging.Group.MAX_MEMBERS) {
							ok = false;
							break;
						}
						try {
							members.add(UUID.fromString(id));
						} catch (IllegalArgumentException e) {
							ok = false;
							break;
						}
					}
				}
				if (ok) {
					laptop.createGroup(parts[0], members).ifPresent(chat -> CHATS.put(player.getUUID(), chat));
				}
			}
			case GROUP_MESSAGE, GROUP_RENAME -> {
				String[] parts = payload.text().split("\n", 2);
				Optional<dev.nextech.core.messaging.ConversationId> chat = dev.nextech.core.messaging.ConversationId.decode(parts[0])
						.filter(c -> c.kind() == dev.nextech.core.messaging.ConversationId.Kind.GROUP);
				if (chat.isPresent() && parts.length == 2) {
					if (payload.action() == LaptopActionPayload.Action.GROUP_MESSAGE) {
						String text = LaptopBlockEntity.clean(parts[1], LaptopState.MAX_TEXT);
						if (!text.isEmpty()) {
							laptop.groupMessage(chat.get(), text);
						}
					} else {
						laptop.changeGroup(chat.get(), null, null, parts[1]);
					}
				}
			}
			case GROUP_ADD, GROUP_REMOVE -> dev.nextech.core.messaging.ConversationId.decode(payload.text())
					.filter(c -> c.kind() == dev.nextech.core.messaging.ConversationId.Kind.GROUP)
					.ifPresent(chat -> payload.target().ifPresent(device -> laptop.changeGroup(chat,
							payload.action() == LaptopActionPayload.Action.GROUP_ADD ? device : null,
							payload.action() == LaptopActionPayload.Action.GROUP_REMOVE ? device : null, null)));
			case GROUP_LEAVE -> dev.nextech.core.messaging.ConversationId.decode(payload.text())
					.filter(c -> c.kind() == dev.nextech.core.messaging.ConversationId.Kind.GROUP).ifPresent(laptop::leaveGroup);
			case ADD_CONTACT -> payload.target().ifPresent(laptop::addContact);
			case RENAME_CONTACT -> payload.target().ifPresent(device -> laptop.renameContact(device, payload.text()));
			case REMOVE_CONTACT -> payload.target().ifPresent(laptop::removeContact);
			case DELETE_CHAT -> dev.nextech.core.messaging.ConversationId.decode(payload.text()).ifPresent(id -> {
				if (id.kind() == dev.nextech.core.messaging.ConversationId.Kind.GROUP
						&& laptop.state().store().get(id).map(c -> c.group() != null && !c.group().left()).orElse(false)) {
					return; // a group one is in is left, not deleted (the store refuses too)
				}
				if (laptop.deleteConversation(id) && id.equals(CHATS.get(player.getUUID()))) {
					CHATS.remove(player.getUUID());
				}
			});
			case FILE_NEW -> {
				int split = payload.text().indexOf('\n');
				String name = split < 0 ? payload.text() : payload.text().substring(0, split);
				laptop.createFile(name, split < 0 ? "" : payload.text().substring(split + 1)).ifPresent(id -> FILES.put(player.getUUID(), id));
			}
			case FILE_REPORT -> laptop.saveReport().ifPresent(id -> FILES.put(player.getUUID(), id));
			case FILE_SAVE -> idAndRest(payload.text()).ifPresent(e -> laptop.writeFile(e.getKey(), e.getValue()));
			case FILE_RENAME -> idAndRest(payload.text()).ifPresent(e -> laptop.renameFile(e.getKey(), e.getValue()));
			case FILE_DELETE -> uuid(payload.text()).ifPresent(id -> {
				if (laptop.deleteFile(id) && id.equals(FILES.get(player.getUUID()))) {
					FILES.remove(player.getUUID());
				}
			});
			case FILE_SEND -> idAndRest(payload.text()).ifPresent(e -> payload.target().ifPresent(to -> laptop.sendFile(e.getKey(), to, e.getValue())));
			case TRANSFER_CANCEL -> uuid(payload.text()).ifPresent(laptop::cancelTransfer);
			case TRANSFER_RETRY -> uuid(payload.text()).ifPresent(laptop::retryTransfer);
			case SHUT_DOWN -> laptop.switchOff("Shut down by " + player.getName().getString());
			case REFRESH, NOTE_READ, NOTE_DISMISS, NOTE_CLEAR, OPEN_CHAT, FILE_OPEN -> {
			}
		}
	}

	/**
	 * The laptop in a player's hand went to sleep: its pages end, and a screen still open shows it off.
	 *
	 * @param player the player
	 * @param laptop the laptop
	 */
	public static void ended(ServerPlayer player, LaptopBlockEntity laptop) {
		AppSessions sessions = SESSIONS.get(player.getUUID());
		if (sessions != null && sessions.laptop() == laptop) {
			SESSIONS.remove(player.getUUID());
		}
		if (!player.hasDisconnected()) {
			ServerPlayNetworking.send(player, snapshot(player, laptop));
		}
	}

	private static LaptopBlockEntity reachable(ServerPlayer player, BlockPos pos) {
		if (pos.equals(LaptopActionPayload.HELD)) {
			return dev.nextech.mod.content.network.HeldLaptops.heard(player);
		}
		if (!player.isAlive() || !(player.level() instanceof ServerLevel level) || !level.isLoaded(pos)
				|| player.distanceToSqr(Vec3.atCenterOf(pos)) > REACH * REACH) {
			return null;
		}
		return level.getBlockEntity(pos) instanceof LaptopBlockEntity laptop ? laptop : null;
	}
}
