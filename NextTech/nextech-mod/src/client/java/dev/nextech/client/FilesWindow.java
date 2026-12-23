package dev.nextech.client;

import dev.nextech.core.storage.StoredFile;
import dev.nextech.core.storage.TransferState;
import dev.nextech.mod.sync.LaptopActionPayload;
import dev.nextech.mod.sync.LaptopActionPayload.Action;
import dev.nextech.mod.sync.LaptopScreenPayload;
import dev.nextech.mod.sync.LaptopScreenPayload.FileEntry;
import dev.nextech.mod.sync.LaptopScreenPayload.TransferEntry;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * The built-in Files application (M10): the laptop's files and its file transfers. Views: the list
 * (name, type, size, age; sorted by name, size or date; the storage used), a file (its text, or a
 * record's fields; Edit, Rename, Info, Send, Delete), the text editor, new file, rename, the file's
 * properties, Send (a laptop reachable now and the name there) and Transfers (sending, completed,
 * failed with the reason; Cancel, Retry, Open). Everything shown is the server's; this window only
 * chooses which file's content the server sends ({@code FILE_OPEN}) and sends requests, all checked
 * on the server.
 */
final class FilesWindow implements WindowContent {
	private static final int ROW = 13;

	private enum View {
		LIST, VIEW, EDIT, NEW, RENAME, INFO, SEND, TRANSFERS
	}

	private enum Sort {
		NAME, SIZE, DATE
	}

	private final LaptopHost host;
	private View view = View.LIST;
	private Sort sort = Sort.NAME;
	/** The file shown (VIEW, EDIT, RENAME, INFO, SEND). */
	private String file = "";
	private int scroll;
	private Rect area = new Rect(0, 0, 0, 0);
	private String typedName = "";
	private String draft = "";
	private @Nullable UUID destination;
	private boolean confirmDelete;
	/** A file was just created with this name: open it in the editor once it shows. */
	private String awaiting = "";
	private final List<Button> rowButtons = new ArrayList<>();
	private @Nullable Button back;
	private @Nullable Button newFile;
	private @Nullable Button report;
	private @Nullable Button transfers;
	private @Nullable Button sortButton;
	private @Nullable Button edit;
	private @Nullable Button rename;
	private @Nullable Button info;
	private @Nullable Button send;
	private @Nullable Button delete;
	private @Nullable Button action;
	private @Nullable EditBox nameBox;
	private @Nullable MultiLineEditBox editor;

	FilesWindow(LaptopHost host) {
		this.host = host;
	}

	/**
	 * Shows what a notification points at: {@code file:<id>} or {@code transfers}.
	 *
	 * @param target the notification's target
	 */
	void open(String target) {
		if (target.startsWith("file:")) {
			show(View.VIEW, target.substring(5));
		} else if (target.equals("transfers")) {
			show(View.TRANSFERS, "");
		}
	}

	private LaptopScreenPayload.Files data() {
		return host.data().files();
	}

	private void act(Action a, Optional<UUID> target, String text) {
		host.act(new LaptopActionPayload(host.data().pos(), a, target, 0, text));
	}

	private void show(View next, String id) {
		view = next;
		file = next == View.LIST || next == View.TRANSFERS || next == View.NEW ? "" : id;
		scroll = 0;
		confirmDelete = false;
		if (next == View.NEW) {
			typedName = "";
		} else if (next == View.RENAME) {
			typedName = entry().map(FileEntry::name).orElse("");
		} else if (next == View.SEND) {
			typedName = entry().map(FileEntry::name).orElse("");
			destination = null;
		}
		if (nameBox != null) {
			nameBox.setValue(typedName);
		}
		if (next == View.EDIT) {
			draft = shown() ? data().text() : "";
			if (editor != null) {
				editor.setValue(draft);
			}
		}
		act(Action.FILE_OPEN, Optional.empty(), file);
		refresh();
	}

	/** @return whether the server sent the shown file's content */
	private boolean shown() {
		return !file.isEmpty() && file.equals(data().open());
	}

	private Optional<FileEntry> entry() {
		return data().list().stream().filter(f -> f.id().equals(file)).findFirst();
	}

	private Optional<UUID> fileId() {
		try {
			return file.isEmpty() ? Optional.empty() : Optional.of(UUID.fromString(file));
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

	private List<FileEntry> sorted() {
		List<FileEntry> out = new ArrayList<>(data().list());
		switch (sort) {
			case NAME -> out.sort(Comparator.comparing(f -> f.name().toLowerCase(Locale.ROOT)));
			case SIZE -> out.sort(Comparator.comparingInt(FileEntry::size).reversed().thenComparing(f -> f.name().toLowerCase(Locale.ROOT)));
			case DATE -> out.sort(Comparator.comparingLong(FileEntry::modified).thenComparing(f -> f.name().toLowerCase(Locale.ROOT)));
		}
		return out;
	}

	/** Where a file can go: a laptop reachable now, or a contact's that is not (the file waits for it). */
	private record Place(UUID id, String name, String address) {
		boolean now() {
			return !address.isEmpty();
		}
	}

	private List<Place> places() {
		List<Place> out = new ArrayList<>();
		host.data().devices().stream().filter(LaptopScreenPayload.Peer::laptop).forEach(p -> out.add(new Place(p.id(), p.name(), p.address())));
		for (LaptopScreenPayload.Contact c : host.data().contacts()) {
			if (c.state() == LaptopScreenPayload.UNAVAILABLE) {
				dev.nextech.core.messaging.ConversationId.decode(c.key()).flatMap(dev.nextech.core.messaging.ConversationId::device)
						.ifPresent(d -> out.add(new Place(d, "★ " + c.name(), "")));
			}
		}
		return out;
	}

	@Override
	public void init(Rect r) {
		area = r;
		Font font = host.font();
		rowButtons.clear();
		for (int i = 0; i < Math.max(1, (r.height() - 16 - 12) / ROW); i++) {
			int row = i;
			rowButtons.add(host.add(Button.builder(Component.literal("Open"), b -> pressRow(row)).bounds(r.x1() - 44, r.y0() + 15 + i * ROW, 44, 12)
					.build()));
		}
		int top = r.y0() - 1;
		back = host.add(Button.builder(Component.literal("◄ Back"), b -> show(switch (view) {
			case EDIT, RENAME, INFO, SEND -> View.VIEW;
			default -> View.LIST;
		}, file)).bounds(r.x0(), top, 44, 13).build());
		newFile = host.add(Button.builder(Component.literal("New"), b -> show(View.NEW, "")).bounds(r.x1() - 196, top, 34, 13).build());
		report = host.add(Button.builder(Component.literal("Report"), b -> act(Action.FILE_REPORT, Optional.empty(), "")).bounds(r.x1() - 160, top, 46, 13)
				.build());
		transfers = host.add(Button.builder(Component.literal("Transfers"), b -> show(View.TRANSFERS, "")).bounds(r.x1() - 112, top, 60, 13).build());
		sortButton = host.add(Button.builder(Component.literal("Sort"), b -> {
			sort = Sort.values()[(sort.ordinal() + 1) % Sort.values().length];
			refresh();
		}).bounds(r.x1() - 50, top, 50, 13).build());
		edit = host.add(Button.builder(Component.literal("Edit"), b -> show(View.EDIT, file)).bounds(r.x1() - 210, top, 34, 13).build());
		rename = host.add(Button.builder(Component.literal("Rename"), b -> show(View.RENAME, file)).bounds(r.x1() - 174, top, 44, 13).build());
		info = host.add(Button.builder(Component.literal("Info"), b -> show(View.INFO, file)).bounds(r.x1() - 128, top, 32, 13).build());
		send = host.add(Button.builder(Component.literal("Send"), b -> show(View.SEND, file)).bounds(r.x1() - 94, top, 34, 13).build());
		delete = host.add(Button.builder(Component.literal("Delete"), b -> {
			if (!confirmDelete) {
				confirmDelete = true;
				refresh();
				return;
			}
			fileId().ifPresent(id -> act(Action.FILE_DELETE, Optional.empty(), id.toString()));
			show(View.LIST, "");
		}).bounds(r.x1() - 58, top, 58, 13).build());
		nameBox = host.add(new EditBox(font, r.x0() + 70, r.y0() + 17, 150, 16, Component.literal("File name")));
		nameBox.setMaxLength(StoredFile.MAX_NAME);
		nameBox.setValue(typedName);
		nameBox.setResponder(v -> {
			typedName = v;
			if (action != null) {
				updateAction();
			}
		});
		action = host.add(Button.builder(Component.literal("Create"), b -> pressAction()).bounds(r.x0() + 224, r.y0() + 17, 56, 16).build());
		editor = host.add(MultiLineEditBox.builder().setX(r.x0()).setY(r.y0() + 15).setPlaceholder(Component.literal("Type the text"))
				.build(font, r.width(), r.height() - 15 - 14, Component.literal("File text")));
		editor.setCharacterLimit(StoredFile.MAX_BYTES);
		editor.setLineLimit(StoredFile.MAX_LINES);
		editor.setValue(draft);
		editor.setValueListener(v -> {
			draft = v;
			if (action != null) {
				updateAction();
			}
		});
		refresh();
	}

	@Override
	public void detach() {
		rowButtons.clear();
		back = null;
		newFile = null;
		report = null;
		transfers = null;
		sortButton = null;
		edit = null;
		rename = null;
		info = null;
		send = null;
		delete = null;
		action = null;
		nameBox = null;
		editor = null;
	}

	@Override
	public void dispose() {
		view = View.LIST;
		file = "";
		draft = "";
		typedName = "";
		awaiting = "";
		destination = null;
		scroll = 0;
	}

	private void pressAction() {
		switch (view) {
			case NEW -> {
				awaiting = typedName.strip();
				act(Action.FILE_NEW, Optional.empty(), typedName + "\n");
				show(View.LIST, "");
			}
			case RENAME -> {
				fileId().ifPresent(id -> act(Action.FILE_RENAME, Optional.empty(), id + "\n" + typedName));
				show(View.VIEW, file);
			}
			case SEND -> {
				if (destination != null) {
					fileId().ifPresent(id -> act(Action.FILE_SEND, Optional.of(destination), id + "\n" + typedName));
					show(View.TRANSFERS, "");
				}
			}
			case EDIT -> {
				fileId().ifPresent(id -> act(Action.FILE_SAVE, Optional.empty(), id + "\n" + draft));
				show(View.VIEW, file);
			}
			default -> {
			}
		}
	}

	private void updateAction() {
		if (action == null) {
			return;
		}
		boolean nameOk = StoredFile.nameProblem(StoredFile.trim(typedName)).isEmpty();
		action.active = switch (view) {
			case NEW, RENAME -> nameOk;
			case SEND -> nameOk && destination != null;
			case EDIT -> StoredFile.normalise(draft).getBytes(StandardCharsets.UTF_8).length <= StoredFile.MAX_BYTES;
			default -> false;
		};
	}

	private void pressRow(int row) {
		int index = scroll + row;
		switch (view) {
			case LIST -> {
				List<FileEntry> files = sorted();
				if (index < files.size()) {
					show(View.VIEW, files.get(index).id());
				}
			}
			case SEND -> {
				List<Place> peers = places();
				if (index - 2 >= 0 && index - 2 < peers.size()) {
					UUID d = peers.get(index - 2).id();
					destination = d.equals(destination) ? null : d;
					refresh();
				}
			}
			case TRANSFERS -> {
				List<TransferEntry> ts = data().transfers();
				if (index < ts.size()) {
					TransferEntry t = ts.get(index);
					if (open(t)) {
						act(Action.TRANSFER_CANCEL, Optional.empty(), t.id());
					} else if (t.outgoing() && t.state() == TransferState.FAILED.ordinal()) {
						act(Action.TRANSFER_RETRY, Optional.empty(), t.id());
					} else if (!t.outgoing() && !t.file().isEmpty()) {
						show(View.VIEW, t.file());
					}
				}
			}
			default -> {
			}
		}
	}

	@Override
	public boolean scroll(double amount) {
		int size = switch (view) {
			case LIST -> sorted().size();
			case TRANSFERS -> data().transfers().size();
			case VIEW -> contentLines(area.width()).size();
			case SEND -> places().size() + 2;
			default -> 0;
		};
		int fit = view == View.VIEW ? Math.max(1, (area.height() - 28) / 10) : rowButtons.size();
		int next = Math.max(0, Math.min(Math.max(0, size - fit), scroll - (int) Math.signum(amount)));
		if (next == scroll) {
			return false;
		}
		scroll = next;
		refresh();
		return true;
	}

	@Override
	public void refresh() {
		if (!awaiting.isEmpty()) {
			Optional<FileEntry> made = data().list().stream().filter(f -> f.name().equalsIgnoreCase(awaiting)).findFirst();
			if (made.isPresent()) {
				awaiting = "";
				show(View.EDIT, made.get().id());
				return;
			}
		}
		boolean needsFile = view == View.VIEW || view == View.EDIT || view == View.RENAME || view == View.INFO || view == View.SEND;
		if (needsFile && data().capacity() > 0 && entry().isEmpty()) {
			view = View.LIST; // deleted (here or by someone else at this laptop)
			file = "";
		}
		if (view == View.EDIT && shown() && draft.isEmpty() && !data().text().isEmpty() && editor != null && editor.getValue().isEmpty()) {
			draft = data().text(); // the content arrived after the editor opened
			editor.setValue(draft);
		}
		if (back == null || newFile == null || report == null || transfers == null || sortButton == null || edit == null || rename == null
				|| info == null || send == null || delete == null || action == null || nameBox == null || editor == null) {
			return;
		}
		boolean list = view == View.LIST;
		boolean viewing = view == View.VIEW;
		boolean text = entry().map(f -> f.format().equals("txt")).orElse(false);
		back.visible = !list;
		newFile.visible = list;
		report.visible = list;
		transfers.visible = list;
		long active = data().transfers().stream().filter(FilesWindow::open).count();
		transfers.setMessage(Component.literal(active > 0 ? "Transfers " + active : "Transfers"));
		sortButton.visible = list;
		sortButton.setMessage(Component.literal("By " + sort.name().toLowerCase(Locale.ROOT)));
		edit.visible = viewing && text;
		rename.visible = viewing;
		info.visible = viewing;
		send.visible = viewing;
		send.active = !places().isEmpty();
		delete.visible = viewing;
		delete.setMessage(Component.literal(confirmDelete ? "Delete?" : "Delete"));
		nameBox.visible = view == View.NEW || view == View.RENAME || view == View.SEND;
		editor.visible = view == View.EDIT;
		action.visible = nameBox.visible || view == View.EDIT;
		action.setMessage(Component.literal(switch (view) {
			case NEW -> "Create";
			case RENAME -> "Rename";
			case SEND -> "Send";
			default -> "Save";
		}));
		if (view == View.EDIT) {
			action.setPosition(area.x1() - 56, area.y0() - 1);
			action.setHeight(13);
		} else {
			action.setPosition(area.x0() + 224, area.y0() + 17);
			action.setHeight(16);
		}
		updateAction();
		for (int i = 0; i < rowButtons.size(); i++) {
			Button b = rowButtons.get(i);
			b.visible = false;
			int index = scroll + i;
			switch (view) {
				case LIST -> {
					if (index < sorted().size()) {
						b.visible = true;
						b.setMessage(Component.literal("Open"));
						b.active = true;
					}
				}
				case SEND -> {
					List<Place> peers = places();
					if (index - 2 >= 0 && index - 2 < peers.size()) {
						b.visible = true;
						b.setMessage(Component.literal(peers.get(index - 2).id().equals(destination) ? "✔ To" : "Pick"));
						b.active = true;
					}
				}
				case TRANSFERS -> {
					List<TransferEntry> ts = data().transfers();
					if (index < ts.size()) {
						TransferEntry t = ts.get(index);
						if (open(t)) {
							b.visible = true;
							b.setMessage(Component.literal("Cancel"));
						} else if (t.outgoing() && t.state() == TransferState.FAILED.ordinal()) {
							b.visible = true;
							b.setMessage(Component.literal("Retry"));
						} else if (!t.outgoing() && !t.file().isEmpty()) {
							b.visible = true;
							b.setMessage(Component.literal("Open"));
						}
						b.active = true;
					}
				}
				default -> {
				}
			}
		}
	}

	@Override
	public String title() {
		String name = entry().map(FileEntry::name).orElse("");
		return switch (view) {
			case LIST -> null;
			case VIEW -> "Files: " + name;
			case EDIT -> "Files: editing " + name;
			case NEW -> "Files: new text file";
			case RENAME -> "Files: rename " + name;
			case INFO -> "Files: properties of " + name;
			case SEND -> "Files: send " + name;
			case TRANSFERS -> "Files: transfers";
		};
	}

	@Override
	public void render(GuiGraphics g, Rect r) {
		area = r;
		Font font = host.font();
		if (data().capacity() == 0) {
			g.drawString(font, host.data().on() ? "Loading..." : "The laptop is off.", r.x0(), r.y0() + 18, LaptopScreen.DIM, false);
			return;
		}
		switch (view) {
			case LIST -> renderList(g, r, font);
			case VIEW -> renderView(g, r, font);
			case EDIT -> {
				int bytes = StoredFile.normalise(draft).getBytes(StandardCharsets.UTF_8).length;
				g.drawString(font, bytes + " of " + StoredFile.MAX_BYTES + " bytes", r.x0() + 50, r.y0() + 2,
						bytes > StoredFile.MAX_BYTES ? LaptopScreen.RED : LaptopScreen.DIM, false);
				LaptopHost.drawLog(g, font, host.data().log(), r.x0(), r.y1() - 10, 1, r.width());
			}
			case NEW -> {
				g.drawString(font, "Name", r.x0(), r.y0() + 21, LaptopScreen.DIM, false);
				g.drawString(font, "A text file. Up to " + StoredFile.MAX_NAME + " characters; not / \\ : * ? \" < > |", r.x0(), r.y0() + 40,
						LaptopScreen.DIM, false);
				nameHint(g, r, font);
				LaptopHost.drawLog(g, font, host.data().log(), r.x0(), r.y1() - 10, 1, r.width());
			}
			case RENAME -> {
				g.drawString(font, "Name", r.x0(), r.y0() + 21, LaptopScreen.DIM, false);
				g.drawString(font, "Renaming keeps the file (and its transfers); names are unique on this laptop.", r.x0(), r.y0() + 40,
						LaptopScreen.DIM, false);
				nameHint(g, r, font);
				LaptopHost.drawLog(g, font, host.data().log(), r.x0(), r.y1() - 10, 1, r.width());
			}
			case INFO -> renderInfo(g, r, font);
			case SEND -> renderSend(g, r, font);
			case TRANSFERS -> renderTransfers(g, r, font);
		}
	}

	private void nameHint(GuiGraphics g, Rect r, Font font) {
		Optional<String> problem = StoredFile.nameProblem(StoredFile.trim(typedName));
		if (problem.isPresent() && !typedName.isEmpty()) {
			g.drawString(font, font.plainSubstrByWidth(problem.get(), r.width()), r.x0(), r.y0() + 52, LaptopScreen.AMBER, false);
		}
	}

	private void renderList(GuiGraphics g, Rect r, Font font) {
		LaptopScreenPayload.Files d = data();
		String head = "Files " + d.list().size() + "/" + d.maxFiles();
		g.drawString(font, head, r.x0(), r.y0() + 2, LaptopScreen.DIM, false);
		// the storage bar, then what it means, left of the buttons
		String usage = kb(d.used()) + " / " + kb(d.capacity());
		int bx = r.x0() + font.width(head) + 6;
		int bw = Math.max(16, r.x1() - 200 - bx - font.width(usage) - 4);
		int used = d.capacity() == 0 ? 0 : (int) ((long) d.used() * bw / d.capacity());
		int full = d.used() * 100 / Math.max(1, d.capacity());
		g.fill(bx, r.y0() + 3, bx + bw, r.y0() + 9, 0xFF26302B);
		g.fill(bx, r.y0() + 3, bx + used, r.y0() + 9, full >= 90 ? LaptopScreen.AMBER : LaptopScreen.GREEN);
		g.drawString(font, kb(d.used()) + " / " + kb(d.capacity()), bx + bw + 4, r.y0() + 2, full >= 90 ? LaptopScreen.AMBER : LaptopScreen.DIM, false);
		List<FileEntry> files = sorted();
		if (files.isEmpty()) {
			g.drawString(font, "No files yet. New makes a text file; Report saves this laptop's report.", r.x0(), r.y0() + 18, LaptopScreen.TEXT, false);
			g.drawString(font, "Files you receive from other laptops appear here too.", r.x0(), r.y0() + 30, LaptopScreen.DIM, false);
		}
		for (int i = 0; i < rowButtons.size() && scroll + i < files.size(); i++) {
			FileEntry f = files.get(scroll + i);
			int y = r.y0() + 17 + i * ROW;
			g.drawString(font, font.plainSubstrByWidth(f.name(), 170), r.x0(), y, LaptopScreen.TEXT, false);
			g.drawString(font, f.format().equals("txt") ? "text" : "record", r.x0() + 178, y, f.format().equals("txt") ? 0xFF9FD8FF : 0xFFD8B8FF, false);
			g.drawString(font, bytes(f.size()), r.x0() + 222, y, LaptopScreen.DIM, false);
			g.drawString(font, age(f.modified()) + " ago", r.x0() + 270, y, LaptopScreen.DIM, false);
		}
		LaptopHost.drawLog(g, font, host.data().log(), r.x0(), r.y1() - 10, 1, r.width() - 48);
	}

	/** The open file's lines, wrapped to the width. */
	private List<FormattedCharSequence> contentLines(int width) {
		Font font = host.font();
		List<FormattedCharSequence> out = new ArrayList<>();
		if (!shown()) {
			return out;
		}
		if (entry().map(f -> f.format().equals("rec")).orElse(false)) {
			for (String field : data().fields()) {
				int tab = field.indexOf('\t');
				String line = tab < 0 ? field : field.substring(0, tab) + ": " + field.substring(tab + 1);
				out.addAll(font.split(Component.literal(line), Math.max(20, width)));
			}
			return out;
		}
		for (String line : data().text().split("\n", -1)) {
			out.addAll(line.isEmpty() ? List.of(FormattedCharSequence.EMPTY) : font.split(Component.literal(line), Math.max(20, width)));
		}
		return out;
	}

	private void renderView(GuiGraphics g, Rect r, Font font) {
		Optional<FileEntry> f = entry();
		if (f.isEmpty()) {
			return;
		}
		g.drawString(font, (f.get().format().equals("txt") ? "text" : "record") + " · " + bytes(f.get().size()), r.x0() + 50, r.y0() + 2, LaptopScreen.DIM,
				false);
		if (!shown()) {
			g.drawString(font, "Loading...", r.x0(), r.y0() + 18, LaptopScreen.DIM, false);
			return;
		}
		List<FormattedCharSequence> lines = contentLines(r.width());
		int fit = Math.max(1, (r.height() - 28) / 10);
		if (lines.isEmpty() || data().text().isEmpty() && data().fields().isEmpty()) {
			g.drawString(font, "This file is empty." + (f.get().format().equals("txt") ? " Edit adds text." : ""), r.x0(), r.y0() + 18, LaptopScreen.DIM,
					false);
		}
		boolean record = f.get().format().equals("rec");
		for (int i = 0; i < fit && scroll + i < lines.size(); i++) {
			g.drawString(font, lines.get(scroll + i), r.x0(), r.y0() + 17 + i * 10, record ? 0xFFD8D0E8 : LaptopScreen.TEXT, false);
		}
		if (confirmDelete) {
			g.drawString(font, "Click Delete? again to delete this file for good.", r.x0(), r.y1() - 10, LaptopScreen.AMBER, false);
		} else if (lines.size() > fit) {
			g.drawString(font, "lines " + (scroll + 1) + "-" + Math.min(lines.size(), scroll + fit) + " of " + lines.size() + " (scroll)", r.x0(),
					r.y1() - 10, LaptopScreen.DIM, false);
		} else {
			LaptopHost.drawLog(g, font, host.data().log(), r.x0(), r.y1() - 10, 1, r.width());
		}
	}

	private void renderInfo(GuiGraphics g, Rect r, Font font) {
		Optional<FileEntry> f = entry();
		if (f.isEmpty()) {
			return;
		}
		int y = r.y0() + 18;
		LaptopHost.label(g, font, r.x0(), y, "Name", f.get().name(), LaptopScreen.TEXT);
		LaptopHost.label(g, font, r.x0(), y + 12, "Type", f.get().format().equals("txt") ? "text (." + f.get().format() + ")"
				: "record (." + f.get().format() + "): fields written by the laptop, view only", LaptopScreen.TEXT);
		LaptopHost.label(g, font, r.x0(), y + 24, "Size", f.get().size() + " bytes of " + StoredFile.MAX_BYTES, LaptopScreen.TEXT);
		LaptopHost.label(g, font, r.x0(), y + 36, "Created", age(f.get().created()) + " ago", LaptopScreen.TEXT);
		LaptopHost.label(g, font, r.x0(), y + 48, "Modified", age(f.get().modified()) + " ago", LaptopScreen.TEXT);
		LaptopHost.label(g, font, r.x0(), y + 60, "File id", f.get().id().substring(0, 8) + " (kept when renamed)", LaptopScreen.DIM);
		LaptopScreenPayload.Files d = data();
		LaptopHost.label(g, font, r.x0(), y + 78, "Storage", kb(d.used()) + " of " + kb(d.capacity()) + " used, " + d.list().size() + " of "
				+ d.maxFiles() + " files", LaptopScreen.DIM);
	}

	private void renderSend(GuiGraphics g, Rect r, Font font) {
		g.drawString(font, "Name there", r.x0(), r.y0() + 21, LaptopScreen.DIM, false);
		List<Place> peers = places();
		int y0 = r.y0() + 17 + 2 * ROW;
		g.drawString(font, peers.isEmpty() ? "No laptop is reachable, and no contact to wait for."
				: "To (a contact that is away gets it later):", r.x0(), y0 - ROW + 4, peers.isEmpty() ? LaptopScreen.AMBER : LaptopScreen.DIM, false);
		for (int i = 2; i < rowButtons.size(); i++) {
			int index = scroll + i - 2;
			if (index < 0 || index >= peers.size()) {
				continue;
			}
			Place p = peers.get(index);
			int y = r.y0() + 17 + i * ROW;
			boolean on = p.id().equals(destination);
			g.drawString(font, (on ? "✔ " : "  ") + font.plainSubstrByWidth(p.name(), 150), r.x0(), y, on ? LaptopScreen.GREEN : LaptopScreen.TEXT, false);
			g.drawString(font, p.now() ? p.address() : "away: waits", r.x0() + 168, y, p.now() ? LaptopScreen.DIM : LaptopScreen.AMBER, false);
		}
		nameHint(g, r, font);
		LaptopHost.drawLog(g, font, host.data().log(), r.x0(), r.y1() - 10, 1, r.width());
	}

	private void renderTransfers(GuiGraphics g, Rect r, Font font) {
		List<TransferEntry> ts = data().transfers();
		g.drawString(font, ts.size() + (ts.size() == 1 ? " transfer" : " transfers"), r.x0() + 50, r.y0() + 2, LaptopScreen.DIM, false);
		if (ts.isEmpty()) {
			g.drawString(font, "No transfers yet. Open a file and Send it.", r.x0(), r.y0() + 18, LaptopScreen.TEXT, false);
		}
		for (int i = 0; i < rowButtons.size() && scroll + i < ts.size(); i++) {
			TransferEntry t = ts.get(scroll + i);
			int y = r.y0() + 17 + i * ROW;
			String dir = t.outgoing() ? "↑ " + t.name() + " → " + t.peer() : "↓ " + t.name() + " ← " + t.peer();
			g.drawString(font, font.plainSubstrByWidth(dir, 160), r.x0(), y, LaptopScreen.TEXT, false);
			String state = state(t);
			int limit = r.x1() - 48 - (r.x0() + 166);
			g.drawString(font, font.plainSubstrByWidth(state, limit), r.x0() + 166, y, color(t), false);
		}
		Optional<TransferEntry> failed = ts.stream().filter(t -> t.state() == TransferState.FAILED.ordinal()).findFirst();
		Optional<TransferEntry> waiting = ts.stream().filter(t -> t.state() == TransferState.QUEUED.ordinal()).findFirst();
		if (failed.isPresent()) {
			g.drawString(font, font.plainSubstrByWidth("Failed: " + failed.get().name() + ": " + failed.get().reason(), r.width()), r.x0(), r.y1() - 10,
					LaptopScreen.RED, false);
		} else if (waiting.isPresent()) {
			g.drawString(font, font.plainSubstrByWidth("Waiting: " + waiting.get().name() + ": " + waiting.get().reason(), r.width()), r.x0(), r.y1() - 10,
					LaptopScreen.AMBER, false);
		} else {
			LaptopHost.drawLog(g, font, host.data().log(), r.x0(), r.y1() - 10, 1, r.width());
		}
	}

	/** Whether it is being sent or waits: it can be cancelled. */
	private static boolean open(TransferEntry t) {
		return t.outgoing() && (t.state() == TransferState.SENDING.ordinal() || t.state() == TransferState.QUEUED.ordinal());
	}

	private static String state(TransferEntry t) {
		TransferState s = TransferState.values()[Math.max(0, Math.min(TransferState.values().length - 1, t.state()))];
		return switch (s) {
			case SENDING -> "sending… " + (t.attempts() <= 1 ? "waiting for confirmation" : "sent " + t.attempts() + "x, no answer yet");
			case COMPLETED -> (t.outgoing() ? "✔ delivered " : "✔ received ") + age(Math.max(0, t.done())) + " ago";
			case QUEUED -> "» waiting";
			case FAILED -> "✖ failed: " + t.reason();
			case CANCELLED -> "cancelled (not delivered)";
		};
	}

	private static int color(TransferEntry t) {
		TransferState s = TransferState.values()[Math.max(0, Math.min(TransferState.values().length - 1, t.state()))];
		return switch (s) {
			case SENDING, QUEUED -> LaptopScreen.AMBER;
			case COMPLETED -> LaptopScreen.GREEN;
			case FAILED -> LaptopScreen.RED;
			case CANCELLED -> LaptopScreen.DIM;
		};
	}

	private static String bytes(int n) {
		return n < 1024 ? n + " B" : String.format(Locale.ROOT, "%.1f KB", n / 1024.0);
	}

	private static String kb(int n) {
		return n < 1024 ? n + " B" : String.format(Locale.ROOT, "%.1f KB", n / 1024.0);
	}

	private static String age(long ticks) {
		long s = ticks / 20;
		if (s < 60) {
			return s + "s";
		}
		return s < 3600 ? s / 60 + "m" : s / 3600 + "h";
	}
}
