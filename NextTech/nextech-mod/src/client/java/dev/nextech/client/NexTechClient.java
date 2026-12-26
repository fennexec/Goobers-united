package dev.nextech.client;

import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.sync.DeviceSnapshotPayload;
import dev.nextech.mod.sync.LaptopScreenPayload;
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
		MovingParts.register();
		FluidClient.register();
		KitClient.register();
		net.minecraft.client.gui.screens.MenuScreens.register(dev.nextech.mod.content.energy.EnergyContent.GENERATOR_MENU, GeneratorScreen::new);
		net.minecraft.client.gui.screens.MenuScreens.register(dev.nextech.mod.content.machine.MachineContent.ELECTRIC_FURNACE_MENU, ProcessorScreen::new);
		net.minecraft.client.gui.screens.MenuScreens.register(dev.nextech.mod.content.machine.MachineContent.CRUSHER_MENU, ProcessorScreen::new);
		net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(dev.nextech.mod.content.machine.MachineContent.CRUSHER_BLOCK_ENTITY, CrusherRenderer::new);
		net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(dev.nextech.mod.content.machine.MachineContent.CHARGING_PAD_BLOCK_ENTITY, ChargingPadRenderer::new);
		dev.nextech.mod.device.DeviceTouch.listener = Reach::touched;
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(LaptopScreens::tick);
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(CableRenderer::tick);
		net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(
				dev.nextech.mod.content.energy.EnergyContent.POWER_SWITCH_BLOCK_ENTITY, LeverRenderer::new);
		net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(
				dev.nextech.mod.content.energy.EnergyContent.CIRCUIT_BREAKER_BLOCK_ENTITY, LeverRenderer::new);
		net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel.register(
				net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("nextech", "battery"), BatteryModel.Unbaked.CODEC);
		net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(
				dev.nextech.mod.content.network.NetworkContent.LAPTOP_BLOCK_ENTITY, LaptopRenderer::new);
		net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(
				dev.nextech.mod.content.network.NetworkContent.TERMINAL_BLOCK_ENTITY, TerminalRenderer::new);
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(LaptopScreens::clear));
		ClientPlayNetworking.registerGlobalReceiver(dev.nextech.mod.sync.CableTypesPayload.TYPE, (payload, context) ->
				dev.nextech.mod.cable.CableTypes.told(payload.kinds()));
		ClientPlayNetworking.registerGlobalReceiver(DeviceSnapshotPayload.TYPE, (payload, context) -> show(context.client(), payload));
		ClientPlayNetworking.registerGlobalReceiver(LaptopScreenPayload.TYPE, (payload, context) -> laptop(context.client(), payload));
		ClientPlayNetworking.registerGlobalReceiver(dev.nextech.mod.sync.LaptopAppPayload.TYPE, (payload, context) -> {
			if (context.client().screen instanceof LaptopScreen screen && screen.pos().equals(payload.pos())) {
				screen.showApp(payload);
			}
		});
	}

	private static void laptop(Minecraft client, LaptopScreenPayload payload) {
		if (client.screen instanceof LaptopScreen screen && screen.pos().equals(payload.pos())) {
			screen.update(payload);
		} else if (payload.open()) {
			LaptopScreens.used(client, payload);
		}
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
