package dev.nextech.mod.sync;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Server → client: the server's authoritative view of one device, sent when a player inspects
 * it. This is real Minecraft networking (not the simulated network). Sizes are bounded on decode.
 *
 * @param deviceId     the device id
 * @param typeId       the device type id
 * @param status       the registry status
 * @param dimension    the dimension id
 * @param pos          the host position
 * @param owner        the owner name or UUID, or an empty string
 * @param capabilities ids of exposed capabilities
 * @param diagnostics  "label: value" lines
 */
public record DeviceSnapshotPayload(UUID deviceId, String typeId, String status, String dimension, BlockPos pos, String owner,
		List<String> capabilities, List<String> diagnostics) implements CustomPacketPayload {
	private static final int MAX_STRING = 256;
	private static final int MAX_LINES = 64;

	/** Payload type id. */
	public static final Type<DeviceSnapshotPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("nextech", "device_snapshot"));
	/** Stream codec. */
	public static final StreamCodec<FriendlyByteBuf, DeviceSnapshotPayload> CODEC =
			CustomPacketPayload.codec(DeviceSnapshotPayload::write, DeviceSnapshotPayload::read);

	private void write(FriendlyByteBuf buf) {
		buf.writeUUID(deviceId);
		buf.writeUtf(typeId, MAX_STRING);
		buf.writeUtf(status, MAX_STRING);
		buf.writeUtf(dimension, MAX_STRING);
		buf.writeBlockPos(pos);
		buf.writeUtf(owner, MAX_STRING);
		writeLines(buf, capabilities);
		writeLines(buf, diagnostics);
	}

	private static DeviceSnapshotPayload read(FriendlyByteBuf buf) {
		return new DeviceSnapshotPayload(buf.readUUID(), buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING),
				buf.readBlockPos(), buf.readUtf(MAX_STRING), readLines(buf), readLines(buf));
	}

	private static void writeLines(FriendlyByteBuf buf, List<String> lines) {
		int n = Math.min(lines.size(), MAX_LINES);
		buf.writeVarInt(n);
		for (int i = 0; i < n; i++) {
			String line = lines.get(i);
			buf.writeUtf(line.length() > MAX_STRING ? line.substring(0, MAX_STRING) : line, MAX_STRING);
		}
	}

	private static List<String> readLines(FriendlyByteBuf buf) {
		int n = buf.readVarInt();
		if (n < 0 || n > MAX_LINES) {
			throw new IllegalArgumentException("Too many lines in device snapshot: " + n);
		}
		List<String> lines = new ArrayList<>(n);
		for (int i = 0; i < n; i++) {
			lines.add(buf.readUtf(MAX_STRING));
		}
		return List.copyOf(lines);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
