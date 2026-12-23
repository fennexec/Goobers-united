package dev.nextech.core.storage;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The file transfer messages (M10), carried by the existing network engine on the laptop's file
 * channels. A whole file is one message (a file is at most {@link StoredFile#MAX_BYTES} bytes, the
 * message at most {@link #MAX_MESSAGE_BYTES}, within the engine's 4,096-byte limit): no chunks.
 *
 * <pre>
 * file:    f1\n&lt;transfer&gt;\n&lt;format&gt;\n&lt;name&gt;\n&lt;hostname&gt;\n&lt;content&gt;
 *          content: the text, or one field per line as key TAB value
 * answer:  f1\n&lt;transfer&gt;\nok            the file is stored (or was already)
 *          f1\n&lt;transfer&gt;\nno\n&lt;reason&gt;   refused, nothing stored
 * </pre>
 *
 * The sender is never a field: the receiving laptop takes it from the network engine.
 */
public final class TransferWire {
	/** Format tag. */
	public static final String V1 = "f1";
	/** Largest file message, bytes. */
	public static final int MAX_MESSAGE_BYTES = 3072;
	private static final int MAX_HOSTNAME = 24;

	private TransferWire() {
	}

	/**
	 * A file as it arrived, checked.
	 *
	 * @param transfer the transfer id
	 * @param format   its format
	 * @param name     its name (valid)
	 * @param hostname the sender's name as it claims it (display only)
	 * @param text     text (TEXT)
	 * @param fields   fields (RECORD)
	 */
	public record Incoming(UUID transfer, FileFormat format, String name, String hostname, String text, List<StoredFile.Field> fields) {
		/** @return its size */
		public int size() {
			return StoredFile.size(format, text, fields);
		}
	}

	/**
	 * A file message, decoded.
	 *
	 * @param transfer the transfer id, if readable (no answer can be sent otherwise)
	 * @param file     the file, if valid
	 * @param problem  why it is not valid ("" if it is)
	 */
	public record Parsed(Optional<UUID> transfer, Optional<Incoming> file, String problem) {
	}

	/**
	 * An answer, decoded.
	 *
	 * @param transfer the transfer id
	 * @param stored   whether the file is stored there
	 * @param reason   why not
	 */
	public record Answer(UUID transfer, boolean stored, String reason) {
	}

	/**
	 * Encodes a file.
	 *
	 * @param transfer the transfer id
	 * @param file     the file
	 * @param name     its name at the destination (valid)
	 * @param hostname the sending laptop's name
	 * @return the message
	 */
	public static String file(UUID transfer, StoredFile file, String name, String hostname) {
		StringBuilder content = new StringBuilder();
		if (file.format() == FileFormat.TEXT) {
			content.append(file.text());
		} else {
			for (StoredFile.Field f : file.fields()) {
				content.append(content.isEmpty() ? "" : "\n").append(f.key()).append('\t').append(f.value());
			}
		}
		String host = hostname.length() > MAX_HOSTNAME ? hostname.substring(0, MAX_HOSTNAME) : hostname;
		return V1 + "\n" + transfer + "\n" + file.format().extension() + "\n" + name + "\n" + host.replace('\n', ' ') + "\n" + content;
	}

	/**
	 * Decodes a file message (untrusted): every part is checked, nothing is trusted.
	 *
	 * @param message the payload
	 * @return what it holds
	 */
	public static Parsed parse(String message) {
		if (message.getBytes(StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
			return new Parsed(transferOf(message), Optional.empty(), "too large");
		}
		String[] p = message.split("\n", 6);
		if (p.length < 6 || !p[0].equals(V1)) {
			return new Parsed(transferOf(message), Optional.empty(), "malformed");
		}
		Optional<UUID> transfer = uuid(p[1]);
		if (transfer.isEmpty()) {
			return new Parsed(Optional.empty(), Optional.empty(), "malformed");
		}
		Optional<FileFormat> format = FileFormat.of(p[2]);
		if (format.isEmpty()) {
			return new Parsed(transfer, Optional.empty(), "unsupported format");
		}
		String name = StoredFile.trim(p[3]);
		Optional<String> badName = StoredFile.nameProblem(name);
		if (badName.isPresent()) {
			return new Parsed(transfer, Optional.empty(), "invalid name: " + badName.get());
		}
		String host = StoredFile.normalise(p[4]).replace('\n', ' ');
		host = host.length() > MAX_HOSTNAME ? host.substring(0, MAX_HOSTNAME) : host;
		if (format.get() == FileFormat.TEXT) {
			Optional<String> bad = StoredFile.textProblem(p[5]);
			return bad.isPresent() ? new Parsed(transfer, Optional.empty(), "invalid content: " + bad.get())
					: new Parsed(transfer, Optional.of(new Incoming(transfer.get(), FileFormat.TEXT, name, host, p[5], List.of())), "");
		}
		List<StoredFile.Field> fields = new ArrayList<>();
		if (!p[5].isEmpty()) {
			String[] lines = p[5].split("\n", -1);
			if (lines.length > StoredFile.MAX_FIELDS) {
				return new Parsed(transfer, Optional.empty(), "invalid content: too many fields");
			}
			for (String line : lines) {
				int tab = line.indexOf('\t');
				try {
					fields.add(new StoredFile.Field(tab < 0 ? "" : line.substring(0, tab), tab < 0 ? "" : line.substring(tab + 1)));
				} catch (IllegalArgumentException e) {
					return new Parsed(transfer, Optional.empty(), "invalid content: a bad field");
				}
			}
		}
		if (StoredFile.size(FileFormat.RECORD, "", fields) > StoredFile.MAX_BYTES) {
			return new Parsed(transfer, Optional.empty(), "invalid content: too large");
		}
		return new Parsed(transfer, Optional.of(new Incoming(transfer.get(), FileFormat.RECORD, name, host, "", List.copyOf(fields))), "");
	}

	private static Optional<UUID> transferOf(String message) {
		String[] p = message.split("\n", 3);
		return p.length >= 2 && p[0].equals(V1) ? uuid(p[1]) : Optional.empty();
	}

	private static Optional<UUID> uuid(String s) {
		try {
			UUID u = UUID.fromString(s);
			return u.toString().equals(s) ? Optional.of(u) : Optional.empty();
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

	/** @return the answer "stored" */
	public static String stored(UUID transfer) {
		return V1 + "\n" + transfer + "\nok";
	}

	/** @return the answer "refused", with its reason */
	public static String refused(UUID transfer, String reason) {
		String r = StoredFile.normalise(reason).replace('\n', ' ');
		return V1 + "\n" + transfer + "\nno\n" + (r.length() > Transfer.MAX_REASON ? r.substring(0, Transfer.MAX_REASON) : r);
	}

	/**
	 * Decodes an answer (untrusted).
	 *
	 * @param message the payload
	 * @return the answer, if well formed
	 */
	public static Optional<Answer> answer(String message) {
		if (message.length() > 256) {
			return Optional.empty();
		}
		String[] p = message.split("\n", 4);
		if (p.length < 3 || !p[0].equals(V1)) {
			return Optional.empty();
		}
		Optional<UUID> id = uuid(p[1]);
		if (id.isEmpty()) {
			return Optional.empty();
		}
		if (p[2].equals("ok") && p.length == 3) {
			return Optional.of(new Answer(id.get(), true, ""));
		}
		if (p[2].equals("no") && p.length == 4) {
			String r = StoredFile.normalise(p[3]).replace('\n', ' ');
			return Optional.of(new Answer(id.get(), false, r.length() > Transfer.MAX_REASON ? r.substring(0, Transfer.MAX_REASON) : r));
		}
		return Optional.empty();
	}
}
