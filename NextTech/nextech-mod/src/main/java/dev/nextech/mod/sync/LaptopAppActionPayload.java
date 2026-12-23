package dev.nextech.mod.sync;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Client → server: a laptop app request. The window lifecycle: {@code open} (a new window: fresh
 * session), {@code focus} (its window got the focus: its session becomes the one whose view the
 * server sends), {@code blur} (no app window has the focus), {@code close} (its window closed: the
 * session ends) and {@code close_all} (the screen closed: every session ends). Anything else is a
 * button's action, handed to the app with the form's texts. Nothing in it is trusted.
 *
 * @param pos    the laptop
 * @param app    the app's id
 * @param action the action
 * @param fields field texts by id (at most {@link #MAX_FIELDS})
 */
public record LaptopAppActionPayload(BlockPos pos, String app, String action, Map<String, String> fields) implements CustomPacketPayload {
	/** Most fields. */
	public static final int MAX_FIELDS = 4;
	private static final int MAX_TEXT = 128;
	/** Opens the app in a new window (a fresh session). */
	public static final String OPEN = "open";
	/** The app's window got the focus. */
	public static final String FOCUS = "focus";
	/** No app window has the focus (the app id is ignored). */
	public static final String BLUR = "blur";
	/** The app's window closed. */
	public static final String CLOSE = "close";
	/** Every window closed (the app id is ignored). */
	public static final String CLOSE_ALL = "close_all";

	/** Payload type id. */
	public static final Type<LaptopAppActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("nextech", "laptop_app_action"));
	/** Stream codec. */
	public static final StreamCodec<FriendlyByteBuf, LaptopAppActionPayload> CODEC =
			CustomPacketPayload.codec(LaptopAppActionPayload::write, LaptopAppActionPayload::read);

	public LaptopAppActionPayload {
		fields = Map.copyOf(fields);
	}

	private void write(FriendlyByteBuf buf) {
		buf.writeBlockPos(pos);
		buf.writeUtf(app, 64);
		buf.writeUtf(cut(action), MAX_TEXT);
		int n = Math.min(fields.size(), MAX_FIELDS);
		buf.writeVarInt(n);
		fields.entrySet().stream().limit(n).forEach(e -> {
			buf.writeUtf(cut(e.getKey()), MAX_TEXT);
			buf.writeUtf(cut(e.getValue()), MAX_TEXT);
		});
	}

	private static LaptopAppActionPayload read(FriendlyByteBuf buf) {
		BlockPos pos = buf.readBlockPos();
		String app = buf.readUtf(64);
		String action = buf.readUtf(MAX_TEXT);
		int n = buf.readVarInt();
		if (n < 0 || n > MAX_FIELDS) {
			throw new IllegalArgumentException("Too many laptop app fields: " + n);
		}
		Map<String, String> fields = new LinkedHashMap<>();
		for (int i = 0; i < n; i++) {
			fields.put(buf.readUtf(MAX_TEXT), buf.readUtf(MAX_TEXT));
		}
		return new LaptopAppActionPayload(pos, app, action, fields);
	}

	private static String cut(String s) {
		return s.length() > MAX_TEXT ? s.substring(0, MAX_TEXT) : s;
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
