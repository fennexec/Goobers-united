package dev.nextech.api.network;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

/**
 * The immutable bytes a message carries, at most {@link NetworkLimits#MAX_PAYLOAD_BYTES}. An engine
 * may accept less (see {@link MessageLimits#maxPayloadBytes()}).
 */
public final class MessagePayload {
	/** The empty payload. */
	public static final MessagePayload EMPTY = new MessagePayload(new byte[0]);

	private final byte[] bytes;

	private MessagePayload(byte[] bytes) {
		this.bytes = bytes;
	}

	/**
	 * Copies bytes into a payload.
	 *
	 * @param bytes the bytes
	 * @return the payload
	 * @throws IllegalArgumentException if there are more than {@link NetworkLimits#MAX_PAYLOAD_BYTES}
	 */
	public static MessagePayload of(byte[] bytes) {
		Objects.requireNonNull(bytes, "bytes");
		if (bytes.length > NetworkLimits.MAX_PAYLOAD_BYTES) {
			throw new IllegalArgumentException("Payload larger than " + NetworkLimits.MAX_PAYLOAD_BYTES + " bytes: " + bytes.length);
		}
		return bytes.length == 0 ? EMPTY : new MessagePayload(bytes.clone());
	}

	/**
	 * Encodes text as UTF-8.
	 *
	 * @param text the text
	 * @return the payload
	 * @throws IllegalArgumentException if the encoding is larger than {@link NetworkLimits#MAX_PAYLOAD_BYTES}
	 */
	public static MessagePayload ofUtf8(String text) {
		return of(text.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * Returns the size in bytes.
	 *
	 * @return the size
	 */
	public int size() {
		return bytes.length;
	}

	/**
	 * Returns one byte.
	 *
	 * @param index the position, 0 to {@code size() - 1}
	 * @return the byte
	 */
	public byte byteAt(int index) {
		return bytes[index];
	}

	/**
	 * Returns a copy of the bytes.
	 *
	 * @return the bytes
	 */
	public byte[] toByteArray() {
		return bytes.clone();
	}

	/**
	 * Decodes the bytes as UTF-8 (malformed input is replaced).
	 *
	 * @return the text
	 */
	public String asUtf8() {
		return new String(bytes, StandardCharsets.UTF_8);
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof MessagePayload p && Arrays.equals(bytes, p.bytes);
	}

	@Override
	public int hashCode() {
		return Arrays.hashCode(bytes);
	}

	@Override
	public String toString() {
		return "MessagePayload[" + bytes.length + " bytes]";
	}
}
