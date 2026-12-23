package dev.nextech.mod.sync;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;
import java.util.UUID;

/**
 * Client → server: a request from a laptop's screen. The server checks everything (distance,
 * power, permissions, rate) before acting; the client decides nothing.
 *
 * @param pos    the laptop
 * @param action what to do
 * @param target a device (ping one, message one); empty for "all"
 * @param number a channel (redstone pulse)
 * @param text   message text or new hostname
 */
public record LaptopActionPayload(BlockPos pos, Action action, Optional<UUID> target, int number, String text) implements CustomPacketPayload {
	/** The position that means the laptop the player uses in the hand; no block is ever there. */
	public static final BlockPos HELD = new BlockPos(0, -2047, 0);
	/** Longest text accepted. */
	public static final int MAX_TEXT = 2200; // a file id and a whole text file (M10: 2,048 bytes, checked on the server); message text is still cleaned to 128

	/** What the screen asks for. */
	public enum Action {
		/** Send a fresh snapshot. */
		REFRESH,
		/** Ping one device, or all reachable ones. */
		PING,
		/** Send a message to a laptop. */
		MESSAGE,
		/** Pulse every terminal on a redstone channel. */
		SIGNAL,
		/** Rename the laptop. */
		RENAME,
		/** Empty the inbox. */
		CLEAR_INBOX,
		/** Switch the laptop off. */
		SHUT_DOWN,
		/** Mark a notification read ({@code number} its id), or all ({@code -1}; {@code text} an app id or "" for every app). */
		NOTE_READ,
		/** Dismiss a notification ({@code number} its id) from this player's view. */
		NOTE_DISMISS,
		/** Dismiss every notification from this player's view. */
		NOTE_CLEAR,
		/** Show a conversation ({@code text} its key, "" for the list) and mark it read on this laptop. */
		OPEN_CHAT,
		/** Send a failed message again ({@code text} the conversation key, {@code number} the message number). */
		RETRY,
		/** Delete a conversation of this laptop ({@code text} its key). */
		DELETE_CHAT,
		/** Save a reachable laptop as a contact ({@code target} its device). */
		ADD_CONTACT,
		/** Rename a saved contact ({@code target} its device, {@code text} the name). */
		RENAME_CONTACT,
		/** Remove a saved contact ({@code target} its device); its conversation stays. */
		REMOVE_CONTACT,
		/** Create a group: {@code text} is its name, a line break, then member device ids separated by spaces (M9.4). */
		GROUP_CREATE,
		/** Write to a group: {@code text} is its key, a line break, then the message. */
		GROUP_MESSAGE,
		/** Rename a group this laptop owns: {@code text} is its key, a line break, then the name. */
		GROUP_RENAME,
		/** Add a laptop to a group this laptop owns ({@code text} its key, {@code target} the laptop). */
		GROUP_ADD,
		/** Remove a laptop from a group this laptop owns ({@code text} its key, {@code target} the laptop). */
		GROUP_REMOVE,
		/** Leave a group ({@code text} its key). */
		GROUP_LEAVE,
		/** Show a file ({@code text} its id, "" for none): its content is sent with the snapshots (M10). */
		FILE_OPEN,
		/** Create a text file: {@code text} is its name, a line break, then its text. */
		FILE_NEW,
		/** Save this laptop's report as a record file. */
		FILE_REPORT,
		/** Replace a text file's text: {@code text} is its id, a line break, then the text. */
		FILE_SAVE,
		/** Rename a file: {@code text} is its id, a line break, then the name. */
		FILE_RENAME,
		/** Delete a file ({@code text} its id). */
		FILE_DELETE,
		/** Send a file to a reachable laptop ({@code target}): {@code text} is its id, a line break, then the name there. */
		FILE_SEND,
		/** Cancel a transfer being sent ({@code text} its id). */
		TRANSFER_CANCEL,
		/** Retry a failed transfer ({@code text} its id). */
		TRANSFER_RETRY,
		/** The windows on the desktop now ({@code text} a {@code WindowManager.layout()}): kept while the laptop is on. */
		DESK,
		/** The screen of the laptop in the hand closed: it goes to sleep. */
		FOLD
	}

	/** Payload type id. */
	public static final Type<LaptopActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("nextech", "laptop_action"));
	/** Stream codec. */
	public static final StreamCodec<FriendlyByteBuf, LaptopActionPayload> CODEC =
			CustomPacketPayload.codec(LaptopActionPayload::write, LaptopActionPayload::read);

	/**
	 * A request with no arguments.
	 *
	 * @param pos    the laptop
	 * @param action the action
	 * @return the payload
	 */
	public static LaptopActionPayload of(BlockPos pos, Action action) {
		return new LaptopActionPayload(pos, action, Optional.empty(), 0, "");
	}

	private void write(FriendlyByteBuf buf) {
		buf.writeBlockPos(pos);
		buf.writeEnum(action);
		buf.writeBoolean(target.isPresent());
		target.ifPresent(buf::writeUUID);
		buf.writeVarInt(number);
		buf.writeUtf(text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text, MAX_TEXT);
	}

	private static LaptopActionPayload read(FriendlyByteBuf buf) {
		BlockPos pos = buf.readBlockPos();
		Action action = buf.readEnum(Action.class);
		Optional<UUID> target = buf.readBoolean() ? Optional.of(buf.readUUID()) : Optional.empty();
		return new LaptopActionPayload(pos, action, target, buf.readVarInt(), buf.readUtf(MAX_TEXT));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
