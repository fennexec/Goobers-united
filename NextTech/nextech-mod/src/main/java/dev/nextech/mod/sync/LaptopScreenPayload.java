package dev.nextech.mod.sync;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Server → client: what a laptop's screen shows. The server builds it from its own state each
 * time; the client only draws it. Sent when a player opens the laptop, after each action and in
 * answer to the screen's periodic refresh. Sizes are bounded on decode.
 *
 * @param pos          the laptop
 * @param open         whether the client should open the screen (else only update an open one)
 * @param hostname     the laptop's name
 * @param on           whether it is switched on
 * @param stored       battery charge, FE
 * @param capacity     battery capacity, FE
 * @param gridIn       energy received from cables last tick, FE/t
 * @param draw         what it uses while on, FE/t
 * @param address      its address, or a short state ("no address")
 * @param connection   how it is connected ("cable", "wireless "name"", "not connected")
 * @param canConfigure whether this player may rename it
 * @param devices      reachable endpoints
 * @param chats        conversation summaries, most recently active first
 * @param openChat     the conversation whose messages are sent ({@code lines}), or ""
 * @param lines        that conversation's messages, oldest first
 * @param contacts     the laptop's saved contacts, in the order added (no owner information)
 * @param group        the open conversation's group (M9.4), if it is a group: empty or one entry
 * @param log          recent activity, oldest first
 * @param apps         the laptop's server applications (desktop icons after the built-in ones)
 * @param notes        this player's notifications, newest first (others' read state is not sent)
 * @param files        the laptop's files and transfers (M10), and the file this player has open
 */
public record LaptopScreenPayload(BlockPos pos, boolean open, String hostname, boolean on, long stored, long capacity, long gridIn, long draw,
		String address, String connection, boolean canConfigure, List<Peer> devices, List<Chat> chats, String openChat, List<Line> lines,
		List<Contact> contacts, List<GroupView> group, List<String> log, List<App> apps, List<Note> notes, Files files)
		implements CustomPacketPayload {
	/** Most files listed (the laptop's limit). */
	public static final int MAX_FILES = dev.nextech.core.storage.FileStore.MAX_FILES;
	/** Most transfers listed (the laptop's limit). */
	public static final int MAX_TRANSFERS = dev.nextech.core.storage.TransferLog.MAX_RECORDS;
	/** Longest open file text sent, characters (a file is at most this many bytes). */
	public static final int MAX_FILE_TEXT = dev.nextech.core.storage.StoredFile.MAX_BYTES;

	/**
	 * A file in the list (M10).
	 *
	 * @param id       its id
	 * @param name     its name
	 * @param format   its format tag ("txt", "rec")
	 * @param size     bytes
	 * @param created  ticks since it was created
	 * @param modified ticks since it last changed
	 */
	public record FileEntry(String id, String name, String format, int size, long created, long modified) {
	}

	/**
	 * A transfer in the list (M10).
	 *
	 * @param id       its id
	 * @param outgoing whether this laptop sends it
	 * @param peer     the other laptop's name (as recorded)
	 * @param name     the file's name at the destination
	 * @param format   its format tag
	 * @param size     bytes
	 * @param state    {@link dev.nextech.core.storage.TransferState} ordinal
	 * @param reason   why it failed, ""
	 * @param attempts sends in the current try
	 * @param age      ticks since it started
	 * @param done     ticks since it finished (-1 while sending)
	 * @param file     the stored file's id if it is still on this laptop (incoming), else ""
	 */
	public record TransferEntry(String id, boolean outgoing, String peer, String name, String format, int size, int state, String reason, int attempts,
			long age, long done, String file) {
	}

	/**
	 * The Files application's data (M10).
	 *
	 * @param list      the files, in the order created
	 * @param used      bytes used
	 * @param capacity  bytes of storage
	 * @param maxFiles  most files
	 * @param transfers transfer records, newest first
	 * @param open      the id of the file this player has open, or ""
	 * @param text      its text (text files)
	 * @param fields    its fields as "key TAB value" (records)
	 */
	public record Files(List<FileEntry> list, int used, int capacity, int maxFiles, List<TransferEntry> transfers, String open, String text,
			List<String> fields) {
		/** No files (a laptop before it loads). */
		public static final Files NONE = new Files(List.of(), 0, 0, 0, List.of(), "", "", List.of());
	}

	/** The payload before M10 (no files). */
	public LaptopScreenPayload(BlockPos pos, boolean open, String hostname, boolean on, long stored, long capacity, long gridIn, long draw,
			String address, String connection, boolean canConfigure, List<Peer> devices, List<Chat> chats, String openChat, List<Line> lines,
			List<Contact> contacts, List<GroupView> group, List<String> log, List<App> apps, List<Note> notes) {
		this(pos, open, hostname, on, stored, capacity, gridIn, draw, address, connection, canConfigure, devices, chats, openChat, lines, contacts, group,
				log, apps, notes, Files.NONE);
	}
	private static final int MAX_STRING = 256;
	/** Most devices listed. */
	public static final int MAX_DEVICES = 32;
	private static final int MAX_LINES = 32;
	/** Most applications listed. */
	public static final int MAX_APPS = 16;

	/**
	 * A reachable endpoint.
	 *
	 * @param id      its device id
	 * @param laptop  whether it is a laptop (else a terminal)
	 * @param name    hostname or description
	 * @param address its address
	 * @param routers routers between the two, 0 in the same network
	 */
	public record Peer(UUID id, boolean laptop, String name, String address, int routers) {
	}

	/** A conversation's kind: with another laptop. */
	public static final int DEVICE = 0;
	/** A conversation's kind: messages from before conversations (unverified senders, read only). */
	public static final int LEGACY = 1;
	/** A conversation's kind: automation alerts (read only). */
	public static final int AUTOMATION = 2;
	/** A conversation's kind: a group (M9.4). */
	public static final int GROUP = 3;
	/** Most conversations sent. */
	public static final int MAX_CHATS = 16;
	/** Most messages of the open conversation sent. */
	public static final int MAX_CHAT_LINES = 100;

	/**
	 * A conversation summary.
	 *
	 * @param key       its id ({@code ConversationId.encode})
	 * @param kind      {@link #DEVICE}, {@link #LEGACY} or {@link #AUTOMATION}
	 * @param name      display name (a hostname: not an identity)
	 * @param tag       short device tag that tells same-named laptops apart, or ""
	 * @param unread    unread messages
	 * @param last      the last message's text
	 * @param lastAge   ticks since it
	 * @param reachable whether the other laptop can be messaged now (device conversations)
	 * @param members   a group's member count (0 otherwise)
	 * @param left      whether this laptop left or was removed from the group
	 */
	public record Chat(String key, int kind, String name, String tag, int unread, String last, long lastAge, boolean reachable, int members,
			boolean left) {
	}

	/** A contact's state: reachable now. */
	public static final int REACHABLE = 0;
	/** A contact's state: the device exists but is not reachable (off, unloaded, another network or dimension). */
	public static final int UNAVAILABLE = 1;
	/** A contact's state: the device no longer exists (removed or orphaned); the contact is kept. */
	public static final int GONE = 2;
	/** Most contacts sent. */
	public static final int MAX_CONTACTS = 32;
	/** Most recipients of a group message (a group's members but this laptop). */
	public static final int MAX_RECIPIENTS = 7;

	/**
	 * A saved contact.
	 *
	 * @param key             its conversation key ({@code dev:<uuid>})
	 * @param name            this laptop's label for it
	 * @param tag             short device tag
	 * @param state           {@link #REACHABLE}, {@link #UNAVAILABLE} or {@link #GONE}
	 * @param hostname        its hostname now if reachable, else ""
	 * @param hasConversation whether this laptop has a conversation with it
	 */
	public record Contact(String key, String name, String tag, int state, String hostname, boolean hasConversation) {
	}

	/**
	 * A message of the open conversation.
	 *
	 * @param id       its number
	 * @param outgoing whether this laptop sent it
	 * @param text     text
	 * @param age      ticks since it was sent or received
	 * @param status   {@code MessageStatus} ordinal
	 * @param reason   why it failed, or ""
	 * @param author   historical sender (legacy) or automation tag, display only, or ""
	 * @param expiresIn for a waiting message, ticks until it expires; else 0
	 * @param deliveries for an outgoing group message, each recipient's state (M9.4)
	 * @param event     {@code ChatMessage.TEXT} or a group event kind
	 */
	public record Line(long id, boolean outgoing, String text, long age, int status, String reason, String author, long expiresIn,
			List<Recipient> deliveries, int event) {
	}

	/**
	 * One recipient's delivery of an outgoing group message.
	 *
	 * @param key    the recipient's conversation key ({@code dev:<uuid>})
	 * @param status {@code MessageStatus} ordinal
	 * @param reason why it waits, failed or expired, or ""
	 */
	public record Recipient(String key, int status, String reason) {
	}

	/**
	 * The open group (M9.4).
	 *
	 * @param name    its name
	 * @param mine    whether this laptop owns it
	 * @param left    whether this laptop left or was removed
	 * @param members its members, owner first
	 */
	public record GroupView(String name, boolean mine, boolean left, List<Member> members) {
	}

	/**
	 * A group member.
	 *
	 * @param key       {@code dev:<uuid>}
	 * @param name      a contact's label, the hostname when reachable, else "laptop-" and the tag
	 * @param tag       short device tag
	 * @param owner     whether it owns the group
	 * @param me        whether it is this laptop
	 * @param reachable whether it is reachable now
	 */
	public record Member(String key, String name, String tag, boolean owner, boolean me, boolean reachable) {
	}

	/**
	 * A laptop application.
	 *
	 * @param id    its id
	 * @param title its name on the desktop and taskbar
	 * @param icon  its icon: a sprite id, an item id, or "" (see {@link dev.nextech.mod.laptop.LaptopApp#icon})
	 */
	public record App(String id, String title, String icon) {
	}

	/**
	 * A notification as this player sees it.
	 *
	 * @param id        its id (larger is newer)
	 * @param app       the source application's desktop id
	 * @param title     title
	 * @param body      text
	 * @param important whether it is important
	 * @param age       ticks since it was created
	 * @param read      whether this player read it
	 * @param toast     whether this player's preferences let it pop up as a toast
	 * @param target    what to open in the application (a conversation key for Messages), or ""
	 */
	public record Note(int id, String app, String title, String body, boolean important, long age, boolean read, boolean toast, String target) {
	}

	/** Most notifications sent. */
	public static final int MAX_NOTES = 16;

	/** Payload type id. */
	public static final Type<LaptopScreenPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("nextech", "laptop_screen"));
	/** Stream codec. */
	public static final StreamCodec<FriendlyByteBuf, LaptopScreenPayload> CODEC =
			CustomPacketPayload.codec(LaptopScreenPayload::write, LaptopScreenPayload::read);

	private void write(FriendlyByteBuf buf) {
		buf.writeBlockPos(pos);
		buf.writeBoolean(open);
		utf(buf, hostname);
		buf.writeBoolean(on);
		buf.writeVarLong(stored);
		buf.writeVarLong(capacity);
		buf.writeVarLong(gridIn);
		buf.writeVarLong(draw);
		utf(buf, address);
		utf(buf, connection);
		buf.writeBoolean(canConfigure);
		list(buf, devices, MAX_DEVICES, (b, p) -> {
			b.writeUUID(p.id());
			b.writeBoolean(p.laptop());
			utf(b, p.name());
			utf(b, p.address());
			b.writeVarInt(p.routers());
		});
		list(buf, chats.size() > MAX_CHATS ? chats.subList(0, MAX_CHATS) : chats, MAX_CHATS, (b, c) -> {
			b.writeUtf(c.key().length() > 64 ? "" : c.key(), 64);
			b.writeVarInt(c.kind());
			utf(b, c.name());
			b.writeUtf(c.tag().length() > 16 ? "" : c.tag(), 16);
			b.writeVarInt(c.unread());
			utf(b, c.last());
			b.writeVarLong(c.lastAge());
			b.writeBoolean(c.reachable());
			b.writeVarInt(c.members());
			b.writeBoolean(c.left());
		});
		b0(buf, openChat);
		list(buf, lines, MAX_CHAT_LINES, (b, l) -> {
			b.writeVarLong(l.id());
			b.writeBoolean(l.outgoing());
			utf(b, l.text());
			b.writeVarLong(l.age());
			b.writeVarInt(l.status());
			utf(b, l.reason());
			utf(b, l.author());
			b.writeVarLong(Math.max(0, l.expiresIn()));
			list(b, l.deliveries(), MAX_RECIPIENTS, (bb, r) -> {
				bb.writeUtf(r.key().length() > 64 ? "" : r.key(), 64);
				bb.writeVarInt(r.status());
				utf(bb, r.reason());
			});
			b.writeVarInt(l.event());
		});
		list(buf, contacts, MAX_CONTACTS, (b, c) -> {
			b.writeUtf(c.key().length() > 64 ? "" : c.key(), 64);
			utf(b, c.name());
			b.writeUtf(c.tag().length() > 16 ? "" : c.tag(), 16);
			b.writeVarInt(c.state());
			utf(b, c.hostname());
			b.writeBoolean(c.hasConversation());
		});
		list(buf, group, 1, (b, g) -> {
			utf(b, g.name());
			b.writeBoolean(g.mine());
			b.writeBoolean(g.left());
			list(b, g.members(), MAX_RECIPIENTS + 1, (bb, m) -> {
				bb.writeUtf(m.key().length() > 64 ? "" : m.key(), 64);
				utf(bb, m.name());
				bb.writeUtf(m.tag().length() > 16 ? "" : m.tag(), 16);
				bb.writeBoolean(m.owner());
				bb.writeBoolean(m.me());
				bb.writeBoolean(m.reachable());
			});
		});
		list(buf, log, MAX_LINES, LaptopScreenPayload::utf);
		list(buf, apps, MAX_APPS, (b, a) -> {
			b.writeUtf(a.id(), 64);
			utf(b, a.title());
			b.writeUtf(a.icon().length() > 64 ? "" : a.icon(), 64);
		});
		list(buf, notes.size() > MAX_NOTES ? notes.subList(0, MAX_NOTES) : notes, MAX_NOTES, (b, n) -> {
			b.writeVarInt(n.id());
			b.writeUtf(n.app().length() > 64 ? "" : n.app(), 64);
			utf(b, n.title());
			utf(b, n.body());
			b.writeBoolean(n.important());
			b.writeVarLong(n.age());
			b.writeBoolean(n.read());
			b.writeBoolean(n.toast());
			b.writeUtf(n.target().length() > 64 ? "" : n.target(), 64);
		});
		list(buf, files.list(), MAX_FILES, (b, f) -> {
			b0(b, f.id());
			b.writeUtf(f.name(), 64);
			b.writeUtf(f.format(), 8);
			b.writeVarInt(f.size());
			b.writeVarLong(f.created());
			b.writeVarLong(f.modified());
		});
		buf.writeVarInt(files.used());
		buf.writeVarInt(files.capacity());
		buf.writeVarInt(files.maxFiles());
		list(buf, files.transfers(), MAX_TRANSFERS, (b, t) -> {
			b0(b, t.id());
			b.writeBoolean(t.outgoing());
			utf(b, t.peer());
			b.writeUtf(t.name(), 64);
			b.writeUtf(t.format(), 8);
			b.writeVarInt(t.size());
			b.writeVarInt(t.state());
			utf(b, t.reason());
			b.writeVarInt(t.attempts());
			b.writeVarLong(t.age());
			b.writeVarLong(t.done());
			b0(b, t.file());
		});
		b0(buf, files.open());
		buf.writeUtf(files.text().length() > MAX_FILE_TEXT ? files.text().substring(0, MAX_FILE_TEXT) : files.text(), MAX_FILE_TEXT);
		list(buf, files.fields(), dev.nextech.core.storage.StoredFile.MAX_FIELDS, LaptopScreenPayload::utf);
	}

	private static LaptopScreenPayload read(FriendlyByteBuf buf) {
		return new LaptopScreenPayload(buf.readBlockPos(), buf.readBoolean(), buf.readUtf(MAX_STRING), buf.readBoolean(), buf.readVarLong(),
				buf.readVarLong(), buf.readVarLong(), buf.readVarLong(), buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING), buf.readBoolean(),
				read(buf, MAX_DEVICES, b -> new Peer(b.readUUID(), b.readBoolean(), b.readUtf(MAX_STRING), b.readUtf(MAX_STRING), b.readVarInt())),
				read(buf, MAX_CHATS, b -> new Chat(b.readUtf(64), b.readVarInt(), b.readUtf(MAX_STRING), b.readUtf(16), Math.max(0, b.readVarInt()),
						b.readUtf(MAX_STRING), Math.max(0, b.readVarLong()), b.readBoolean(), Math.max(0, b.readVarInt()), b.readBoolean())),
				buf.readUtf(64),
				read(buf, MAX_CHAT_LINES, b -> new Line(b.readVarLong(), b.readBoolean(), b.readUtf(MAX_STRING), Math.max(0, b.readVarLong()),
						b.readVarInt(), b.readUtf(MAX_STRING), b.readUtf(MAX_STRING), Math.max(0, b.readVarLong()),
						read(b, MAX_RECIPIENTS, bb -> new Recipient(bb.readUtf(64), bb.readVarInt(), bb.readUtf(MAX_STRING))), b.readVarInt())),
				read(buf, MAX_CONTACTS, b -> new Contact(b.readUtf(64), b.readUtf(MAX_STRING), b.readUtf(16), b.readVarInt(), b.readUtf(MAX_STRING),
						b.readBoolean())),
				read(buf, 1, b -> new GroupView(b.readUtf(MAX_STRING), b.readBoolean(), b.readBoolean(), read(b, MAX_RECIPIENTS + 1,
						bb -> new Member(bb.readUtf(64), bb.readUtf(MAX_STRING), bb.readUtf(16), bb.readBoolean(), bb.readBoolean(), bb.readBoolean())))),
				read(buf, MAX_LINES, b -> b.readUtf(MAX_STRING)),
				read(buf, MAX_APPS, b -> new App(b.readUtf(64), b.readUtf(MAX_STRING), b.readUtf(64))),
				read(buf, MAX_NOTES, b -> new Note(b.readVarInt(), b.readUtf(64), b.readUtf(MAX_STRING), b.readUtf(MAX_STRING), b.readBoolean(),
						Math.max(0, b.readVarLong()), b.readBoolean(), b.readBoolean(), b.readUtf(64))),
				new Files(read(buf, MAX_FILES, b -> new FileEntry(b.readUtf(64), b.readUtf(64), b.readUtf(8), Math.max(0, b.readVarInt()),
						Math.max(0, b.readVarLong()), Math.max(0, b.readVarLong()))), Math.max(0, buf.readVarInt()), Math.max(0, buf.readVarInt()),
						Math.max(0, buf.readVarInt()),
						read(buf, MAX_TRANSFERS, b -> new TransferEntry(b.readUtf(64), b.readBoolean(), b.readUtf(MAX_STRING), b.readUtf(64), b.readUtf(8),
								Math.max(0, b.readVarInt()), b.readVarInt(), b.readUtf(MAX_STRING), Math.max(0, b.readVarInt()), Math.max(0, b.readVarLong()),
								b.readVarLong(), b.readUtf(64))),
						buf.readUtf(64), buf.readUtf(MAX_FILE_TEXT), read(buf, dev.nextech.core.storage.StoredFile.MAX_FIELDS, b -> b.readUtf(MAX_STRING))));
	}

	private static void b0(FriendlyByteBuf buf, String s) {
		buf.writeUtf(s.length() > 64 ? "" : s, 64);
	}

	private static void utf(FriendlyByteBuf buf, String s) {
		buf.writeUtf(s.length() > MAX_STRING ? s.substring(0, MAX_STRING) : s, MAX_STRING);
	}

	private static <T> void list(FriendlyByteBuf buf, List<T> items, int max, BiConsumer<FriendlyByteBuf, T> writer) {
		int n = Math.min(items.size(), max);
		buf.writeVarInt(n);
		// keep the newest entries when truncating
		for (T item : items.subList(items.size() - n, items.size())) {
			writer.accept(buf, item);
		}
	}

	private static <T> List<T> read(FriendlyByteBuf buf, int max, Function<FriendlyByteBuf, T> reader) {
		int n = buf.readVarInt();
		if (n < 0 || n > max) {
			throw new IllegalArgumentException("Too many entries in laptop screen: " + n);
		}
		List<T> out = new ArrayList<>(n);
		for (int i = 0; i < n; i++) {
			out.add(reader.apply(buf));
		}
		return List.copyOf(out);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
