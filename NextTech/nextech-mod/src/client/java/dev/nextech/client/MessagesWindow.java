package dev.nextech.client;

import dev.nextech.core.messaging.ConversationId;
import dev.nextech.core.messaging.ConversationStore;
import dev.nextech.core.messaging.MessageStatus;
import dev.nextech.mod.content.network.LaptopState;
import dev.nextech.mod.sync.LaptopActionPayload;
import dev.nextech.mod.sync.LaptopActionPayload.Action;
import dev.nextech.mod.sync.LaptopScreenPayload;
import dev.nextech.mod.sync.LaptopScreenPayload.Chat;
import dev.nextech.mod.sync.LaptopScreenPayload.Line;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The built-in Messages application: the laptop's conversations and contacts. Views: the list
 * (newest first, unread counts, whether the other laptop is reachable), one conversation (its
 * messages with their state: sending, delivered, failed with the reason and a Retry button; a reply
 * box), "People" (the saved contacts, reachable or not, then the reachable laptops not saved: Chat,
 * Save, Edit) and a contact's page (rename, remove). A contact is a device: its name here is this
 * laptop's own label, shown with the device tag. Everything shown is the server's; this window only chooses which
 * conversation the server sends ({@code OPEN_CHAT}, also on every refresh) and sends requests.
 * The open conversation and the unsent text are transient: dropped when the window closes.
 */
final class MessagesWindow implements WindowContent {
	private static final int ROW = 13;

	private enum View {
		LIST, CHAT, PEOPLE, EDIT, NEW_GROUP, GROUP, DELIVERY
	}

	/** Rows the name box takes at the top of the group views. */
	private static final int BOX_ROWS = 2;
	/** Rows above the candidates in the new-group view: the name box and a heading. */
	private static final int PICK_ROWS = BOX_ROWS + 1;

	/** A line of the People view. */
	private record Person(@Nullable LaptopScreenPayload.Contact contact, LaptopScreenPayload.@Nullable Peer peer, String heading) {
	}

	private final LaptopHost host;
	private View view = View.LIST;
	private String key = "";
	private String draft = "";
	/** Rows scrolled: from the top in the lists, from the newest message in a conversation. */
	private int scroll;
	private int rows = 6;
	private Rect area = new Rect(0, 0, 0, 0);
	private final List<Button> rowButtons = new ArrayList<>();
	/** The second button of a People row (Save or Edit), left of the first. */
	private final List<Button> rowButtons2 = new ArrayList<>();
	private @Nullable EditBox nameBox;
	private @Nullable Button renameContact;
	private @Nullable Button removeContact;
	private String typedName = "";
	/** Group views (M9.4): the picked members, the typed group name, the message whose deliveries are shown. */
	private final java.util.LinkedHashSet<UUID> picked = new java.util.LinkedHashSet<>();
	private String typedGroup = "";
	private long detail;
	private boolean awaitingGroup;
	private java.util.Set<String> groupsBefore = java.util.Set.of();
	private @Nullable EditBox groupBox;
	private @Nullable Button groupAction;
	private @Nullable Button newGroup;
	private @Nullable Button groupButton;
	private @Nullable Button leave;
	private @Nullable Button back;
	private @Nullable Button newChat;
	private @Nullable Button delete;
	private @Nullable EditBox text;
	private @Nullable Button send;

	MessagesWindow(LaptopHost host) {
		this.host = host;
	}

	/** @return the conversation shown, or "" (the server sends its messages) */
	String selection() {
		return view == View.CHAT || view == View.GROUP || view == View.DELIVERY ? key : ""; // the group pages read the open group
	}

	private Optional<LaptopScreenPayload.Contact> contact(String chatKey) {
		return host.data().contacts().stream().filter(c -> c.key().equals(chatKey)).findFirst();
	}

	/** The People view's lines: a heading, the contacts, a heading, the reachable laptops not saved. */
	private List<Person> people() {
		List<Person> out = new ArrayList<>();
		List<LaptopScreenPayload.Contact> contacts = host.data().contacts();
		out.add(new Person(null, null, "Contacts (" + contacts.size() + ")" + (contacts.isEmpty() ? ": none saved yet" : "")));
		contacts.forEach(c -> out.add(new Person(c, null, "")));
		List<LaptopScreenPayload.Peer> nearby = laptops().stream()
				.filter(p -> contact(ConversationId.device(p.id()).encode()).isEmpty()).toList();
		out.add(new Person(null, null, "Nearby laptops (" + nearby.size() + ")" + (nearby.isEmpty() ? ": none reachable that is not saved" : "")));
		nearby.forEach(p -> out.add(new Person(null, p, "")));
		return out;
	}

	/** Shows a conversation (from a notification); an unknown key shows the list. */
	void open(String chat) {
		if (ConversationId.decode(chat).isPresent()) {
			show(View.CHAT, chat);
		}
	}

	private void show(View next, String chat) {
		view = next;
		key = next == View.CHAT || next == View.EDIT || next == View.GROUP || next == View.DELIVERY ? chat : "";
		if (next == View.NEW_GROUP) {
			picked.clear();
			typedGroup = "";
		}
		if (next == View.GROUP) {
			typedGroup = groupView().map(LaptopScreenPayload.GroupView::name).orElse("");
		}
		if ((next == View.NEW_GROUP || next == View.GROUP) && groupBox != null) {
			groupBox.setValue(typedGroup);
		}
		if (next == View.EDIT) {
			typedName = contact(chat).map(LaptopScreenPayload.Contact::name).orElse("");
			if (nameBox != null) {
				nameBox.setValue(typedName);
			}
		}
		scroll = 0;
		boolean showsChat = next == View.CHAT || next == View.GROUP || next == View.DELIVERY;
		host.act(new LaptopActionPayload(host.data().pos(), Action.OPEN_CHAT, Optional.empty(), 0, showsChat ? key : ""));
		refresh();
	}

	@Override
	public void init(Rect r) {
		area = r;
		Font font = host.font();
		rowButtons.clear();
		rowButtons2.clear();
		rows = Math.max(1, (r.height() - 16 - 36) / ROW);
		for (int i = 0; i < Math.max(rows, (r.height() - 16 - 12) / ROW); i++) {
			int row = i;
			rowButtons.add(host.add(Button.builder(Component.literal("Open"), b -> pressRow(row))
					.bounds(r.x1() - 40, r.y0() + 15 + i * ROW, 40, 12).build()));
			rowButtons2.add(host.add(Button.builder(Component.literal("Save"), b -> pressRow2(row))
					.bounds(r.x1() - 82, r.y0() + 15 + i * ROW, 40, 12).build()));
		}
		nameBox = host.add(new EditBox(font, r.x0() + 70, r.y0() + 52, 150, 16, Component.literal("Contact name")));
		nameBox.setMaxLength(dev.nextech.core.messaging.ContactBook.MAX_NAME);
		nameBox.setValue(typedName);
		nameBox.setResponder(v -> typedName = v);
		renameContact = host.add(Button.builder(Component.literal("Rename"), b -> ConversationId.decode(key).flatMap(ConversationId::device)
				.ifPresent(d -> host.act(new LaptopActionPayload(host.data().pos(), Action.RENAME_CONTACT, Optional.of(d), 0, typedName))))
				.bounds(r.x0() + 224, r.y0() + 52, 56, 16).build());
		removeContact = host.add(Button.builder(Component.literal("Remove"), b -> {
			ConversationId.decode(key).flatMap(ConversationId::device)
					.ifPresent(d -> host.act(new LaptopActionPayload(host.data().pos(), Action.REMOVE_CONTACT, Optional.of(d), 0, "")));
			show(View.PEOPLE, "");
		}).bounds(r.x0() + 284, r.y0() + 52, 56, 16).build());
		back = host.add(Button.builder(Component.literal("◄ Back"), b -> {
			switch (view) {
				case EDIT, NEW_GROUP -> show(View.PEOPLE, "");
				case GROUP, DELIVERY -> show(View.CHAT, key);
				default -> show(View.LIST, "");
			}
		}).bounds(r.x0(), r.y0() - 1, 44, 13).build());
		groupBox = host.add(new EditBox(font, r.x0() + 70, r.y0() + 15, 150, 16, Component.literal("Group name")));
		groupBox.setMaxLength(dev.nextech.core.messaging.Group.MAX_NAME);
		groupBox.setValue(typedGroup);
		groupBox.setResponder(v -> typedGroup = v);
		groupAction = host.add(Button.builder(Component.literal("Create"), b -> {
			if (view == View.NEW_GROUP) {
				StringBuilder ids = new StringBuilder();
				picked.forEach(u -> ids.append(ids.isEmpty() ? "" : " ").append(u));
				groupsBefore = chats().stream().filter(c -> c.kind() == LaptopScreenPayload.GROUP).map(Chat::key)
						.collect(java.util.stream.Collectors.toSet());
				awaitingGroup = true;
				host.act(new LaptopActionPayload(host.data().pos(), Action.GROUP_CREATE, Optional.empty(), 0, typedGroup + "\n" + ids));
				show(View.LIST, "");
			} else if (view == View.GROUP) {
				host.act(new LaptopActionPayload(host.data().pos(), Action.GROUP_RENAME, Optional.empty(), 0, key + "\n" + typedGroup));
			}
		}).bounds(r.x0() + 224, r.y0() + 15, 56, 16).build());
		newGroup = host.add(Button.builder(Component.literal("New group"), b -> show(View.NEW_GROUP, "")).bounds(r.x1() - 64, r.y0() - 1, 64, 13).build());
		groupButton = host.add(Button.builder(Component.literal("Group"), b -> show(View.GROUP, key)).bounds(r.x1() - 44, r.y0() - 1, 44, 13).build());
		leave = host.add(Button.builder(Component.literal("Leave"), b -> {
			host.act(new LaptopActionPayload(host.data().pos(), Action.GROUP_LEAVE, Optional.empty(), 0, key));
			show(View.CHAT, key);
		}).bounds(r.x1() - 44, r.y0() - 1, 44, 13).build());
		newChat = host.add(Button.builder(Component.literal("People"), b -> show(View.PEOPLE, "")).bounds(r.x1() - 46, r.y0() - 1, 46, 13).build());
		delete = host.add(Button.builder(Component.literal("Delete"), b -> {
			host.act(new LaptopActionPayload(host.data().pos(), Action.DELETE_CHAT, Optional.empty(), 0, key));
			show(View.LIST, "");
		}).bounds(r.x1() - 44, r.y0() - 1, 44, 13).build());
		int row = r.y1() - 32;
		text = host.add(new EditBox(font, r.x0(), row, r.width() - 50, 16, Component.literal("Message")));
		text.setMaxLength(LaptopState.MAX_TEXT);
		text.setValue(draft);
		text.setHint(Component.literal("Type a message"));
		text.setResponder(v -> draft = v);
		send = host.add(Button.builder(Component.literal("Send"), b -> {
			Optional<UUID> to = ConversationId.decode(key).flatMap(ConversationId::device);
			if (isGroup() && !draft.isBlank()) {
				host.act(new LaptopActionPayload(host.data().pos(), Action.GROUP_MESSAGE, Optional.empty(), 0, key + "\n" + draft));
				text.setValue("");
				scroll = 0;
			} else if (to.isPresent() && !draft.isBlank()) {
				host.act(new LaptopActionPayload(host.data().pos(), Action.MESSAGE, to, 0, draft));
				text.setValue("");
				scroll = 0;
			}
		}).bounds(r.x1() - 46, row, 46, 16).build());
	}

	@Override
	public void detach() {
		rowButtons.clear();
		rowButtons2.clear();
		nameBox = null;
		renameContact = null;
		removeContact = null;
		groupBox = null;
		groupAction = null;
		newGroup = null;
		groupButton = null;
		leave = null;
		back = null;
		newChat = null;
		delete = null;
		text = null;
		send = null;
	}

	@Override
	public void dispose() {
		draft = "";
		typedName = "";
		typedGroup = "";
		picked.clear();
		awaitingGroup = false;
		view = View.LIST;
		key = "";
		scroll = 0;
	}

	private List<Chat> chats() {
		return host.data().chats();
	}

	private Optional<Chat> chat() {
		return chats().stream().filter(c -> c.key().equals(key)).findFirst();
	}

	private List<LaptopScreenPayload.Peer> laptops() {
		return host.data().devices().stream().filter(LaptopScreenPayload.Peer::laptop).toList();
	}

	/** The messages shown, oldest first (only once the server sends this conversation's). */
	private List<Line> lines() {
		return host.data().openChat().equals(key) ? host.data().lines() : List.of();
	}

	/** The lines visible now in a conversation, oldest first, with how many newer are hidden by scrolling. */
	private List<Line> visibleLines() {
		List<Line> all = lines();
		int end = Math.max(0, all.size() - scroll);
		int start = Math.max(0, end - rows);
		return all.subList(start, end);
	}

	private boolean isGroup() {
		return key.startsWith("grp:");
	}

	private Optional<LaptopScreenPayload.GroupView> groupView() {
		return host.data().openChat().equals(key) && isGroup() ? host.data().group().stream().findFirst() : Optional.empty();
	}

	/** A laptop the group views may offer: a contact that still exists, or a reachable laptop. */
	private record Candidate(UUID device, String name, String tag) {
	}

	private List<Candidate> candidates() {
		List<Candidate> out = new ArrayList<>();
		java.util.Set<UUID> seen = new java.util.HashSet<>();
		java.util.Set<String> members = groupView().map(g -> g.members().stream().map(LaptopScreenPayload.Member::key)
				.collect(java.util.stream.Collectors.toSet())).orElse(java.util.Set.of());
		for (LaptopScreenPayload.Contact c : host.data().contacts()) {
			Optional<UUID> d = ConversationId.decode(c.key()).flatMap(ConversationId::device);
			if (d.isPresent() && c.state() != LaptopScreenPayload.GONE && !members.contains(c.key()) && seen.add(d.get())) {
				out.add(new Candidate(d.get(), "★ " + c.name(), c.tag()));
			}
		}
		for (LaptopScreenPayload.Peer p : laptops()) {
			if (!members.contains(ConversationId.device(p.id()).encode()) && seen.add(p.id())) {
				out.add(new Candidate(p.id(), p.name(), p.id().toString().substring(0, 6)));
			}
		}
		return out;
	}

	/** A recipient's or member's name in the group views. */
	private String memberName(String deviceKey) {
		return groupView().flatMap(g -> g.members().stream().filter(m -> m.key().equals(deviceKey)).findFirst()).map(LaptopScreenPayload.Member::name)
				.or(() -> contact(deviceKey).map(c -> "★ " + c.name())).orElse("laptop-" + (deviceKey.length() > 10 ? deviceKey.substring(4, 10) : "?"));
	}

	/** The GROUP view's rows: members, then (for the owner) laptops that can be added. */
	private record GroupRow(LaptopScreenPayload.@Nullable Member member, @Nullable Candidate candidate, String heading) {
	}

	private List<GroupRow> groupRows() {
		List<GroupRow> out = new ArrayList<>();
		Optional<LaptopScreenPayload.GroupView> g = groupView();
		if (g.isEmpty()) {
			return out;
		}
		out.add(new GroupRow(null, null, "Members (" + g.get().members().size() + " of " + dev.nextech.core.messaging.Group.MAX_MEMBERS + ")"));
		g.get().members().forEach(m -> out.add(new GroupRow(m, null, "")));
		if (g.get().mine() && !g.get().left() && g.get().members().size() < dev.nextech.core.messaging.Group.MAX_MEMBERS) {
			out.add(new GroupRow(null, null, "Add: a contact or a reachable laptop"));
			candidates().forEach(c -> out.add(new GroupRow(null, c, "")));
		}
		return out;
	}

	private Optional<Line> detailLine() {
		return lines().stream().filter(l -> l.outgoing() && l.id() == detail).findFirst();
	}

	private boolean reachable(String chatKey) {
		Optional<UUID> id = ConversationId.decode(chatKey).flatMap(ConversationId::device);
		return id.isPresent() && laptops().stream().anyMatch(p -> p.id().equals(id.get()));
	}

	private void pressRow(int row) {
		switch (view) {
			case LIST -> {
				List<Chat> chats = chats();
				if (scroll + row < chats.size()) {
					show(View.CHAT, chats.get(scroll + row).key());
				}
			}
			case PEOPLE -> {
				List<Person> people = people();
				if (scroll + row < people.size()) {
					Person p = people.get(scroll + row);
					if (p.contact() != null) {
						show(View.CHAT, p.contact().key());
					} else if (p.peer() != null) {
						show(View.CHAT, ConversationId.device(p.peer().id()).encode());
					}
				}
			}
			case EDIT -> {
			}
			case NEW_GROUP -> {
				List<Candidate> c = candidates();
				int index = scroll + row - PICK_ROWS;
				if (index >= 0 && index < c.size()) {
					UUID d = c.get(index).device();
					if (!picked.remove(d) && picked.size() < dev.nextech.core.messaging.Group.MAX_MEMBERS - 1) {
						picked.add(d);
					}
					refresh();
				}
			}
			case GROUP -> {
				List<GroupRow> rowsNow = groupRows();
				int index = scroll + row - BOX_ROWS;
				if (index >= 0 && index < rowsNow.size()) {
					GroupRow gr = rowsNow.get(index);
					if (gr.member() != null) {
						ConversationId.decode(gr.member().key()).flatMap(ConversationId::device).ifPresent(d ->
								host.act(new LaptopActionPayload(host.data().pos(), Action.GROUP_REMOVE, Optional.of(d), 0, key)));
					} else if (gr.candidate() != null) {
						host.act(new LaptopActionPayload(host.data().pos(), Action.GROUP_ADD, Optional.of(gr.candidate().device()), 0, key));
					}
				}
			}
			case DELIVERY -> {
				Optional<Line> l = detailLine();
				if (l.isPresent() && scroll + row < l.get().deliveries().size()) {
					LaptopScreenPayload.Recipient rc = l.get().deliveries().get(scroll + row);
					ConversationId.decode(rc.key()).flatMap(ConversationId::device).ifPresent(d ->
							host.act(new LaptopActionPayload(host.data().pos(), Action.RETRY, Optional.of(d), (int) l.get().id(), key)));
				}
			}
			case CHAT -> {
				List<Line> shown = visibleLines();
				if (row < shown.size() && isGroup() && shown.get(row).outgoing() && !shown.get(row).deliveries().isEmpty()) {
					detail = shown.get(row).id();
					show(View.DELIVERY, key);
				} else if (row < shown.size() && shown.get(row).status() == MessageStatus.FAILED.ordinal()) {
					host.act(new LaptopActionPayload(host.data().pos(), Action.RETRY, Optional.empty(), (int) shown.get(row).id(), key));
				}
			}
		}
	}

	/** The People view's second button: Save (a reachable laptop) or Edit (a contact). */
	private void pressRow2(int row) {
		List<Person> people = people();
		if (view != View.PEOPLE || scroll + row >= people.size()) {
			return;
		}
		Person p = people.get(scroll + row);
		if (p.contact() != null) {
			show(View.EDIT, p.contact().key());
		} else if (p.peer() != null) {
			host.act(new LaptopActionPayload(host.data().pos(), Action.ADD_CONTACT, Optional.of(p.peer().id()), 0, ""));
		}
	}

	@Override
	public boolean scroll(double amount) {
		int size = switch (view) {
			case LIST -> chats().size();
			case PEOPLE -> people().size();
			case EDIT -> 0;
			case NEW_GROUP -> candidates().size() + PICK_ROWS;
			case GROUP -> groupRows().size() + BOX_ROWS;
			case DELIVERY -> detailLine().map(l -> l.deliveries().size()).orElse(0);
			case CHAT -> lines().size();
		};
		int fit = view == View.CHAT ? rows : rowButtons.size();
		int step = view == View.CHAT ? (int) Math.signum(amount) : -(int) Math.signum(amount); // a conversation scrolls back in time
		int next = Math.max(0, Math.min(Math.max(0, size - fit), scroll + step));
		boolean moved = next != scroll;
		scroll = next;
		refresh();
		return moved;
	}

	@Override
	public void refresh() {
		if (view == View.CHAT && chat().isEmpty() && !reachable(key) && contact(key).isEmpty() && host.data().openChat().isEmpty()) {
			// deleted elsewhere, or a new conversation whose laptop is gone: back to the list
			view = View.LIST;
			key = "";
		}
		if (host.focused() && view == View.CHAT && chat().map(c -> c.unread() > 0).orElse(false)) {
			host.act(new LaptopActionPayload(host.data().pos(), Action.OPEN_CHAT, Optional.empty(), 0, key)); // read while shown
		}
		if (view == View.EDIT && contact(key).isEmpty()) {
			view = View.PEOPLE; // removed (here or by someone else at this laptop)
			key = "";
		}
		if (awaitingGroup) { // a group was just created: open it once it shows
			Optional<Chat> created = chats().stream().filter(c -> c.kind() == LaptopScreenPayload.GROUP && !groupsBefore.contains(c.key())).findFirst();
			if (created.isPresent()) {
				awaitingGroup = false;
				show(View.CHAT, created.get().key());
				return;
			}
		}
		if (back == null || newChat == null || delete == null || text == null || send == null || nameBox == null || renameContact == null
				|| removeContact == null || groupBox == null || groupAction == null || newGroup == null || groupButton == null || leave == null) {
			return;
		}
		Optional<LaptopScreenPayload.GroupView> gv = groupView();
		boolean member = gv.map(g -> !g.left()).orElse(false);
		boolean owner = gv.map(g -> g.mine() && !g.left()).orElse(false);
		groupBox.visible = view == View.NEW_GROUP || view == View.GROUP && owner;
		groupAction.visible = groupBox.visible;
		groupAction.setMessage(Component.literal(view == View.NEW_GROUP ? "Create" : "Rename"));
		groupAction.active = view != View.NEW_GROUP || !picked.isEmpty() && !typedGroup.isBlank();
		newGroup.visible = view == View.PEOPLE;
		groupButton.visible = view == View.CHAT && isGroup();
		leave.visible = view == View.GROUP && member && !owner;
		nameBox.visible = view == View.EDIT;
		renameContact.visible = view == View.EDIT;
		removeContact.visible = view == View.EDIT;
		back.visible = view != View.LIST;
		newChat.visible = view == View.LIST;
		delete.visible = view == View.CHAT && chat().isPresent() && (!isGroup() || chat().map(Chat::left).orElse(false));
		boolean replyable = view == View.CHAT && ConversationId.decode(key).map(ConversationId::replyable).orElse(false);
		text.visible = replyable;
		send.visible = replyable;
		boolean queueable = contact(key).map(c -> c.state() == LaptopScreenPayload.UNAVAILABLE).orElse(false);
		boolean alone = gv.map(g -> g.members().size() < 2).orElse(false);
		send.active = isGroup() ? member && !alone : reachable(key) || queueable;
		text.setHint(Component.literal(isGroup() ? (!member ? "You are no longer in this group" : alone ? "Nobody else is in the group: add a laptop"
				: "Message the group")
				: reachable(key) ? "Type a message" : queueable ? "Not reachable now: it will be queued" : "Not reachable now: cannot send"));
		List<Person> people = view == View.PEOPLE ? people() : List.of();
		for (int i = 0; i < rowButtons.size(); i++) {
			Button b = rowButtons.get(i);
			Button b2 = rowButtons2.get(i);
			b.visible = false;
			b2.visible = false;
			if (view == View.PEOPLE && scroll + i < people.size()) {
				Person p = people.get(scroll + i);
				if (p.contact() != null) {
					b.visible = true;
					b.setMessage(Component.literal("Chat"));
					b.active = p.contact().state() != LaptopScreenPayload.GONE || p.contact().hasConversation(); // unavailable: messages queue
					b2.visible = true;
					b2.setMessage(Component.literal("Edit"));
					b2.active = true;
				} else if (p.peer() != null) {
					b.visible = true;
					b.setMessage(Component.literal("Chat"));
					b.active = true;
					b2.visible = true;
					b2.setMessage(Component.literal("Save"));
					b2.active = true;
				}
				continue;
			}
			switch (view) {
				case LIST -> {
					if (scroll + i < chats().size()) {
						b.visible = true;
						b.setMessage(Component.literal("Open"));
						b.active = true;
					}
				}
				case PEOPLE, EDIT -> {
				}
				case NEW_GROUP -> {
					List<Candidate> c = candidates();
					int index = scroll + i - PICK_ROWS;
					if (index >= 0 && index < c.size()) {
						b.visible = true;
						boolean on = picked.contains(c.get(index).device());
						b.setMessage(Component.literal(on ? "✔ In" : "Pick"));
						b.active = on || picked.size() < dev.nextech.core.messaging.Group.MAX_MEMBERS - 1;
					}
				}
				case GROUP -> {
					List<GroupRow> rowsNow = groupRows();
					int index = scroll + i - BOX_ROWS;
					if (index >= 0 && index < rowsNow.size() && owner) {
						GroupRow gr = rowsNow.get(index);
						if (gr.member() != null && !gr.member().owner()) {
							b.visible = true;
							b.setMessage(Component.literal("Remove"));
							b.active = true;
						} else if (gr.candidate() != null) {
							b.visible = true;
							b.setMessage(Component.literal("Add"));
							b.active = true;
						}
					}
				}
				case DELIVERY -> {
					Optional<Line> l = detailLine();
					if (l.isPresent() && scroll + i < l.get().deliveries().size() && member
							&& l.get().deliveries().get(scroll + i).status() == MessageStatus.FAILED.ordinal()) {
						b.visible = true;
						b.setMessage(Component.literal("Retry"));
						b.active = true;
					}
				}
				case CHAT -> {
					List<Line> shown = visibleLines();
					if (i < rows && i < shown.size() && isGroup() && shown.get(i).outgoing() && !shown.get(i).deliveries().isEmpty()) {
						b.visible = true;
						b.setMessage(Component.literal("Info"));
						b.active = true;
					} else if (i < rows && i < shown.size() && shown.get(i).status() == MessageStatus.FAILED.ordinal()) {
						b.visible = true;
						b.setMessage(Component.literal("Retry"));
						b.active = reachable(key) || contact(key).map(c -> c.state() == LaptopScreenPayload.UNAVAILABLE).orElse(false);
					}
				}
			}
		}
	}

	@Override
	public String title() {
		return switch (view) {
			case LIST -> null;
			case PEOPLE -> "Messages: people";
			case EDIT -> "Messages: contact " + contact(key).map(c -> c.name() + " [" + c.tag() + "]").orElse("");
			case NEW_GROUP -> "Messages: new group";
			case GROUP -> "Messages: group " + groupView().map(LaptopScreenPayload.GroupView::name).orElse("");
			case DELIVERY -> "Messages: delivery of a group message";
			case CHAT -> "Messages: " + chat().map(c -> displayName(c) + (c.tag().isEmpty() ? "" : " [" + c.tag() + "]"))
					.orElseGet(() -> ConversationId.decode(key).flatMap(ConversationId::device)
							.flatMap(id -> laptops().stream().filter(p -> p.id().equals(id)).findFirst()).map(LaptopScreenPayload.Peer::name)
							.orElse("conversation"));
		};
	}

	@Override
	public void render(GuiGraphics g, Rect r) {
		switch (view) {
			case LIST -> renderList(g, r);
			case PEOPLE -> renderPeople(g, r);
			case EDIT -> renderEdit(g, r);
			case NEW_GROUP -> renderNewGroup(g, r);
			case GROUP -> renderGroup(g, r);
			case DELIVERY -> renderDelivery(g, r);
			case CHAT -> renderChat(g, r);
		}
	}

	private void renderList(GuiGraphics g, Rect r) {
		Font font = host.font();
		List<Chat> chats = chats();
		int unread = chats.stream().mapToInt(Chat::unread).sum();
		g.drawString(font, "Conversations (" + chats.size() + ")" + (unread > 0 ? ", " + unread + " unread" : ""), r.x0(), r.y0() + 2,
				unread > 0 ? LaptopScreen.AMBER : LaptopScreen.DIM, false);
		if (chats.isEmpty()) {
			g.drawString(font, "No conversations yet. New starts one with a reachable laptop.", r.x0(), r.y0() + 18, LaptopScreen.TEXT, false);
		}
		for (int i = 0; i < rowButtons.size() && scroll + i < chats.size(); i++) {
			Chat c = chats.get(scroll + i);
			int y = r.y0() + 17 + i * ROW;
			int x = r.x0();
			if (c.unread() > 0) {
				g.drawString(font, String.valueOf(Math.min(99, c.unread())), x, y, LaptopScreen.AMBER, false);
			}
			x += 14;
			String name = switch (c.kind()) {
				case LaptopScreenPayload.LEGACY -> c.name() + " (senders unverified)";
				case LaptopScreenPayload.AUTOMATION -> "Automation";
				case LaptopScreenPayload.GROUP -> "◆ " + c.name() + " (" + c.members() + ")" + (c.left() ? " (left)" : "");
				default -> displayName(c);
			};
			g.drawString(font, font.plainSubstrByWidth(name, 150), x, y, c.unread() > 0 ? LaptopScreen.TEXT : 0xFFC8CEC9, false);
			x += Math.min(150, font.width(name)) + 4;
			if (!c.tag().isEmpty()) {
				g.drawString(font, "[" + c.tag() + "]", x, y, 0xFF6A716D, false);
				x += font.width("[" + c.tag() + "]") + 4;
			}
			if (c.kind() == LaptopScreenPayload.DEVICE) {
				g.drawString(font, c.reachable() ? "●" : "○", x, y, c.reachable() ? LaptopScreen.GREEN : LaptopScreen.DIM, false);
				x += 10;
			}
			int limit = r.x1() - 46;
			if (x < limit) {
				g.drawString(font, font.plainSubstrByWidth(c.last(), limit - x), x, y, LaptopScreen.DIM, false);
			}
		}
		LaptopHost.drawLog(g, font, host.data().log(), r.x0(), r.y1() - 10, 1, r.width());
	}

	/** A device conversation's name: the contact's label (with ★) if saved, else the laptop's hostname. */
	private String displayName(Chat c) {
		return contact(c.key()).map(x -> "★ " + x.name()).orElse(c.name());
	}

	private static String stateText(LaptopScreenPayload.Contact c) {
		return switch (c.state()) {
			case LaptopScreenPayload.REACHABLE -> "● reachable";
			case LaptopScreenPayload.UNAVAILABLE -> "○ unavailable";
			default -> "✖ gone";
		};
	}

	private static int stateColor(LaptopScreenPayload.Contact c) {
		return c.state() == LaptopScreenPayload.REACHABLE ? LaptopScreen.GREEN : c.state() == LaptopScreenPayload.UNAVAILABLE ? LaptopScreen.DIM
				: LaptopScreen.RED;
	}

	private void renderPeople(GuiGraphics g, Rect r) {
		Font font = host.font();
		List<Person> people = people();
		for (int i = 0; i < rowButtons.size() && scroll + i < people.size(); i++) {
			Person p = people.get(scroll + i);
			int y = r.y0() + 17 + i * ROW;
			if (p.contact() != null) {
				LaptopScreenPayload.Contact c = p.contact();
				g.drawString(font, "★ " + font.plainSubstrByWidth(c.name(), 130), r.x0(), y, LaptopScreen.TEXT, false);
				g.drawString(font, "[" + c.tag() + "]", r.x0() + 146, y, 0xFF6A716D, false);
				g.drawString(font, stateText(c), r.x0() + 200, y, stateColor(c), false);
			} else if (p.peer() != null) {
				g.drawString(font, font.plainSubstrByWidth(p.peer().name(), 140), r.x0() + 10, y, LaptopScreen.TEXT, false);
				g.drawString(font, "[" + p.peer().id().toString().substring(0, 6) + "]", r.x0() + 146, y, 0xFF6A716D, false);
				g.drawString(font, p.peer().address(), r.x0() + 200, y, LaptopScreen.CYAN, false);
			} else {
				g.drawString(font, p.heading(), r.x0(), y, LaptopScreen.DIM, false);
			}
		}
		LaptopHost.drawLog(g, font, host.data().log(), r.x0(), r.y1() - 10, 1, r.width());
	}

	private void renderEdit(GuiGraphics g, Rect r) {
		Font font = host.font();
		Optional<LaptopScreenPayload.Contact> c = contact(key);
		if (c.isEmpty()) {
			return;
		}
		int x = r.x0();
		int y = r.y0() + 18;
		LaptopHost.label(g, font, x, y, "Device", "[" + c.get().tag() + "] " + key.substring(4), 0xFF9FD8FF);
		LaptopHost.label(g, font, x, y + 14, "State", stateText(c.get()), stateColor(c.get()));
		g.drawString(font, "Name", x, y + 39, LaptopScreen.DIM, false);
		LaptopHost.label(g, font, x, y + 60, "Hostname", c.get().hostname().isEmpty() ? "(shown when reachable)" : c.get().hostname(),
				c.get().hostname().isEmpty() ? LaptopScreen.DIM : LaptopScreen.TEXT);
		g.drawString(font, "The name is this laptop's own label; the other laptop is not renamed.", x, y + 80, LaptopScreen.DIM, false);
		g.drawString(font, "Removing a contact keeps its conversation.", x, y + 92, LaptopScreen.DIM, false);
		LaptopHost.drawLog(g, font, host.data().log(), x, r.y1() - 10, 1, r.width());
	}

	private void renderNewGroup(GuiGraphics g, Rect r) {
		Font font = host.font();
		g.drawString(font, "Name", r.x0(), r.y0() + 19, LaptopScreen.DIM, false);
		List<Candidate> c = candidates();
		g.drawString(font, font.plainSubstrByWidth("Pick up to " + (dev.nextech.core.messaging.Group.MAX_MEMBERS - 1) + " (" + picked.size()
				+ " picked): contacts and reachable laptops", r.width()), r.x0(), r.y0() + 17 + BOX_ROWS * ROW, LaptopScreen.DIM, false);
		if (c.isEmpty()) {
			g.drawString(font, "No contacts and no reachable laptops to pick.", r.x0(), r.y0() + 17 + PICK_ROWS * ROW, LaptopScreen.AMBER, false);
		}
		for (int i = PICK_ROWS; i < rowButtons.size(); i++) {
			int index = scroll + i - PICK_ROWS;
			if (index < 0 || index >= c.size()) {
				continue;
			}
			int y = r.y0() + 17 + i * ROW;
			Candidate cd = c.get(index);
			boolean on = picked.contains(cd.device());
			g.drawString(font, (on ? "✔ " : "  ") + font.plainSubstrByWidth(cd.name(), 150), r.x0(), y, on ? LaptopScreen.GREEN : LaptopScreen.TEXT, false);
			g.drawString(font, "[" + cd.tag() + "]", r.x0() + 168, y, 0xFF6A716D, false);
		}
		LaptopHost.drawLog(g, font, host.data().log(), r.x0(), r.y1() - 10, 1, r.width());
	}

	private void renderGroup(GuiGraphics g, Rect r) {
		Font font = host.font();
		Optional<LaptopScreenPayload.GroupView> gv = groupView();
		if (gv.isEmpty()) {
			g.drawString(font, "Loading...", r.x0(), r.y0() + 18, LaptopScreen.DIM, false);
			return;
		}
		boolean owner = gv.get().mine() && !gv.get().left();
		if (owner) {
			g.drawString(font, "Name", r.x0(), r.y0() + 19, LaptopScreen.DIM, false);
		} else {
			g.drawString(font, "◆ " + gv.get().name(), r.x0(), r.y0() + 19, LaptopScreen.TEXT, false);
			g.drawString(font, gv.get().left() ? "You are no longer in this group." : "Only the owner renames it and changes its members; you can leave.",
					r.x0(), r.y0() + 31, LaptopScreen.DIM, false);
		}
		List<GroupRow> rowsNow = groupRows();
		for (int i = BOX_ROWS; i < rowButtons.size(); i++) {
			int index = scroll + i - BOX_ROWS;
			if (index < 0 || index >= rowsNow.size()) {
				continue;
			}
			int y = r.y0() + 17 + i * ROW;
			GroupRow gr = rowsNow.get(index);
			if (gr.member() != null) {
				LaptopScreenPayload.Member m = gr.member();
				g.drawString(font, font.plainSubstrByWidth(m.name(), 140), r.x0() + 6, y, m.me() ? LaptopScreen.CYAN : LaptopScreen.TEXT, false);
				g.drawString(font, "[" + m.tag() + "]", r.x0() + 150, y, 0xFF6A716D, false);
				String role = (m.owner() ? "owner" : "member") + (m.me() ? " (you)" : "");
				g.drawString(font, role, r.x0() + 200, y, m.owner() ? LaptopScreen.AMBER : LaptopScreen.DIM, false);
				if (!m.me()) {
					g.drawString(font, m.reachable() ? "●" : "○", r.x0() + 270, y, m.reachable() ? LaptopScreen.GREEN : LaptopScreen.DIM, false);
				}
			} else if (gr.candidate() != null) {
				g.drawString(font, font.plainSubstrByWidth(gr.candidate().name(), 140), r.x0() + 6, y, LaptopScreen.TEXT, false);
				g.drawString(font, "[" + gr.candidate().tag() + "]", r.x0() + 150, y, 0xFF6A716D, false);
			} else {
				g.drawString(font, gr.heading(), r.x0(), y, LaptopScreen.DIM, false);
			}
		}
		LaptopHost.drawLog(g, font, host.data().log(), r.x0(), r.y1() - 10, 1, r.width());
	}

	private void renderDelivery(GuiGraphics g, Rect r) {
		Font font = host.font();
		Optional<Line> l = detailLine();
		if (l.isEmpty()) {
			g.drawString(font, "This message is no longer kept.", r.x0(), r.y0() + 18, LaptopScreen.DIM, false);
			return;
		}
		g.drawString(font, font.plainSubstrByWidth("\"" + l.get().text() + "\" · " + age(l.get().age()) + " ago", r.width() - 60), r.x0() + 50,
				r.y0() + 2, LaptopScreen.TEXT, false);
		List<LaptopScreenPayload.Recipient> ds = l.get().deliveries();
		for (int i = 0; i < rowButtons.size() && scroll + i < ds.size(); i++) {
			LaptopScreenPayload.Recipient d = ds.get(scroll + i);
			int y = r.y0() + 17 + i * ROW;
			MessageStatus st = MessageStatus.values()[Math.max(0, Math.min(MessageStatus.values().length - 1, d.status()))];
			String state = switch (st) {
				case SENDING -> "sending…";
				case DELIVERED -> "✔ delivered";
				case QUEUED -> "» queued";
				case FAILED -> "✖ failed";
				case EXPIRED -> "⌛ expired";
				default -> st.name().toLowerCase(java.util.Locale.ROOT);
			};
			int color = st == MessageStatus.DELIVERED ? LaptopScreen.GREEN : st == MessageStatus.FAILED ? LaptopScreen.RED
					: st == MessageStatus.EXPIRED ? LaptopScreen.DIM : LaptopScreen.AMBER;
			g.drawString(font, font.plainSubstrByWidth(memberName(d.key()), 110), r.x0(), y, LaptopScreen.TEXT, false);
			g.drawString(font, state, r.x0() + 116, y, color, false);
			String reason = d.reason().replaceFirst("^waiting: ", "");
			g.drawString(font, font.plainSubstrByWidth(reason, r.x1() - 46 - (r.x0() + 186)), r.x0() + 186, y, LaptopScreen.DIM, false);
		}
		g.drawString(font, "Each laptop's copy is delivered on its own; Retry sends one failed copy again.", r.x0(), r.y1() - 12, LaptopScreen.DIM,
				false);
	}

	private void renderChat(GuiGraphics g, Rect r) {
		Font font = host.font();
		Optional<Chat> c = chat();
		boolean device = ConversationId.decode(key).map(ConversationId::replyable).orElse(false);
		Optional<LaptopScreenPayload.GroupView> gv = groupView();
		String head = isGroup() ? gv.map(gg -> gg.left() ? "you are no longer in this group (history kept)"
				: "◆ " + gg.members().size() + (gg.members().size() == 1 ? " laptop · " : " laptops · ") + (gg.mine() ? "you own it" : "owner: " + gg.members().getFirst().name())).orElse("◆ group")
				: device ? (reachable(key) ? "● reachable" : contact(key).map(x -> x.state() == LaptopScreenPayload.GONE).orElse(false)
				? "✖ no longer exists" : "○ not reachable now" + (contact(key).isPresent() ? ": messages wait in the queue" : ""))
				: c.map(x -> x.kind() == LaptopScreenPayload.LEGACY
				? "kept from before conversations; senders unverified" : "alerts from your automations").orElse("");
		g.drawString(font, font.plainSubstrByWidth(head, r.width() - 100), r.x0() + 50, r.y0() + 2,
				isGroup() ? gv.map(gg -> gg.left() ? LaptopScreen.AMBER : 0xFF9FD8FF).orElse(LaptopScreen.DIM)
						: device && reachable(key) ? LaptopScreen.GREEN : LaptopScreen.DIM, false);
		List<Line> shown = visibleLines();
		if (lines().isEmpty()) {
			g.drawString(font, device ? "No messages yet: type one below." : "No messages.", r.x0(), r.y0() + 18, LaptopScreen.DIM, false);
		}
		for (int i = 0; i < shown.size(); i++) {
			Line l = shown.get(i);
			int y = r.y0() + 17 + i * ROW;
			String who;
			if (l.outgoing()) {
				who = "You";
			} else if (isGroup()) {
				who = l.author().isEmpty() ? "?" : l.author();
			} else if (c.map(x -> x.kind() == LaptopScreenPayload.DEVICE).orElse(true)) {
				who = c.map(this::displayName).orElse("them");
			} else {
				who = l.author().isEmpty() ? "?" : l.author();
			}
			if (l.event() != 0) { // a group event: who did what
				String line = "• " + who + " " + l.text() + " · " + age(l.age());
				String status = l.outgoing() ? status(l) : "";
				g.drawString(font, font.plainSubstrByWidth(line, r.width() - (status.isEmpty() ? 0 : font.width(status) + 50)), r.x0(), y, 0xFF9AA39D, false);
				if (!status.isEmpty()) {
					g.drawString(font, status, r.x1() - 44 - font.width(status), y, statusColor(l), false);
				}
				continue;
			}
			String prefix = who + " · " + age(l.age()) + ": ";
			int x = r.x0();
			g.drawString(font, font.plainSubstrByWidth(prefix, 140), x, y, l.outgoing() ? LaptopScreen.CYAN : LaptopScreen.GREEN, false);
			x += Math.min(140, font.width(prefix));
			String status = status(l);
			int statusW = status.isEmpty() ? 0 : font.width(status) + 6;
			boolean button = l.status() == MessageStatus.FAILED.ordinal() || !l.deliveries().isEmpty();
			int limit = r.x1() - statusW - (button ? 44 : 0);
			g.drawString(font, font.plainSubstrByWidth(l.text(), Math.max(0, limit - x)), x, y, LaptopScreen.TEXT, false);
			if (!status.isEmpty()) {
				int sx = r.x1() - (button ? 44 : 0) - font.width(status);
				g.drawString(font, status, sx, y, statusColor(l), false);
			}
		}
		if (scroll > 0) {
			g.drawString(font, "▼ " + scroll + " newer (scroll)", r.x0(), r.y1() - 44, LaptopScreen.DIM, false);
		}
		// the newest message that is not plainly delivered explains itself on the bottom line
		Optional<Line> note = shown.stream().filter(l -> l.outgoing() && (l.status() == MessageStatus.FAILED.ordinal()
				|| l.status() == MessageStatus.QUEUED.ordinal() || l.status() == MessageStatus.EXPIRED.ordinal())).reduce((a, b) -> b);
		if (note.isPresent() && !note.get().deliveries().isEmpty()) {
			Line l = note.get();
			long waiting = l.deliveries().stream().filter(d -> d.status() == MessageStatus.QUEUED.ordinal() || d.status() == MessageStatus.SENDING.ordinal())
					.count();
			long failed = l.deliveries().stream().filter(d -> d.status() == MessageStatus.FAILED.ordinal()).count();
			String why = (waiting > 0 ? waiting + " of " + l.deliveries().size() + " still waiting" : "")
					+ (waiting > 0 && failed > 0 ? ", " : "") + (failed > 0 ? failed + " failed" : "")
					+ (waiting == 0 && failed == 0 ? "not delivered to everyone in time" : "") + ": Info shows who and why";
			g.drawString(font, font.plainSubstrByWidth(why, r.width()), r.x0(), r.y1() - 12, statusColor(l), false);
		} else if (note.isPresent()) {
			Line l = note.get();
			String why = l.status() == MessageStatus.QUEUED.ordinal()
					? "Queued: " + l.reason().replaceFirst("^waiting: ", "") + "; expires in " + duration(l.expiresIn())
					: l.status() == MessageStatus.EXPIRED.ordinal() ? "Expired: not delivered within " + duration(ConversationStore.LIFETIME) + "; it is not sent again"
					: "Failed: " + l.reason() + (l.reason().equals(ConversationStore.LOAD_LIMIT) || l.reason().isEmpty() ? "" : "; Retry sends it again");
			g.drawString(font, font.plainSubstrByWidth(why, r.width()), r.x0(), r.y1() - 12, statusColor(l), false);
		}
	}

	private static String status(Line l) {
		if (!l.outgoing()) {
			return "";
		}
		if (!l.deliveries().isEmpty()) { // a group message: how many recipients have it, and what the rest are doing
			long delivered = l.deliveries().stream().filter(d -> d.status() == MessageStatus.DELIVERED.ordinal()).count();
			long waiting = l.deliveries().stream().filter(d -> d.status() == MessageStatus.QUEUED.ordinal() || d.status() == MessageStatus.SENDING.ordinal())
					.count();
			long failed = l.deliveries().stream().filter(d -> d.status() == MessageStatus.FAILED.ordinal() || d.status() == MessageStatus.EXPIRED.ordinal())
					.count();
			return "✔ " + delivered + "/" + l.deliveries().size() + (waiting > 0 ? " » " + waiting : "") + (failed > 0 ? " ✖ " + failed : "");
		}
		return switch (MessageStatus.values()[Math.max(0, Math.min(MessageStatus.values().length - 1, l.status()))]) {
			case SENDING -> "sending…";
			case DELIVERED -> "✔ delivered";
			case FAILED -> "✖ failed";
			case QUEUED -> "» queued";
			case EXPIRED -> "⌛ expired";
			default -> "";
		};
	}

	private static int statusColor(Line l) {
		return l.status() == MessageStatus.DELIVERED.ordinal() ? LaptopScreen.GREEN
				: l.status() == MessageStatus.FAILED.ordinal() ? LaptopScreen.RED
				: l.status() == MessageStatus.EXPIRED.ordinal() ? LaptopScreen.DIM : LaptopScreen.AMBER;
	}

	private static String duration(long ticks) {
		long s = ticks / 20;
		if (s < 60) {
			return s + "s";
		}
		return s < 3600 ? s / 60 + "m" : s / 3600 + "h" + (s % 3600 / 60 == 0 ? "" : " " + s % 3600 / 60 + "m");
	}

	private static String age(long ticks) {
		long s = ticks / 20;
		if (s < 60) {
			return s + "s";
		}
		return s < 3600 ? s / 60 + "m" : s / 3600 + "h";
	}
}
