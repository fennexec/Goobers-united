package dev.nextech.mod.content.network;

import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.energy.EnergyConsumer;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.DeliveryResult;
import dev.nextech.api.network.InterfaceInfo;
import dev.nextech.api.network.InterfaceKind;
import dev.nextech.api.network.InterfaceRef;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessageHandler;
import dev.nextech.api.network.MessagePayload;
import dev.nextech.api.network.MessageReceiver;
import dev.nextech.api.network.NetworkDeviceInfo;
import dev.nextech.api.network.NetworkEndpoint;
import dev.nextech.api.network.RouteInfo;
import dev.nextech.api.network.SendReceipt;
import dev.nextech.core.messaging.ChatMessage;
import dev.nextech.core.messaging.Conversation;
import dev.nextech.core.messaging.ConversationId;
import dev.nextech.core.messaging.ConversationStore;
import dev.nextech.core.network.NetworkEngine;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.network.NetworkBlocks;
import dev.nextech.mod.network.NetworkWorld;
import dev.nextech.mod.sync.LaptopScreenPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * A laptop: a network endpoint with a screen and an internal battery.
 *
 * <p><b>Power.</b> It is an energy consumer on all six faces. While on it uses {@link #DRAW} FE/t,
 * taken from cables first and from its battery for the rest; spare cable energy charges the
 * battery at up to {@link #CHARGE_RATE} FE/t, also while it is off. When the battery is empty and
 * the cables give too little, it switches itself off. The charge and the on/off switch live in the
 * device state ({@link LaptopState}); the charge is written back once a second while it changes,
 * and when the host unloads, so at most one second of charge is lost on a crash.
 *
 * <p><b>Network.</b> Like a terminal it joins by cable or, with no cable, through the nearest access
 * point. While on it answers pings, receives messages from other laptops (kept in its inbox) and
 * confirms them; it can ping terminals and laptops, message laptops and pulse terminals on a
 * redstone channel. A laptop that is off ignores the network.
 *
 * <p>Everything runs on the server. The screen is a view of {@link #snapshot}.
 */
public sealed class LaptopBlockEntity extends NetworkBlockEntity implements dev.nextech.mod.device.MovingPartHost permits HeldLaptop {
	private final dev.nextech.mod.device.Swing swing = new dev.nextech.mod.device.Swing();

	@Override
	public dev.nextech.mod.device.Swing swing() {
		return swing;
	}

	/** Battery capacity, FE (15 minutes of use). */
	public static final long CAPACITY = 120_000;
	/** Use while on, FE/t. */
	public static final long DRAW = 8;
	/** Most energy taken from cables to charge, FE/t. */
	public static final long CHARGE_RATE = 64;
	/**
	 * Laptop-to-laptop message; payload {@code v2\n<number>\n<hostname>\n<text>} (the pre-M9.1
	 * {@code <hostname>\n<text>} is still read). The hostname is display only: the sender is the
	 * device the network engine names as the message's source.
	 */
	public static final NamespacedId CHAT = NamespacedId.of("nextech", "chat");
	/** Receipt for a message, sent once it is stored; payload {@code v2\n<number>\n<hostname>} (old: the hostname only). */
	public static final NamespacedId CHAT_ACK = NamespacedId.of("nextech", "chat_ack");
	/** Channel of file transfers (M10): one whole file per message. */
	public static final NamespacedId FILE = NamespacedId.of("nextech", "file");
	/** Channel of the answers to file transfers (stored / refused). */
	public static final NamespacedId FILE_ACK = NamespacedId.of("nextech", "file_ack");
	/** Ticks a sent message waits for its receipt before it counts as failed. */
	public static final int RECEIPT_TICKS = 200;
	/** Failure reason when no receipt came back in time. */
	public static final String NO_RECEIPT = "no receipt (the laptop did not confirm it)";
	private static final String V2 = "v2";
	private static final String V3 = "v3";
	private static final String G1 = "g1";
	/** How often the outgoing queue is looked at, ticks. */
	public static final int DELIVERY_TICKS = 40;
	/** Most queued messages sent per laptop per cycle. */
	public static final int SENDS_PER_CYCLE = 4;
	/** First wait after a failed attempt, ticks (then doubled, up to {@link #MAX_BACKOFF}). */
	public static final int BACKOFF = 200;
	/** Longest wait between attempts to one laptop, ticks. */
	public static final int MAX_BACKOFF = 2400;
	/** Failure reason when the other laptop no longer exists. */
	public static final String GONE = "the laptop no longer exists";
	private static final String PING_TAG = "laptop|";
	private static final int LOG_LINES = 12;
	private static final int SAVE_INTERVAL = 20;

	private static final Map<NamespacedId, MessageHandler> HANDLERS = Map.of(
			TerminalBlockEntity.PING, message -> at(message).ifPresent(l -> l.onPing(message)),
			TerminalBlockEntity.PONG, message -> at(message).ifPresent(l -> l.onPong(message)),
			CHAT, message -> at(message).ifPresent(l -> l.onChat(message)),
			CHAT_ACK, message -> at(message).ifPresent(l -> l.onAck(message)),
			FILE, message -> at(message).filter(l -> l.on && l.level != null).ifPresent(l -> l.files.onFile(message)),
			FILE_ACK, message -> at(message).ifPresent(l -> l.files.onAnswer(message)),
			ServerBlockEntity.SERVICE_REPLY, message -> at(message).filter(l -> l.on).ifPresent(l -> l.services.onReply(message)));
	private static final MessageReceiver RECEIVER = () -> HANDLERS;

	private @Nullable NetworkEndpoint endpoint;
	private final Deque<String> log = new ArrayDeque<>();
	/** Notifications: in memory only, emptied when the laptop switches off (the inbox keeps the messages). */
	private final dev.nextech.mod.laptop.notify.NotificationLog notifications = new dev.nextech.mod.laptop.notify.NotificationLog();
	/** Loaded from the device state at binding; until then the laptop does nothing. */
	private boolean loaded;
	private boolean on;
	private long stored;
	private long savedStored = -1;
	private long received;
	private long receivedAt = Long.MIN_VALUE;
	private long gridIn;
	private int saveTimer;
	/** When each message being sent was last sent (memory only: a restart fails them on loading). */
	private final Map<ConversationStore.Pending, Long> attempts = new java.util.HashMap<>();
	private boolean sendingScanned;
	/** Per recipient: when its queued messages may be tried again, and how many attempts in a row failed (memory only). */
	private final Map<UUID, Long> nextTry = new java.util.HashMap<>();
	private final Map<UUID, Integer> strikes = new java.util.HashMap<>();
	private int deliveryTimer;
	/** Files and transfers (M10). */
	private final LaptopFiles files = new LaptopFiles(this);
	/** Service requests to servers (M11): memory only. */
	private final LaptopServices services = new LaptopServices(this);

	public LaptopBlockEntity(BlockPos pos, BlockState state) {
		super(NetworkContent.LAPTOP_BLOCK_ENTITY, pos, state);
	}

	@Override
	protected void buildCapabilities(CapabilityContainer.Builder builder) {
		super.buildCapabilities(builder);
		builder.add(NexTechCapabilities.MESSAGE_RECEIVER, RECEIVER);
		builder.add(NexTechCapabilities.NETWORK_SENDER, attached -> this.endpoint = attached);
		builder.add(NexTechCapabilities.ENERGY_CONSUMER, new EnergyConsumer() {
			@Override
			public long maxConsumption() {
				return DRAW + CHARGE_RATE;
			}

			@Override
			public long request() {
				if (!loaded) {
					return 0;
				}
				return (on ? DRAW : 0) + Math.min(CHARGE_RATE, CAPACITY - stored);
			}

			@Override
			public void onReceived(long amount, long requested) {
				received = amount;
				receivedAt = level != null ? level.getGameTime() : Long.MIN_VALUE;
			}
		});
	}

	@Override
	protected void onBound(DeviceId id, boolean idChanged) {
		LaptopState state = state();
		on = state.on();
		stored = Math.min(CAPACITY, state.stored());
		savedStored = stored;
		loaded = true;
		mirror();
	}

	private static Optional<LaptopBlockEntity> at(Message message) {
		return NexTechRuntime.devices().flatMap(d -> d.liveHost(message.destination()))
				.filter(LaptopBlockEntity.class::isInstance).map(LaptopBlockEntity.class::cast);
	}

	private Optional<NetworkEndpoint> endpoint() {
		return Optional.ofNullable(endpoint).filter(NetworkEndpoint::isValid);
	}

	// ------------------------------------------------------------------ state

	/** @return the persistent state (defaults before binding) */
	public LaptopState state() {
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		Optional<DeviceId> id = deviceId();
		if (devices.isEmpty() || id.isEmpty()) {
			return LaptopState.SPEC.defaults().get();
		}
		return devices.get().states().get(id.get(), LaptopState.SPEC);
	}

	/**
	 * Replaces the persistent state, keeping the live charge and switch.
	 *
	 * @param state the state
	 * @return whether it was stored
	 */
	public boolean setState(LaptopState state) {
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		Optional<DeviceId> id = deviceId();
		if (devices.isEmpty() || id.isEmpty() || devices.get().find(id.get()).isEmpty()) {
			return false;
		}
		LaptopState next = loaded ? state.withOn(on).withStored(stored) : state;
		devices.get().states().put(id.get(), LaptopState.SPEC, next);
		savedStored = next.stored();
		return true;
	}

	private void save() {
		if (loaded) {
			setState(state());
		}
	}

	/**
	 * Renames the laptop: the typed name is cleaned ({@link #clean}) to at most
	 * {@link LaptopState#MAX_HOSTNAME} characters and must not be empty. The one naming rule, used
	 * by the Status tab and the Device Manager; the caller checks who may rename.
	 *
	 * @param typed the typed name
	 * @return the stored name, or empty if it was not a valid name
	 */
	public Optional<String> rename(String typed) {
		String name = clean(typed, LaptopState.MAX_HOSTNAME);
		if (name.isEmpty() || !setState(state().withHostname(name))) {
			return Optional.empty();
		}
		return Optional.of(name);
	}

	/** @return the laptop's name: its hostname, or one made from its id */
	public String hostname() {
		return deviceId().map(id -> nameOf(id, state())).orElse("laptop");
	}

	/**
	 * A laptop's name from its stored state.
	 *
	 * @param id    the laptop
	 * @param state its state
	 * @return its hostname, or a name made from its id
	 */
	public static String nameOf(DeviceId id, LaptopState state) {
		return state.hostname().isEmpty() ? "laptop-" + id.uuid().toString().substring(0, 4) : state.hostname();
	}

	/** @return whether it is switched on */
	public boolean isOn() {
		return on;
	}

	/** @return battery charge, FE */
	public long stored() {
		return stored;
	}

	/** @return energy received from cables last tick, FE/t */
	public long gridIn() {
		return gridIn;
	}

	/** @return recent activity, oldest first (server side, not persisted) */
	public List<String> log() {
		return List.copyOf(log);
	}

	/**
	 * Sets the battery charge (tests and operator tools) and stores it.
	 *
	 * @param fe the charge, clamped to 0–{@link #CAPACITY}
	 */
	public void setCharge(long fe) {
		stored = Math.max(0, Math.min(CAPACITY, fe));
		save();
	}

	// ------------------------------------------------------------------ power

	/** Server tick: spends and stores the energy the grid delivered in the last POWER phase. */
	void serverTick(ServerLevel level) {
		if (!loaded || deviceId().isEmpty()) {
			return;
		}
		long in = level.getGameTime() - receivedAt <= 1 ? received : 0;
		gridIn = in;
		if (on) {
			long fromGrid = Math.min(in, DRAW);
			in -= fromGrid;
			long deficit = DRAW - fromGrid;
			if (deficit > stored) {
				stored = 0;
				switchOff("Battery empty: shutting down");
			} else {
				stored -= deficit;
			}
		}
		if (in > 0) {
			stored = Math.min(CAPACITY, stored + in);
		}
		if (++saveTimer >= SAVE_INTERVAL) {
			saveTimer = 0;
			expireSends(level.getGameTime());
			files.tick();
			if (stored != savedStored) {
				save();
			}
		}
		if (++deliveryTimer >= DELIVERY_TICKS) {
			deliveryTimer = 0;
			deliverQueued(level.getGameTime());
		}
	}

	/**
	 * Whether it has energy to run now (battery or cables). Not {@code hasPower()}: that is the
	 * network gate of {@link NetworkBlockEntity}, always true for a laptop, which needs no grid power to
	 * stay on the network.
	 *
	 * @return whether it can be switched on
	 */
	public boolean hasEnergy() {
		return stored >= DRAW || gridIn >= DRAW;
	}

	/**
	 * Switches the laptop on.
	 *
	 * @return whether it is on now
	 */
	public boolean switchOn() {
		if (on) {
			return true;
		}
		if (!loaded || !hasEnergy()) {
			return false;
		}
		on = true;
		log("Started");
		save();
		mirror();
		return true;
	}

	/**
	 * Switches the laptop off.
	 *
	 * @param reason shown in its log
	 */
	public void switchOff(String reason) {
		if (!on) {
			return;
		}
		on = false;
		changeDesk(""); // a shut-down laptop starts with an empty desktop
		files.switchedOff();
		services.switchedOff();
		notifications.reset();
		log(reason);
		save();
		mirror();
	}

	// ------------------------------------------------------------------ carrying (docs/COMPUTER_SYSTEM.md §2.13)

	/** NBT keys of the stowed device this block was placed as, and its ticket. */
	private static final String KEY_CARRIED = "nextech:carried_device";
	private static final String KEY_TICKET = "nextech:carried_ticket";
	/** The laptop and ticket of the item it was placed from; kept, so a registry that a crash took back can be told again. */
	private @Nullable UUID carriedDevice;
	private @Nullable UUID carriedTicket;
	/** The item's windows, until the registry has answered. */
	private String carriedDesk = "";
	private @Nullable UUID placer;
	/** The item of this removal: made once, so every drop of one removal is the same laptop. */
	private @Nullable CarriedLaptop carry;
	private long carryTick = Long.MIN_VALUE;
	private boolean itemMade;

	/** Placed from an item (before the first binding): a carried laptop asks for its identity. */
	void placedFrom(@Nullable CarriedLaptop item, @Nullable UUID by) {
		carriedDevice = item == null ? null : item.device();
		carriedTicket = item == null ? null : item.ticket();
		carriedDesk = item == null ? "" : item.desk();
		placer = by;
		desk = "";
		setChanged();
	}

	/**
	 * What the drop of this laptop carries, asked while it is being removed (before or after the block is gone).
	 *
	 * @return the component, or empty for a laptop nothing was ever stored on (a plain, stackable item)
	 */
	Optional<CarriedLaptop> carry() {
		if (level == null || level.isClientSide()) {
			return Optional.empty();
		}
		if (deviceId().isEmpty() && carriedDevice != null) {
			return Optional.of(new CarriedLaptop(carriedDevice, carriedTicket, "", 0, carriedDesk)); // broken in the tick it was placed
		}
		Optional<CarriedLaptop> made = prepareCarry();
		itemMade |= made.isPresent();
		return made;
	}

	private Optional<CarriedLaptop> prepareCarry() {
		Optional<DeviceId> id = deviceId();
		if (carry != null && (isRemoved() || carryTick == level.getGameTime())) {
			return Optional.of(carry);
		}
		if (id.isEmpty() || !loaded || !NexTechRuntime.devices().map(d -> d.states().has(id.get())).orElse(false)) {
			return Optional.empty();
		}
		itemMade = false;
		carryTick = level.getGameTime();
		carry = CarriedLaptop.of(id.get(), UUID.randomUUID(), state().withStored(stored), desk);
		return Optional.of(carry);
	}

	@Override
	protected @Nullable UUID stowOnRemoval() {
		return prepareCarry().map(CarriedLaptop::ticket).orElse(null);
	}

	@Override
	protected boolean stowItemMade() {
		return itemMade;
	}

	@Override
	protected @Nullable UUID stowTicket() {
		return carriedTicket;
	}

	@Override
	protected @Nullable DeviceId requestedDevice() {
		return deviceId().isEmpty() && carriedDevice != null ? new DeviceId(carriedDevice) : null;
	}

	@Override
	protected void requestAnswered(boolean restored) {
		if (restored) {
			// the item's text is not trusted: only windows of applications there are
			desk = knownWindows(carriedDesk);
		} else {
			dev.nextech.mod.NexTechLog.DEVICES.info("Laptop item for {} placed at {}: its ticket is void; a blank laptop was placed", carriedDevice, worldPosition);
			carriedDevice = null;
			carriedTicket = null;
			if (placer != null && level instanceof ServerLevel server && server.getServer().getPlayerList().getPlayer(placer) instanceof ServerPlayer player) {
				player.displayClientMessage(net.minecraft.network.chat.Component.literal("This was only a copy: the laptop itself is elsewhere. A blank laptop was placed"), false);
			}
		}
		carriedDesk = "";
	}

	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		if (level != null && !level.isClientSide() && loaded && prepareCarry().isPresent()) {
			sleep(); // not switchOff(): a new block state now would put the block back
			unplug();
		}
		super.preRemoveSideEffects(pos, state);
	}

	/** Off without a word: the windows are kept, the block is left alone. */
	final void sleep() {
		if (on) {
			on = false;
			files.switchedOff();
			services.switchedOff();
			notifications.reset();
		}
		save();
	}

	/** @return whether this laptop is a block in the world (not one in a player's hand) */
	protected boolean inWorld() {
		return true;
	}

	/** @return the position its screen's requests name: its own, or {@code LaptopActionPayload.HELD} */
	public BlockPos address() {
		return getBlockPos();
	}

	/** Takes the windows its item kept (untrusted). */
	final void setCarriedDesk(String layout) {
		desk = knownWindows(layout);
	}

	/** Its network cable stays behind. */
	private void unplug() {
		info().ifPresent(info -> info.interfaces().stream().filter(i -> i.kind() == dev.nextech.api.network.InterfaceKind.WIRED && !i.links().isEmpty())
				.forEach(i -> NexTechRuntime.network().ifPresent(n -> n.engine().disconnect(i.ref()))));
	}

	// ------------------------------------------------------------------ what the lid shows

	/** NBT and update-tag key of the open windows. */
	public static final String KEY_DESK = "nextech:desk";
	/** The windows last left on the desktop ({@code WindowManager.layout()}): application ids, never content. */
	private String desk = "";

	/** @return the windows on the desktop (both sides; "" for an empty desktop or a laptop that is off) */
	public String desk() {
		return desk;
	}

	/**
	 * Records the windows a player has open; every client near the laptop draws them on its lid.
	 *
	 * @param layout the layout from the client: unknown applications and malformed parts are dropped
	 */
	public void setDesk(String layout) {
		if (!on || level == null || level.isClientSide()) {
			return;
		}
		changeDesk(knownWindows(layout));
	}

	private static String knownWindows(String layout) {
		return dev.nextech.mod.laptop.desktop.WindowManager.format(dev.nextech.mod.laptop.desktop.WindowManager.parse(layout).stream()
				.filter(w -> w.app().startsWith("local:") || dev.nextech.mod.laptop.LaptopApps.find(w.app()).isPresent()).toList());
	}

	private void changeDesk(String next) {
		if (!next.equals(desk)) {
			desk = next;
			setChanged();
			syncToClients();
		}
	}

	@Override
	protected void loadAdditional(net.minecraft.world.level.storage.ValueInput input) {
		super.loadAdditional(input);
		desk = input.getStringOr(KEY_DESK, "");
		carriedDevice = input.read(KEY_CARRIED, net.minecraft.core.UUIDUtil.STRING_CODEC).orElse(null);
		carriedTicket = carriedDevice == null ? null : input.read(KEY_TICKET, net.minecraft.core.UUIDUtil.STRING_CODEC).orElse(null);
		if (carriedTicket == null) {
			carriedDevice = null;
		}
	}

	@Override
	protected void saveAdditional(net.minecraft.world.level.storage.ValueOutput output) {
		super.saveAdditional(output);
		if (!desk.isEmpty()) {
			output.putString(KEY_DESK, desk);
		}
		if (carriedDevice != null) {
			output.store(KEY_CARRIED, net.minecraft.core.UUIDUtil.STRING_CODEC, carriedDevice);
			output.store(KEY_TICKET, net.minecraft.core.UUIDUtil.STRING_CODEC, carriedTicket);
		}
	}

	@Override
	public net.minecraft.nbt.CompoundTag getUpdateTag(net.minecraft.core.HolderLookup.Provider registries) {
		net.minecraft.nbt.CompoundTag tag = super.getUpdateTag(registries);
		if (!desk.isEmpty()) {
			tag.putString(KEY_DESK, desk);
		}
		return tag;
	}

	private void mirror() {
		if (inWorld() && level instanceof ServerLevel server) {
			BlockState state = getBlockState();
			if (state.getBlock() instanceof LaptopBlock && state.getValue(LaptopBlock.ON) != on) {
				server.setBlock(getBlockPos(), state.setValue(LaptopBlock.ON, on), Block.UPDATE_CLIENTS);
			}
		}
	}

	@Override
	public void setRemoved() {
		if (level != null && !level.isClientSide() && loaded && stored != savedStored) {
			save(); // unloading: keep the charge (a removed device is skipped by setState)
		}
		super.setRemoved();
	}

	// ------------------------------------------------------------------ status

	@Override
	public void describe(BiConsumer<String, String> sink) {
		super.describe(sink);
		sink.accept("power", (on ? "on" : "off") + ", battery " + percent() + "%, cables " + gridIn + " FE/t");
	}

	private int percent() {
		return (int) (stored * 100 / CAPACITY);
	}

	// ------------------------------------------------------------------ files (M10)

	void logLine(String line) {
		log(line);
	}

	Optional<NetworkEndpoint> networkEndpoint() {
		return endpoint();
	}

	/** @return its service client (M11): requests to servers and their last outcomes */
	public LaptopServices services() {
		return services;
	}

	void note(String app, String title, String body, dev.nextech.mod.laptop.notify.Notification.Severity severity, long time, String target) {
		notifications.add(app, title, body, severity, time, target);
	}

	private final java.util.Map<String, Long> appNotes = new java.util.HashMap<>();

	/**
	 * A notification from another mod's app, at most one a second from each.
	 *
	 * @param app       the app's id, registered and notifying
	 * @param title     the title
	 * @param text      the text
	 * @param important whether it is important
	 * @return whether it was added: the laptop is on and it was not too soon
	 */
	public boolean appNote(String app, String title, String text, boolean important) {
		if (!on || level == null) {
			return false;
		}
		long now = level.getGameTime();
		Long last = appNotes.get(app);
		if (last != null && now >= last && now - last < 20) {
			return false;
		}
		appNotes.put(app, now);
		notifications.add(app, title, text, important ? dev.nextech.mod.laptop.notify.Notification.Severity.IMPORTANT
				: dev.nextech.mod.laptop.notify.Notification.Severity.NORMAL, now);
		chime();
		return true;
	}

	void chime() {
		if (level != null) {
			level.playSound(null, getBlockPos(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.6f, 1.4f);
		}
	}

	/**
	 * Creates a text file on this laptop.
	 *
	 * @param name its name (untrusted)
	 * @param text its text (untrusted)
	 * @return its id, if created
	 */
	public Optional<UUID> createFile(String name, String text) {
		return loaded ? files.create(name, text).map(dev.nextech.core.storage.StoredFile::id) : Optional.empty();
	}

	/**
	 * Saves a record file under exactly this name (M11.2: a server's status report). Nothing is
	 * overwritten: a taken name, a full disk or a bad record refuses it.
	 *
	 * @param name   the name
	 * @param fields the record
	 * @return the result
	 */
	public dev.nextech.core.storage.FileStore.Result saveRecord(String name, java.util.List<dev.nextech.core.storage.StoredFile.Field> fields) {
		if (!loaded) {
			return new dev.nextech.core.storage.FileStore.Result(Optional.empty(), "the laptop is not ready");
		}
		return files.createRecordNamed(name, fields);
	}

	/** Saves this laptop's report as a record file. @return its id, if saved */
	public Optional<UUID> saveReport() {
		return loaded ? files.createRecord("report", reportFields()).map(dev.nextech.core.storage.StoredFile::id) : Optional.empty();
	}

	/** Replaces a text file's text (untrusted id and text). @return whether it changed */
	public boolean writeFile(UUID file, String text) {
		return loaded && files.write(file, text);
	}

	/** Renames a file (untrusted id and name). @return whether it changed */
	public boolean renameFile(UUID file, String name) {
		return loaded && files.rename(file, name);
	}

	/** Deletes a file (untrusted id). @return whether it existed */
	public boolean deleteFile(UUID file) {
		return loaded && files.delete(file);
	}

	/**
	 * Sends a file to a laptop reachable now, or lets it wait for a contact's.
	 *
	 * @param file its id (untrusted)
	 * @param to   the destination device (untrusted: checked)
	 * @param name its name there (untrusted)
	 * @return the transfer id, if started
	 */
	public Optional<UUID> sendFile(UUID file, UUID to, String name) {
		return loaded && on ? files.send(file, to, name).map(dev.nextech.core.storage.Transfer::id) : Optional.empty();
	}

	/** Cancels a transfer being sent. @return whether it was cancelled */
	public boolean cancelTransfer(UUID transfer) {
		return loaded && files.cancel(transfer);
	}

	/** Retries a failed transfer (same id). @return whether it was sent again */
	public boolean retryTransfer(UUID transfer) {
		return loaded && on && files.retry(transfer);
	}

	/** The report a record file keeps: this laptop as it is now (no player information). */
	private List<dev.nextech.core.storage.StoredFile.Field> reportFields() {
		List<dev.nextech.core.storage.StoredFile.Field> out = new ArrayList<>();
		java.util.function.BiConsumer<String, String> add = (k, v) -> {
			String value = clean(v, dev.nextech.core.storage.StoredFile.MAX_VALUE);
			if (out.size() < dev.nextech.core.storage.StoredFile.MAX_FIELDS) {
				out.add(new dev.nextech.core.storage.StoredFile.Field(k, value));
			}
		};
		long t = level != null ? level.getGameTime() : 0;
		add.accept("laptop", hostname());
		add.accept("device", deviceId().map(d -> d.uuid().toString().substring(0, 6)).orElse("?"));
		add.accept("address", info().flatMap(NetworkDeviceInfo::address).map(Object::toString).orElse("none"));
		add.accept("battery", percent() + "%");
		add.accept("cables", gridIn + " FE/t");
		add.accept("day", String.valueOf(t / 24000 + 1));
		List<LaptopScreenPayload.Peer> peers = on ? peers() : List.of();
		add.accept("reachable", peers.size() + " devices");
		int i = 0;
		for (LaptopScreenPayload.Peer p : peers) {
			if (i++ >= 8) {
				break;
			}
			add.accept("peer " + i, p.name() + (p.address().isEmpty() ? "" : " " + p.address()));
		}
		add.accept("contacts", String.valueOf(state().contacts().size()));
		add.accept("conversations", String.valueOf(state().conversations().size()));
		add.accept("files", state().files().size() + " (" + state().fileStore().used() + " bytes)");
		return out;
	}

	private void log(String line) {
		if (level != null) {
			long t = level.getGameTime() / 20;
			line = String.format(Locale.ROOT, "[%02d:%02d] %s", (t / 60) % 60, t % 60, line);
		}
		log.addLast(line);
		while (log.size() > LOG_LINES) {
			log.removeFirst();
		}
	}

	/**
	 * Builds what the screen shows to a player.
	 *
	 * @param player the viewer
	 * @param open   whether the client should open the screen
	 * @return the snapshot
	 */
	public LaptopScreenPayload snapshot(ServerPlayer player, boolean open) {
		return snapshot(player, open, Optional.empty());
	}

	/**
	 * Builds what the screen shows to a player, with one conversation's messages.
	 *
	 * @param player the viewer
	 * @param open   whether the client should open the screen
	 * @param chat   the conversation the player's Messages window shows (only if this laptop has it,
	 *               or it is a reachable laptop's new conversation)
	 * @return the snapshot
	 */
	public LaptopScreenPayload snapshot(ServerPlayer player, boolean open, Optional<ConversationId> chat) {
		return snapshot(player, open, chat, Optional.empty());
	}

	/**
	 * Builds what the screen shows to a player, with one conversation's messages and one file's
	 * content (M10: only this laptop's own files, to a player using it).
	 *
	 * @param player the player
	 * @param open   whether the client should open the screen
	 * @param chat   the conversation the player's Messages window shows
	 * @param file   the file the player's Files window has open
	 * @return the snapshot
	 */
	public LaptopScreenPayload snapshot(ServerPlayer player, boolean open, Optional<ConversationId> chat, Optional<UUID> file) {
		Optional<NetworkDeviceInfo> info = info();
		String address = info.flatMap(NetworkDeviceInfo::address).map(Object::toString)
				.orElse(info.map(i -> i.state().name().toLowerCase(Locale.ROOT).replace('_', ' ') + " (needs a powered router)")
						.orElse("starting"));
		long now = level != null ? level.getGameTime() : 0;
		List<LaptopScreenPayload.Peer> peers = on ? peers() : List.of();
		ConversationStore chats = state().store();
		List<LaptopScreenPayload.Chat> summaries = new ArrayList<>();
		List<Conversation> all = chats.conversations();
		for (int i = all.size() - 1; i >= 0; i--) {
			Conversation c = all.get(i);
			Optional<ChatMessage> last = c.messages().isEmpty() ? Optional.empty() : Optional.of(c.messages().getLast());
			summaries.add(new LaptopScreenPayload.Chat(c.id().encode(), kind(c.id()), c.name(), tag(c.id()), c.unread(),
					last.map(ChatMessage::text).orElse(""), last.map(m -> Math.max(0, now - m.time())).orElse(0L), reachable(peers, c.id()),
					c.group() == null ? 0 : c.group().members().size(), c.group() != null && c.group().left()));
		}
		String openChat = "";
		List<LaptopScreenPayload.Line> lines = List.of();
		boolean contact = chat.flatMap(ConversationId::device).flatMap(d -> state().contactBook().get(d)).isPresent();
		if (chat.isPresent() && (chats.get(chat.get()).isPresent() || reachable(peers, chat.get()) || contact)) {
			openChat = chat.get().encode();
			lines = chats.get(chat.get()).map(c -> c.messages().stream().map(m -> new LaptopScreenPayload.Line(m.id(), m.outgoing(), m.text(),
					Math.max(0, now - m.time()), m.status().ordinal(), m.reason(), c.group() != null && !m.outgoing() ? memberName(m, peers) : m.author(),
					m.status().pending() && m.expires() > 0 ? Math.max(0, m.expires() - now) : 0,
					m.deliveries().stream().map(d -> new LaptopScreenPayload.Recipient(ConversationId.device(d.recipient()).encode(), d.status().ordinal(),
							d.reason())).toList(), m.event())).toList()).orElse(List.of());
		}
		List<LaptopScreenPayload.Contact> contacts = new ArrayList<>();
		Optional<DeviceManager> registry = NexTechRuntime.devices();
		for (dev.nextech.core.messaging.Contact c : state().contacts()) {
			Optional<LaptopScreenPayload.Peer> peer = peers.stream().filter(p -> p.laptop() && p.id().equals(c.device())).findFirst();
			int contactState = peer.isPresent() ? LaptopScreenPayload.REACHABLE
					: registry.flatMap(r -> r.find(new DeviceId(c.device()))).filter(i -> i.status() != dev.nextech.api.device.DeviceStatus.ORPHANED)
							.isPresent() ? LaptopScreenPayload.UNAVAILABLE : LaptopScreenPayload.GONE;
			ConversationId cid = ConversationId.device(c.device());
			contacts.add(new LaptopScreenPayload.Contact(cid.encode(), c.name(), tag(cid), contactState, peer.map(LaptopScreenPayload.Peer::name).orElse(""),
					chats.get(cid).isPresent()));
		}
		List<LaptopScreenPayload.GroupView> groupView = new ArrayList<>();
		if (!openChat.isEmpty()) {
			chats.get(chat.get()).map(Conversation::group).ifPresent(g -> {
				UUID self = deviceId().map(DeviceId::uuid).orElse(null);
				List<LaptopScreenPayload.Member> members = new ArrayList<>();
				for (UUID m : g.members()) {
					ConversationId mid = ConversationId.device(m);
					boolean me = m.equals(self);
					Optional<LaptopScreenPayload.Peer> peer = peers.stream().filter(p -> p.laptop() && p.id().equals(m)).findFirst();
					String name = me ? hostname() : state().contactBook().get(m).map(c -> c.name())
							.orElse(peer.map(LaptopScreenPayload.Peer::name).orElse("laptop-" + tag(mid)));
					members.add(new LaptopScreenPayload.Member(mid.encode(), name, tag(mid), m.equals(g.owner()), me, me || peer.isPresent()));
				}
				groupView.add(new LaptopScreenPayload.GroupView(g.name(), g.owner().equals(self), g.left(), members));
			});
		}
		return new LaptopScreenPayload(address(), open, hostname(), on, stored, CAPACITY, gridIn, on ? DRAW : 0, address,
				connection(info), mayConfigure(player), peers, summaries, openChat, lines, contacts, groupView, List.copyOf(log),
				dev.nextech.mod.laptop.LaptopApps.all().stream().map(a -> new LaptopScreenPayload.App(a.id(), a.title(), a.icon())).toList(),
				on ? notes(player, now) : List.of(), on ? filesView(file, now) : LaptopScreenPayload.Files.NONE);
	}

	private LaptopScreenPayload.Files filesView(Optional<UUID> open, long now) {
		dev.nextech.core.storage.FileStore store = state().fileStore();
		List<LaptopScreenPayload.FileEntry> list = store.list().stream().map(f -> new LaptopScreenPayload.FileEntry(f.id().toString(), f.name(),
				f.format().extension(), f.size(), Math.max(0, now - f.created()), Math.max(0, now - f.modified()))).toList();
		List<dev.nextech.core.storage.Transfer> records = new ArrayList<>(state().transfers());
		java.util.Collections.reverse(records);
		List<LaptopScreenPayload.TransferEntry> transfers = records.stream().map(t -> new LaptopScreenPayload.TransferEntry(t.id().toString(),
				t.outgoing(), t.peerName(), t.name(), t.format().extension(), t.size(), t.state().ordinal(), t.reason(), t.attempts(),
				Math.max(0, now - t.created()), t.finished() == 0 ? -1 : Math.max(0, now - t.finished()),
				store.get(t.file()).isPresent() ? t.file().toString() : "")).toList();
		Optional<dev.nextech.core.storage.StoredFile> f = open.flatMap(store::get);
		return new LaptopScreenPayload.Files(list, store.used(), dev.nextech.core.storage.FileStore.CAPACITY, dev.nextech.core.storage.FileStore.MAX_FILES,
				transfers, f.map(x -> x.id().toString()).orElse(""), f.map(dev.nextech.core.storage.StoredFile::text).orElse(""),
				f.map(x -> x.fields().stream().map(fd -> fd.key() + "\t" + fd.value()).toList()).orElse(List.of()));
	}

	/** A group message's author as this laptop shows it: its contact label, else the hostname it sent (display only). */
	private String memberName(ChatMessage m, List<LaptopScreenPayload.Peer> peers) {
		try {
			UUID author = UUID.fromString(m.author());
			return state().contactBook().get(author).map(c -> "★ " + c.name()).orElse(m.origin().isEmpty() ? "laptop" : m.origin());
		} catch (IllegalArgumentException e) {
			return m.origin();
		}
	}

	private static int kind(ConversationId id) {
		return switch (id.kind()) {
			case DEVICE -> LaptopScreenPayload.DEVICE;
			case LEGACY -> LaptopScreenPayload.LEGACY;
			case AUTOMATION -> LaptopScreenPayload.AUTOMATION;
			case GROUP -> LaptopScreenPayload.GROUP;
		};
	}

	/** @return a short device tag that tells same-named laptops apart (the start of the device UUID) */
	public static String tag(ConversationId id) {
		return id.device().map(u -> u.toString().substring(0, 6)).orElse("");
	}

	private static boolean reachable(List<LaptopScreenPayload.Peer> peers, ConversationId id) {
		return id.device().map(u -> peers.stream().anyMatch(p -> p.laptop() && p.id().equals(u))).orElse(false);
	}

	private List<LaptopScreenPayload.Note> notes(ServerPlayer player, long now) {
		dev.nextech.mod.laptop.notify.LaptopPrefs prefs = player.level().getServer() != null
				? dev.nextech.mod.laptop.LaptopPrefsSavedData.get(player.level().getServer()).prefs(player.getUUID())
				: dev.nextech.mod.laptop.notify.LaptopPrefs.DEFAULTS;
		return notifications.view(player.getUUID()).stream().map(e -> {
			dev.nextech.mod.laptop.notify.Notification n = e.notification();
			boolean important = n.severity() == dev.nextech.mod.laptop.notify.Notification.Severity.IMPORTANT;
			return new LaptopScreenPayload.Note(n.id(), n.app(), n.title(), n.body(), important, Math.max(0, now - n.time()), e.read(),
					prefs.toast(n.app(), important), n.target());
		}).toList();
	}

	/** @return this laptop's notifications (in memory only) */
	public dev.nextech.mod.laptop.notify.NotificationLog notifications() {
		return notifications;
	}

	/** @return how the laptop is connected and, if the link is down, why (as its Status tab shows it) */
	public String connectionStatus() {
		return connection(info());
	}

	/**
	 * How the laptop is connected, and if the link is down, why ("cable: router has no power",
	 * "wireless \"Home\": AP has no power", "... offline", "... unloaded").
	 */
	private String connection(Optional<NetworkDeviceInfo> info) {
		if (info.isEmpty()) {
			return "not connected";
		}
		for (InterfaceInfo iface : info.get().interfaces()) {
			if (iface.kind() == InterfaceKind.WIRED && !iface.links().isEmpty()) {
				return iface.activeLinks().isEmpty() ? "cable: " + farEnd(iface.links().getFirst()) : "cable";
			}
		}
		for (InterfaceInfo iface : info.get().interfaces()) {
			if (iface.kind() == InterfaceKind.WIRELESS_CLIENT && !iface.links().isEmpty()) {
				InterfaceRef ap = (iface.activeLinks().isEmpty() ? iface.links() : iface.activeLinks()).getFirst();
				Optional<String> name = engine().flatMap(e -> e.interfaceInfo(ap)).flatMap(InterfaceInfo::wireless).map(w -> w.name());
				String wifi = "wireless" + name.map(n -> " \"" + n + "\"").orElse("");
				return iface.activeLinks().isEmpty() ? wifi + ": " + farEnd(ap) : wifi;
			}
		}
		return "not connected";
	}

	/** Why the device at the other end of an inactive link is not there. */
	private static String farEnd(InterfaceRef ref) {
		Optional<NetworkBlockEntity> host = NexTechRuntime.devices().flatMap(d -> d.liveHost(ref.device()))
				.filter(NetworkBlockEntity.class::isInstance).map(NetworkBlockEntity.class::cast);
		if (host.isEmpty()) {
			return "other end unloaded";
		}
		String what = switch (host.get().kind()) {
			case ROUTER -> "router";
			case SWITCH -> "switch";
			case ACCESS_POINT -> "AP";
			default -> "other end";
		};
		return host.get().hasPower() ? what + " is offline" : what + " has no power";
	}

	private static Optional<NetworkEngine> engine() {
		return NexTechRuntime.network().map(NetworkWorld::engine);
	}

	/** @return the online terminals and switched-on laptops this laptop can reach, nearest first */
	public List<LaptopScreenPayload.Peer> peers() {
		List<LaptopScreenPayload.Peer> out = new ArrayList<>();
		Optional<DeviceId> self = deviceId();
		Optional<NetworkEngine> engine = engine();
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		Optional<NetworkBlocks> blocks = NexTechRuntime.network().flatMap(NetworkWorld::blocks);
		if (self.isEmpty() || engine.isEmpty() || devices.isEmpty() || blocks.isEmpty()) {
			return out;
		}
		BlockPos here = getBlockPos();
		List<DeviceId> ids = new ArrayList<>(blocks.get().onlineEndpoints());
		ids.remove(self.get());
		ids.sort(Comparator.comparingDouble(id -> devices.get().liveHost(id).filter(h -> h.getLevel() == getLevel())
				.map(h -> h.getBlockPos().distSqr(here)).orElse(Double.MAX_VALUE)));
		for (DeviceId id : ids) {
			if (out.size() >= LaptopScreenPayload.MAX_DEVICES) {
				break;
			}
			RouteInfo route = engine.get().route(self.get(), id);
			Optional<String> address = engine.get().info(id).flatMap(NetworkDeviceInfo::address).map(Object::toString);
			if (!route.reachable() || address.isEmpty()) {
				continue;
			}
			Optional<LaptopBlockEntity> laptop = devices.get().liveHost(id).filter(LaptopBlockEntity.class::isInstance)
					.map(LaptopBlockEntity.class::cast);
			if (laptop.isPresent() && !laptop.get().isOn()) {
				continue; // a laptop that is off does not answer
			}
			String name = laptop.map(LaptopBlockEntity::hostname).orElseGet(() -> devices.get().find(id).map(DeviceInfo::location)
					.map(l -> "Terminal " + l.x() + " " + l.y() + " " + l.z()).orElse("Terminal"));
			out.add(new LaptopScreenPayload.Peer(id.uuid(), laptop.isPresent(), name, address.get(), route.routerCount()));
		}
		return out;
	}

	// ------------------------------------------------------------------ actions (server, validated by LaptopActions)

	/**
	 * Pings one device or every reachable one.
	 *
	 * @param target the device, or empty for all
	 */
	public void ping(Optional<UUID> target) {
		Optional<NetworkEndpoint> ep = endpoint();
		if (ep.isEmpty()) {
			log("Not on a network: connect a cable or move near an access point");
			return;
		}
		List<LaptopScreenPayload.Peer> peers = peers();
		int sent = 0;
		long now = level != null ? level.getGameTime() : 0;
		for (LaptopScreenPayload.Peer peer : peers) {
			if (target.isPresent() && !target.get().equals(peer.id())) {
				continue;
			}
			String name = peer.name();
			SendReceipt receipt = ep.get().send(new DeviceId(peer.id()), TerminalBlockEntity.PING, MessagePayload.ofUtf8(PING_TAG + now),
					(id, result) -> {
						if (result != DeliveryResult.DELIVERED) {
							log("Ping " + name + ": " + explain(result));
						}
					});
			if (receipt.result().accepted()) {
				sent++;
			} else {
				log("Ping " + name + ": not sent (" + receipt.result().name().toLowerCase(Locale.ROOT).replace('_', ' ') + ")");
			}
		}
		log(sent == 0 ? "Nothing to ping" : "Pinging " + sent + " device(s)...");
	}

	/**
	 * Sends a message to a laptop. Reachable now: stored as sending and sent. Not reachable but a
	 * saved contact whose device still exists: stored as queued, sent automatically once it is
	 * reachable (or expired after {@link ConversationStore#LIFETIME}). Anything else is refused,
	 * as is a message the full queue cannot take. A temporary failure (refused by the network, no
	 * receipt within {@link #RECEIPT_TICKS}) queues the message again; only a receipt from that very
	 * device delivers it.
	 *
	 * @param target the laptop (untrusted: checked here)
	 * @param text   the text (already cleaned)
	 */
	public void message(UUID target, String text) {
		Optional<NetworkEndpoint> ep = endpoint();
		if (level == null) {
			return;
		}
		Optional<LaptopScreenPayload.Peer> peer = ep.isEmpty() ? Optional.empty()
				: peers().stream().filter(p -> p.id().equals(target) && p.laptop()).findFirst();
		Optional<dev.nextech.core.messaging.Contact> contact = state().contactBook().get(target);
		if (peer.isEmpty() && contact.isEmpty()) {
			log(ep.isEmpty() ? "Not on a network: message not sent" : "That laptop is not reachable");
			return;
		}
		if (peer.isEmpty() && gone(target)) {
			log("Not sent: " + contact.get().name() + " no longer exists");
			return;
		}
		ConversationStore chats = state().store();
		Optional<Conversation> known = chats.get(ConversationId.device(target));
		String name = peer.map(LaptopScreenPayload.Peer::name).or(() -> known.map(Conversation::name)).orElse(contact.map(c -> c.name()).orElse("laptop"));
		String address = peer.map(LaptopScreenPayload.Peer::address).or(() -> known.map(Conversation::address)).orElse("");
		ConversationStore.Sent sent = chats.send(target, name, address, text, level.getGameTime(), peer.isPresent());
		if (sent.message().isEmpty()) {
			log("Not sent: " + sent.refusal());
			return;
		}
		setState(state().withStore(chats));
		if (peer.isPresent()) {
			transmit(ep.get(), target, name, sent.message().get(), chats.lowWater(target));
			log("To " + name + ": " + text);
		} else {
			log("Queued for " + contact.get().name() + " (not reachable now): " + text);
		}
	}

	/**
	 * Sends a failed message again by hand: the same message and number, at once if its laptop is
	 * reachable, else queued if it is a contact that still exists. Not for an expired message.
	 *
	 * @param chat the conversation
	 * @param id   the message's number
	 * @return whether it was sent or queued again
	 */
	public boolean retry(ConversationId chat, long id) {
		Optional<UUID> target = chat.device();
		Optional<NetworkEndpoint> ep = endpoint();
		if (target.isEmpty() || level == null) {
			return false;
		}
		Optional<LaptopScreenPayload.Peer> peer = ep.isEmpty() ? Optional.empty()
				: peers().stream().filter(p -> p.id().equals(target.get()) && p.laptop()).findFirst();
		if (peer.isEmpty() && (state().contactBook().get(target.get()).isEmpty() || gone(target.get()))) {
			log("That laptop is not reachable: not sent again");
			return false;
		}
		ConversationStore chats = state().store();
		Optional<ChatMessage> m = chats.retry(target.get(), id, level.getGameTime(), peer.isPresent());
		if (m.isEmpty()) {
			return false;
		}
		setState(state().withStore(chats));
		nextTry.remove(target.get());
		strikes.remove(target.get());
		if (peer.isPresent()) {
			transmit(ep.get(), target.get(), peer.get().name(), m.get(), chats.lowWater(target.get()));
			log("To " + peer.get().name() + " again: " + m.get().text());
		} else {
			log("Queued again: " + m.get().text());
		}
		return true;
	}

	/**
	 * Sends a raw message on a laptop channel as this laptop (tests: forged or malformed receipts
	 * from a real but wrong device). The network engine still names this laptop as the source.
	 *
	 * @param target  the destination device
	 * @param channel {@link #CHAT} or {@link #CHAT_ACK}
	 * @param payload the text payload
	 * @return whether the network accepted it
	 */
	public boolean sendRaw(UUID target, NamespacedId channel, String payload) {
		return endpoint().map(ep -> ep.send(new DeviceId(target), channel, MessagePayload.ofUtf8(payload)).result().accepted()).orElse(false);
	}

	/** @return whether a device no longer exists (no record, or proven missing): its messages fail */
	static boolean gone(UUID device) {
		return NexTechRuntime.devices().flatMap(d -> d.find(new DeviceId(device)))
				.filter(i -> i.status() != dev.nextech.api.device.DeviceStatus.ORPHANED).isEmpty();
	}

	private void transmit(NetworkEndpoint ep, UUID target, String name, ChatMessage m, long low) {
		transmit(ep, ConversationId.device(target), target, name, m, low);
	}

	/**
	 * Sends one delivery of a message: a direct message ({@code v3}) or one recipient's copy of a
	 * group message ({@code g1}, with the group as this laptop knows it). Same number every time.
	 */
	private void transmit(NetworkEndpoint ep, ConversationId chat, UUID target, String name, ChatMessage m, long low) {
		long id = m.id();
		attempts.put(new ConversationStore.Pending(target, id, chat), level != null ? level.getGameTime() : 0);
		String payload;
		if (chat.kind() == ConversationId.Kind.GROUP) {
			Optional<dev.nextech.core.messaging.Group> group = state().store().get(chat).map(Conversation::group);
			if (group.isEmpty()) {
				return;
			}
			dev.nextech.core.messaging.Group g = group.get();
			payload = G1 + "\n" + g.id() + "\n" + id + "\n" + low + "\n" + m.event() + "\n" + g.revision() + "\n" + g.owner() + "\n" + g.nonce()
					+ "\n" + String.join(",", g.members().stream().map(UUID::toString).toList()) + "\n" + g.name() + "\n" + hostname() + "\n" + m.text();
		} else {
			payload = V3 + "\n" + id + "\n" + low + "\n" + hostname() + "\n" + m.text();
		}
		SendReceipt receipt = ep.send(new DeviceId(target), CHAT, MessagePayload.ofUtf8(payload), (dest, result) -> {
			if (result != DeliveryResult.DELIVERED) {
				log("To " + name + ": " + explain(result) + " (will try again)");
				defer(chat, target, id, "waiting: " + explain(result));
			}
		});
		if (!receipt.result().accepted()) {
			defer(chat, target, id, "waiting: not sent (" + receipt.result().name().toLowerCase(Locale.ROOT).replace('_', ' ') + ")");
		}
	}

	/** An attempt did not get through: the delivery waits again, and its laptop is tried later (backoff). */
	private void defer(ConversationId chat, UUID peer, long id, String reason) {
		attempts.remove(new ConversationStore.Pending(peer, id, chat));
		ConversationStore chats = state().store();
		if (chats.defer(chat, peer, id, reason)) {
			setState(state().withStore(chats));
		}
		int n = strikes.merge(peer, 1, Integer::sum);
		long now = level != null ? level.getGameTime() : 0;
		nextTry.put(peer, now + Math.min(MAX_BACKOFF, (long) BACKOFF << Math.min(n - 1, 4)));
	}

	/** Sends whose receipt did not come in time wait again (a delivery still sending after a chunk reload is timed from now). */
	private void expireSends(long now) {
		if (!sendingScanned) {
			sendingScanned = true;
			state().store().sending().forEach(p -> attempts.putIfAbsent(p, now));
		}
		if (attempts.isEmpty()) {
			return;
		}
		for (Map.Entry<ConversationStore.Pending, Long> e : List.copyOf(attempts.entrySet())) {
			if (now - e.getValue() >= RECEIPT_TICKS) {
				defer(e.getKey().chat(), e.getKey().peer(), e.getKey().id(), "waiting: " + NO_RECEIPT);
			}
		}
	}

	/**
	 * The outgoing queue, every {@link #DELIVERY_TICKS} ticks: waiting deliveries past their deadline
	 * expire; deliveries to a laptop that no longer exists fail; while this laptop is on, up to
	 * {@link #SENDS_PER_CYCLE} queued deliveries (oldest number first; a group message's recipients
	 * each count) whose laptop is reachable and not in backoff are sent again (same message, same
	 * number, only to that recipient). Nothing is loaded; the reachable list is built only when
	 * something is due.
	 */
	private void deliverQueued(long now) {
		if (!loaded || deviceId().isEmpty()) {
			return;
		}
		ConversationStore chats = state().store();
		if (chats.waiting().isEmpty()) {
			return;
		}
		boolean changed = false;
		for (ConversationStore.Pending p : chats.expire(now)) {
			changed = true;
			attempts.remove(p);
			log("Not delivered in time: a message in " + chats.get(p.chat()).map(Conversation::name).orElse("a conversation"));
		}
		List<ConversationStore.Waiting> queued = chats.waiting().stream().filter(w -> w.status() == dev.nextech.core.messaging.MessageStatus.QUEUED)
				.toList();
		java.util.Set<UUID> goneNow = new java.util.HashSet<>();
		java.util.Set<UUID> checked = new java.util.HashSet<>();
		for (ConversationStore.Waiting w : queued) {
			if (checked.add(w.peer()) && gone(w.peer())) {
				goneNow.add(w.peer());
			}
			if (goneNow.contains(w.peer())) {
				changed |= chats.failed(w.chat(), w.peer(), w.id(), GONE);
			}
		}
		List<ChatMessage> toSend = new ArrayList<>();
		List<ConversationStore.Waiting> toWhom = new ArrayList<>();
		Optional<NetworkEndpoint> ep = endpoint();
		List<ConversationStore.Waiting> due = queued.stream().filter(w -> !goneNow.contains(w.peer()) && nextTry.getOrDefault(w.peer(), 0L) <= now)
				.toList();
		if (on && ep.isPresent() && !due.isEmpty()) {
			java.util.Map<UUID, String> reachable = new java.util.HashMap<>();
			peers().stream().filter(LaptopScreenPayload.Peer::laptop).forEach(p -> reachable.put(p.id(), p.name()));
			for (ConversationStore.Waiting w : due) {
				if (toSend.size() >= SENDS_PER_CYCLE) {
					break;
				}
				if (reachable.containsKey(w.peer())) {
					Optional<ChatMessage> m = chats.attempt(w.chat(), w.peer(), w.id());
					if (m.isPresent()) {
						toSend.add(m.get());
						toWhom.add(w);
						changed = true;
					}
				}
			}
			if (changed) {
				setState(state().withStore(chats));
				changed = false;
			}
			for (int i = 0; i < toSend.size(); i++) {
				ConversationStore.Waiting w = toWhom.get(i);
				transmit(ep.get(), w.chat(), w.peer(), reachable.get(w.peer()), toSend.get(i), state().store().lowWater(w.chat()));
			}
			if (!toSend.isEmpty()) {
				log("Sending " + toSend.size() + " queued message(s)");
			}
		}
		if (changed) {
			setState(state().withStore(chats));
		}
	}

	// ------------------------------------------------------------------ groups (M9.4)

	/** How a laptop can be reached now: in {@link #peers}, still exists, or gone. */
	private ConversationStore.Reach reach(UUID device, java.util.Set<UUID> reachable) {
		return reachable.contains(device) ? ConversationStore.Reach.NOW : gone(device) ? ConversationStore.Reach.GONE : ConversationStore.Reach.LATER;
	}

	private java.util.Set<UUID> reachableLaptops() {
		java.util.Set<UUID> out = new java.util.HashSet<>();
		if (endpoint().isPresent()) {
			peers().stream().filter(LaptopScreenPayload.Peer::laptop).forEach(p -> out.add(p.id()));
		}
		return out;
	}

	/**
	 * Whether a laptop may be put in a group by this one: reachable now, or a saved contact whose
	 * device still exists (never an arbitrary id: the server decides).
	 */
	private boolean groupable(UUID device, java.util.Set<UUID> reachable) {
		if (deviceId().map(d -> d.uuid().equals(device)).orElse(true)) {
			return false;
		}
		if (reachable.contains(device)) {
			return true;
		}
		return state().contactBook().get(device).isPresent() && !gone(device)
				&& NexTechRuntime.devices().flatMap(d -> d.find(new DeviceId(device))).map(i -> i.typeId().equals(NetworkKind.LAPTOP.type().id()))
						.orElse(false);
	}

	/** Writes a message (or event) to a group and sends the deliveries that can go now. */
	private boolean writeGroup(ConversationStore chats, ConversationId chat, String text, int event, java.util.Collection<UUID> to,
			java.util.Set<UUID> reachable) {
		java.util.LinkedHashMap<UUID, ConversationStore.Reach> recipients = new java.util.LinkedHashMap<>();
		to.forEach(d -> recipients.put(d, reach(d, reachable)));
		ConversationStore.Sent sent = chats.writeToGroup(chat, text, event, level != null ? level.getGameTime() : 0, recipients);
		if (sent.message().isEmpty()) {
			log("Not sent: " + sent.refusal());
			return false;
		}
		setState(state().withStore(chats));
		sendNow(chat, sent.message().get());
		return true;
	}

	private void sendNow(ConversationId chat, ChatMessage m) {
		Optional<NetworkEndpoint> ep = endpoint();
		if (ep.isEmpty()) {
			return;
		}
		java.util.Map<UUID, String> names = new java.util.HashMap<>();
		peers().forEach(p -> names.put(p.id(), p.name()));
		long low = state().store().lowWater(chat);
		for (dev.nextech.core.messaging.Delivery d : m.deliveries()) {
			if (d.status() == dev.nextech.core.messaging.MessageStatus.SENDING) {
				transmit(ep.get(), chat, d.recipient(), names.getOrDefault(d.recipient(), "a laptop"), m, low);
			}
		}
	}

	/**
	 * Creates a group this laptop owns, with laptops it may add (reachable now, or saved contacts
	 * that still exist), and sends them its first message.
	 *
	 * @param name    the group's name (untrusted: cleaned and limited)
	 * @param members the other members (untrusted: each checked, repeats ignored)
	 * @return the new group's conversation, if created
	 */
	public Optional<ConversationId> createGroup(String name, List<UUID> members) {
		if (level == null || deviceId().isEmpty()) {
			return Optional.empty();
		}
		java.util.Set<UUID> reachable = reachableLaptops();
		java.util.LinkedHashMap<UUID, ConversationStore.Reach> chosen = new java.util.LinkedHashMap<>();
		for (UUID m : members) {
			if (!groupable(m, reachable)) {
				log("Group not created: one of the laptops is neither reachable nor a saved contact");
				return Optional.empty();
			}
			chosen.putIfAbsent(m, reach(m, reachable));
		}
		ConversationStore chats = state().store();
		long nonce = level.getRandom().nextLong();
		ConversationStore.Sent sent = chats.createGroup(nonce, name, deviceId().get().uuid(), chosen, "created the group", level.getGameTime());
		if (sent.message().isEmpty()) {
			log("Group not created: " + sent.refusal());
			return Optional.empty();
		}
		ConversationId chat = ConversationId.group(dev.nextech.core.messaging.Group.idFor(deviceId().get().uuid(), nonce));
		setState(state().withStore(chats));
		sendNow(chat, sent.message().get());
		log("Group " + dev.nextech.core.messaging.ContactBook.clean(name) + " created");
		return Optional.of(chat);
	}

	/**
	 * Writes to a group this laptop is a member of: one message, one delivery per other member.
	 *
	 * @param chat the group (untrusted: must be one of this laptop's)
	 * @param text the text (already cleaned)
	 */
	public void groupMessage(ConversationId chat, String text) {
		Optional<dev.nextech.core.messaging.Group> g = state().store().get(chat).map(Conversation::group);
		if (g.isEmpty() || deviceId().isEmpty()) {
			log("Not sent: no such group");
			return;
		}
		if (writeGroup(state().store(), chat, text, ChatMessage.TEXT, g.get().others(deviceId().get().uuid()), reachableLaptops())) {
			log("To " + g.get().name() + ": " + text);
		}
	}

	/**
	 * Changes a group this laptop owns (rename, add, remove) and tells the members (and a removed one).
	 *
	 * @param chat   the group (untrusted)
	 * @param change what to do
	 * @param add    a laptop to add (checked like at creation), or null
	 * @param remove a laptop to remove, or null
	 * @param name   a new name, or null
	 * @return whether it changed
	 */
	public boolean changeGroup(ConversationId chat, @Nullable UUID add, @Nullable UUID remove, @Nullable String name) {
		Optional<Conversation> c = state().store().get(chat);
		if (c.isEmpty() || c.get().group() == null || deviceId().isEmpty()) {
			log("No such group");
			return false;
		}
		UUID self = deviceId().get().uuid();
		dev.nextech.core.messaging.Group before = c.get().group();
		java.util.Set<UUID> reachable = reachableLaptops();
		if (add != null && (before.has(add) || !groupable(add, reachable))) {
			log(before.has(add) ? "Already in the group" : "Not added: that laptop is neither reachable nor a saved contact");
			return false;
		}
		if (add != null && before.members().size() >= dev.nextech.core.messaging.Group.MAX_MEMBERS) {
			log("Not added: a group has at most " + dev.nextech.core.messaging.Group.MAX_MEMBERS + " laptops");
			return false;
		}
		if (remove != null && (!before.has(remove) || remove.equals(before.owner()))) {
			log("Not removed: " + (remove.equals(before.owner()) ? "the owner stays in the group" : "not in the group"));
			return false;
		}
		ConversationStore chats = state().store();
		Optional<String> refusal = chats.changeGroup(chat, self, g -> {
			dev.nextech.core.messaging.Group n = g;
			if (name != null) {
				n = n.withName(name);
			}
			if (add != null) {
				n = n.with(add);
			}
			if (remove != null) {
				n = n.without(remove);
			}
			return n;
		});
		if (refusal.isPresent()) {
			log("Not changed: " + refusal.get());
			return false;
		}
		dev.nextech.core.messaging.Group after = chats.get(chat).orElseThrow().group();
		String what = name != null ? "renamed the group to " + after.name() : add != null ? "added a laptop" : "removed a laptop";
		java.util.List<UUID> to = new java.util.ArrayList<>(after.others(self));
		if (remove != null) {
			to.add(remove); // the removed laptop learns of it
		}
		writeGroup(chats, chat, what, ChatMessage.MEMBERS, to, reachable);
		log("Group " + after.name() + ": " + what);
		return true;
	}

	/**
	 * Leaves a group (not its owner): marked left, history kept, the members told.
	 *
	 * @param chat the group (untrusted)
	 * @return whether it left
	 */
	public boolean leaveGroup(ConversationId chat) {
		Optional<Conversation> c = state().store().get(chat);
		if (c.isEmpty() || c.get().group() == null || deviceId().isEmpty()) {
			log("No such group");
			return false;
		}
		UUID self = deviceId().get().uuid();
		List<UUID> to = c.get().group().others(self);
		ConversationStore chats = state().store();
		Optional<String> refusal = chats.leaveGroup(chat, self);
		if (refusal.isPresent()) {
			log("Not left: " + refusal.get());
			return false;
		}
		writeGroup(chats, chat, "left the group", ChatMessage.LEFT, to, reachableLaptops());
		log("Left the group " + c.get().group().name());
		return true;
	}

	/**
	 * Sends one recipient's failed delivery of a group message again (same message and number; the
	 * recipients that have it are not sent it again).
	 *
	 * @param chat      the group
	 * @param id        the message's number
	 * @param recipient the recipient
	 * @return whether it was sent or queued again
	 */
	public boolean retryRecipient(ConversationId chat, long id, UUID recipient) {
		Optional<Conversation> c = state().store().get(chat);
		if (c.isEmpty() || c.get().group() == null || !c.get().group().has(recipient) || c.get().group().left() || level == null) {
			log("Not sent again: not a member of the group");
			return false;
		}
		java.util.Set<UUID> reachable = reachableLaptops();
		ConversationStore.Reach r = reach(recipient, reachable);
		if (r == ConversationStore.Reach.GONE) {
			log("Not sent again: that laptop no longer exists");
			return false;
		}
		ConversationStore chats = state().store();
		Optional<ChatMessage> m = chats.retry(chat, recipient, id, level.getGameTime(), r == ConversationStore.Reach.NOW);
		if (m.isEmpty()) {
			return false;
		}
		setState(state().withStore(chats));
		nextTry.remove(recipient);
		strikes.remove(recipient);
		if (r == ConversationStore.Reach.NOW) {
			Optional<NetworkEndpoint> ep = endpoint();
			ep.ifPresent(e -> transmit(e, chat, recipient, "a laptop", m.get(), state().store().lowWater(chat)));
		}
		return true;
	}

	/**
	 * Saves a laptop as a contact. Only a laptop this one can reach now (its {@link #peers}, from the
	 * network engine) can be saved; the first name is its hostname as the server knows it.
	 *
	 * @param device the laptop's device UUID (untrusted: checked here)
	 * @return what happened, as told in the log
	 */
	public String addContact(UUID device) {
		Optional<LaptopScreenPayload.Peer> peer = peers().stream().filter(p -> p.laptop() && p.id().equals(device)).findFirst();
		if (peer.isEmpty()) {
			log("Not saved: that laptop is not reachable now");
			return "unreachable";
		}
		dev.nextech.core.messaging.ContactBook book = state().contactBook();
		dev.nextech.core.messaging.ContactBook.Added added = book.add(device, peer.get().name());
		switch (added) {
			case ADDED -> {
				setState(state().withContacts(book));
				log("Saved " + peer.get().name() + " as a contact");
			}
			case ALREADY -> log(peer.get().name() + " is already a contact");
			case FULL -> log("Not saved: " + dev.nextech.core.messaging.ContactBook.MAX_CONTACTS + " contacts is the most");
			case BAD_NAME -> {
				// a hostname that cleans to nothing: save it under its device tag instead
				book.add(device, "laptop-" + device.toString().substring(0, 6));
				setState(state().withContacts(book));
				log("Saved a contact");
			}
		}
		return added.name().toLowerCase(Locale.ROOT);
	}

	/**
	 * Renames a saved contact: only this laptop's label (the other laptop keeps its hostname).
	 *
	 * @param device the contact's device
	 * @param name   the new label (untrusted: cleaned and limited)
	 * @return whether it changed
	 */
	public boolean renameContact(UUID device, String name) {
		dev.nextech.core.messaging.ContactBook book = state().contactBook();
		if (book.get(device).isEmpty()) {
			log("Not renamed: no such contact");
			return false;
		}
		if (!book.rename(device, name)) {
			log("Not renamed: a contact needs a name");
			return false;
		}
		setState(state().withContacts(book));
		log("Contact renamed to " + book.get(device).orElseThrow().name());
		return true;
	}

	/**
	 * Removes a saved contact. Its conversation stays; the other laptop is not touched.
	 *
	 * @param device the contact's device
	 * @return whether it was saved
	 */
	public boolean removeContact(UUID device) {
		dev.nextech.core.messaging.ContactBook book = state().contactBook();
		if (!book.remove(device)) {
			log("Not removed: no such contact");
			return false;
		}
		setState(state().withContacts(book));
		log("Contact removed (its conversation is kept)");
		return true;
	}

	/**
	 * Marks a conversation of this laptop read (this laptop only: no read receipt is sent).
	 *
	 * @param chat the conversation
	 * @return how many messages changed (0 if this laptop has no such conversation)
	 */
	public int markRead(ConversationId chat) {
		ConversationStore chats = state().store();
		int changed = chats.markRead(chat);
		if (changed > 0) {
			setState(state().withStore(chats));
		}
		return changed;
	}

	/**
	 * Deletes a conversation of this laptop.
	 *
	 * @param chat the conversation
	 * @return whether it existed
	 */
	public boolean deleteConversation(ConversationId chat) {
		ConversationStore chats = state().store();
		if (!chats.delete(chat)) {
			return false;
		}
		setState(state().withStore(chats));
		attempts.keySet().removeIf(p -> chat.device().map(p.peer()::equals).orElse(false));
		log("Conversation deleted");
		return true;
	}

	/**
	 * Pulses every reachable terminal on a redstone channel.
	 *
	 * @param channel 0–15
	 */
	public void signal(int channel) {
		Optional<NetworkEndpoint> ep = endpoint();
		Optional<DeviceManager> devices = NexTechRuntime.devices();
		if (ep.isEmpty() || devices.isEmpty()) {
			log("Not on a network: no pulse sent");
			return;
		}
		MessagePayload payload = MessagePayload.ofUtf8(Integer.toString(channel));
		int sent = 0;
		for (LaptopScreenPayload.Peer peer : peers()) {
			DeviceId id = new DeviceId(peer.id());
			if (!peer.laptop() && devices.get().states().get(id, TerminalState.SPEC).channel() == channel
					&& ep.get().send(id, TerminalBlockEntity.SIGNAL, payload).result().accepted()) {
				sent++;
			}
		}
		log("Redstone pulse on channel " + channel + ": " + sent + " terminal(s)");
	}

	/** The sender name of automation alerts in the inbox. */
	public static final String ALERT_FROM = "automation";

	/**
	 * An automation's alert: put in the inbox (no network involved: the server's automations deliver
	 * it, as they set switches), with a chime. One copy per automation and text: a repeat replaces
	 * the earlier copy (moved to the end, with the new time), so a repeating alarm never pushes other
	 * messages out of the inbox.
	 *
	 * @param automation the automation (its id marks its copies)
	 * @param text       the text (already valid)
	 * @return whether an earlier copy was replaced
	 */
	public boolean alert(UUID automation, String text) {
		if (level == null) {
			return false;
		}
		String address = "auto:" + automation.toString().substring(0, 8);
		ConversationStore chats = state().store();
		boolean replaced = chats.alert(address, text, level.getGameTime());
		setState(state().withStore(chats));
		log("Alert: " + text);
		if (on) {
			notifications.add(dev.nextech.mod.laptop.notify.Notification.AUTOMATE, "Automation alert", text,
					dev.nextech.mod.laptop.notify.Notification.Severity.IMPORTANT, level.getGameTime());
		}
		level.playSound(null, getBlockPos(), SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.BLOCKS, 0.7f, 1.2f);
		return replaced;
	}

	/** Deletes every conversation. */
	public void clearInbox() {
		setState(state().withStore(ConversationStore.load(List.of(), state().nextMessageId())));
		attempts.clear();
		log("Messages cleared");
	}

	// ------------------------------------------------------------------ messages

	private void onPing(Message message) {
		if (on) {
			endpoint().ifPresent(ep -> ep.send(message.source(), TerminalBlockEntity.PONG, message.payload()));
		}
	}

	private void onPong(Message message) {
		String payload = message.payload().asUtf8();
		if (!on || !payload.startsWith(PING_TAG) || level == null) {
			return;
		}
		try {
			long ticks = level.getGameTime() - Long.parseLong(payload.substring(PING_TAG.length()));
			log("Reply from " + message.sourceAddress() + " in " + ticks + " ticks");
		} catch (NumberFormatException e) {
			// not ours
		}
	}

	/**
	 * A message from another laptop. The sender is the device the network engine names as the
	 * source (never the payload's hostname, which is display only). Stored once per message number
	 * (a repeat is confirmed again but not stored); confirmed with a receipt only once stored.
	 */
	private void onChat(Message message) {
		if (!on || level == null) {
			return;
		}
		String payload = message.payload().asUtf8();
		if (payload.startsWith(G1 + "\n")) {
			onGroupChat(message, payload);
			return;
		}
		long number = 0;
		long low = 0;
		boolean v3 = payload.startsWith(V3 + "\n");
		if (v3) {
			String[] parts = payload.split("\n", 5);
			if (parts.length < 5) {
				return;
			}
			try {
				number = Long.parseLong(parts[1]);
				low = Long.parseLong(parts[2]);
			} catch (NumberFormatException e) {
				return;
			}
			if (number <= 0 || low <= 0 || low > number) {
				return;
			}
			payload = parts[3] + "\n" + parts[4];
		}
		boolean v2 = !v3 && payload.startsWith(V2 + "\n");
		if (v2) {
			String[] parts = payload.split("\n", 4);
			if (parts.length < 4) {
				return;
			}
			try {
				number = Long.parseLong(parts[1]);
			} catch (NumberFormatException e) {
				return;
			}
			if (number <= 0) {
				return;
			}
			payload = parts[2] + "\n" + parts[3];
		}
		int split = payload.indexOf('\n');
		if (split < 0) {
			return;
		}
		UUID source = message.source().uuid();
		if (deviceId().map(d -> d.uuid().equals(source)).orElse(false)) {
			return;
		}
		String from = clean(payload.substring(0, split), LaptopState.MAX_HOSTNAME);
		String text = clean(payload.substring(split + 1), LaptopState.MAX_TEXT);
		if (text.isEmpty()) {
			return;
		}
		ConversationStore chats = state().store();
		ConversationStore.Received received = chats.receive(source, from.isEmpty() ? "laptop" : from, message.sourceAddress().toString(), number, low,
				text, level.getGameTime());
		if (received == ConversationStore.Received.NEW) {
			setState(state().withStore(chats));
			log("Message from " + from);
			notifications.add(dev.nextech.mod.laptop.notify.Notification.MESSAGES, "Message from " + from, text,
					dev.nextech.mod.laptop.notify.Notification.Severity.NORMAL, level.getGameTime(), ConversationId.device(source).encode());
			level.playSound(null, getBlockPos(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.6f, 1.4f);
		}
		String receipt = v2 || v3 ? V2 + "\n" + number + "\n" + hostname() : hostname();
		endpoint().ifPresent(ep -> ep.send(message.source(), CHAT_ACK, MessagePayload.ofUtf8(receipt)));
	}

	/** A receipt: the message it names is delivered, if it is a message this laptop is sending to that very device. */
	/**
	 * A group message: parsed and bounded here, judged by the store's group rules (an unknown group
	 * only from its owner, members only, the id bound to its owner), stored once per author and
	 * number; confirmed (receipt naming the group and the number) only when stored or already stored.
	 */
	private void onGroupChat(Message message, String payload) {
		String[] p = payload.split("\n", 12);
		if (p.length < 12 || deviceId().isEmpty() || level == null) {
			return;
		}
		UUID gid;
		UUID owner;
		long number;
		long low;
		int event;
		long revision;
		long nonce;
		List<UUID> members = new ArrayList<>();
		try {
			gid = UUID.fromString(p[1]);
			number = Long.parseLong(p[2]);
			low = Long.parseLong(p[3]);
			event = Integer.parseInt(p[4]);
			revision = Long.parseLong(p[5]);
			owner = UUID.fromString(p[6]);
			nonce = Long.parseLong(p[7]);
			String[] ids = p[8].split(",");
			if (ids.length > dev.nextech.core.messaging.Group.MAX_MEMBERS) {
				return;
			}
			for (String id : ids) {
				members.add(UUID.fromString(id));
			}
		} catch (IllegalArgumentException e) {
			return; // malformed (NumberFormatException is one too)
		}
		if (number <= 0 || low <= 0 || low > number || event < ChatMessage.TEXT || event > ChatMessage.LEFT) {
			return;
		}
		String groupName = dev.nextech.core.messaging.ContactBook.clean(p[9]);
		String from = clean(p[10], LaptopState.MAX_HOSTNAME);
		String text = clean(p[11], LaptopState.MAX_TEXT);
		if (text.isEmpty() || groupName.isEmpty()) {
			return;
		}
		UUID author = message.source().uuid();
		UUID self = deviceId().get().uuid();
		ConversationStore chats = state().store();
		ConversationStore.Received received;
		try {
			received = chats.receiveGroup(self, author, new ConversationStore.Header(gid, groupName, owner, members, revision, nonce),
					from.isEmpty() ? "laptop" : from, number, low, event, text, level.getGameTime());
		} catch (RuntimeException e) {
			return; // a header that breaks the group rules (an empty name after cleaning, ...)
		}
		if (received == ConversationStore.Received.REJECTED) {
			return; // not entitled: no receipt (the sender keeps it waiting until it expires)
		}
		ConversationId chat = ConversationId.group(gid);
		if (received == ConversationStore.Received.NEW) {
			setState(state().withStore(chats));
			dev.nextech.core.messaging.Group g = chats.get(chat).orElseThrow().group();
			String who = state().contactBook().get(author).map(c -> c.name()).orElse(from);
			log("Group " + g.name() + ": message from " + who);
			String title = switch (event) {
				case ChatMessage.CREATED -> who + " added you to " + g.name();
				case ChatMessage.MEMBERS -> g.left() ? "Removed from " + g.name() : who + " changed " + g.name();
				case ChatMessage.LEFT -> who + " left " + g.name();
				default -> who + " in " + g.name();
			};
			notifications.add(dev.nextech.mod.laptop.notify.Notification.MESSAGES, title, text,
					dev.nextech.mod.laptop.notify.Notification.Severity.NORMAL, level.getGameTime(), chat.encode());
			level.playSound(null, getBlockPos(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.6f, 1.4f);
		}
		String receipt = G1 + "\n" + gid + "\n" + number + "\n" + hostname();
		endpoint().ifPresent(ep -> ep.send(message.source(), CHAT_ACK, MessagePayload.ofUtf8(receipt)));
	}

	private void onAck(Message message) {
		String payload = message.payload().asUtf8();
		if (payload.startsWith(G1 + "\n")) {
			String[] parts = payload.split("\n", 4);
			if (parts.length < 4) {
				return;
			}
			try {
				ConversationId chat = ConversationId.group(UUID.fromString(parts[1]));
				long number = Long.parseLong(parts[2]);
				UUID source = message.source().uuid(); // the authenticated recipient: only its own delivery changes
				attempts.remove(new ConversationStore.Pending(source, number, chat));
				ConversationStore chats = state().store();
				if (chats.delivered(chat, source, number)) {
					setState(state().withStore(chats));
					nextTry.remove(source);
					strikes.remove(source);
				}
			} catch (IllegalArgumentException e) {
				// malformed: ignored
			}
			return;
		}
		String name = payload;
		if (payload.startsWith(V2 + "\n")) {
			String[] parts = payload.split("\n", 3);
			if (parts.length < 3) {
				return;
			}
			long number;
			try {
				number = Long.parseLong(parts[1]);
			} catch (NumberFormatException e) {
				return;
			}
			name = parts[2];
			UUID source = message.source().uuid();
			attempts.remove(new ConversationStore.Pending(source, number));
			ConversationStore chats = state().store();
			if (chats.delivered(source, number)) {
				setState(state().withStore(chats));
				nextTry.remove(source);
				strikes.remove(source);
			}
		}
		if (on) {
			log("Delivered to " + clean(name, LaptopState.MAX_HOSTNAME));
		}
	}

	/**
	 * Removes control characters and trims to a length.
	 *
	 * @param text the text
	 * @param max  most characters
	 * @return the cleaned text
	 */
	public static String clean(String text, int max) {
		StringBuilder out = new StringBuilder();
		text.codePoints().filter(c -> !Character.isISOControl(c) && c != '§').forEach(out::appendCodePoint);
		String s = out.toString().strip();
		return s.length() > max ? s.substring(0, max) : s;
	}

	private static String explain(DeliveryResult result) {
		return switch (result) {
			case DESTINATION_UNAVAILABLE -> "offline or unloaded";
			case DESTINATION_NO_ADDRESS, SOURCE_NO_ADDRESS -> "no address (needs a router)";
			case NO_ROUTE, UNMANAGED_NETWORK -> "unreachable";
			default -> result.name().toLowerCase(Locale.ROOT).replace('_', ' ');
		};
	}
}
