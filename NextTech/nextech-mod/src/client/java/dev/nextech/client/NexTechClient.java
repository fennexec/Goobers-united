package dev.nextech.client;

import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.sync.DeviceSnapshotPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.Optional;

/**
 * Client entrypoint. Client-only code lives in this source set so a dedicated server never
 * loads it. The client never makes identity decisions; it only displays server data.
 */
public final class NexTechClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(DeviceSnapshotPayload.TYPE, (payload, context) -> show(context.client(), payload));
	}

	private static void show(Minecraft client, DeviceSnapshotPayload payload) {
		if (client.level == null) {
			return;
		}
		Optional<DeviceId> mirror = client.level.getBlockEntity(payload.pos()) instanceof DeviceHostBlockEntity host
				? host.clientDeviceId() : Optional.empty();
		boolean inSync = mirror.map(id -> id.uuid().equals(payload.deviceId())).orElse(false);

		line(client, Component.literal("[NexTech] Device " + payload.deviceId()).withStyle(ChatFormatting.AQUA));
		line(client, Component.literal(" type " + payload.typeId() + ", status " + payload.status()));
		line(client, Component.literal(" at " + payload.dimension() + " " + payload.pos().toShortString()
				+ (payload.owner().isEmpty() ? "" : ", owner " + payload.owner())));
		line(client, Component.literal(" capabilities: " + (payload.capabilities().isEmpty() ? "none" : String.join(", ", payload.capabilities()))));
		for (String diagnostic : payload.diagnostics()) {
			line(client, Component.literal("  " + diagnostic).withStyle(ChatFormatting.GRAY));
		}
		line(client, Component.literal(" client mirror: " + (inSync ? "in sync" : "MISMATCH (" + mirror.map(Object::toString).orElse("none") + ")"))
				.withStyle(inSync ? ChatFormatting.GREEN : ChatFormatting.RED));
	}

	private static void line(Minecraft client, Component text) {
		client.gui.getChat().addMessage(text);
	}
}
