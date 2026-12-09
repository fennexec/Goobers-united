package dev.nextech.mod.sync;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DeviceSnapshotPayloadTest {
	@Test
	void roundTripsAndBoundsLists() {
		DeviceSnapshotPayload p = new DeviceSnapshotPayload(UUID.randomUUID(), "nextech:diagnostic_device", "ACTIVE",
				"minecraft:overworld", new BlockPos(1, -2, 3), "", List.of("nextech:diagnostics"), List.of("a: b"));
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		DeviceSnapshotPayload.CODEC.encode(buf, p);
		assertEquals(p, DeviceSnapshotPayload.CODEC.decode(buf));

		DeviceSnapshotPayload big = new DeviceSnapshotPayload(UUID.randomUUID(), "t", "s", "d", BlockPos.ZERO, "",
				Collections.nCopies(500, "x"), List.of());
		FriendlyByteBuf buf2 = new FriendlyByteBuf(Unpooled.buffer());
		DeviceSnapshotPayload.CODEC.encode(buf2, big);
		assertEquals(64, DeviceSnapshotPayload.CODEC.decode(buf2).capabilities().size(), "encoder truncates");

		FriendlyByteBuf hostile = new FriendlyByteBuf(Unpooled.buffer());
		hostile.writeUUID(UUID.randomUUID());
		hostile.writeUtf("t");
		hostile.writeUtf("s");
		hostile.writeUtf("d");
		hostile.writeBlockPos(BlockPos.ZERO);
		hostile.writeUtf("");
		hostile.writeVarInt(1_000_000);
		assertThrows(IllegalArgumentException.class, () -> DeviceSnapshotPayload.CODEC.decode(hostile), "decoder rejects oversized lists");
	}
}
