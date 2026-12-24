package dev.malady.client.device;

import dev.malady.Malady;
import dev.malady.device.DeviceSounds;
import dev.malady.device.Devices;
import dev.malady.food.MaladyItems;
import dev.malady.treatment.Kept;
import dev.malady.water.Water;
import dev.malady.water.WaterVessel;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.model.loading.v1.ExtraModelKey;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.SimpleUnbakedExtraModel;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.BlockRenderLayerMap;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** What the devices show, and the tooltips of what they make. */
public final class DeviceClient {
	static final ExtraModelKey<BlockStateModel> FRIDGE_DOOR = ExtraModelKey.create(() -> "malady fridge door");
	static final ExtraModelKey<BlockStateModel> STERILIZER_DOOR = ExtraModelKey.create(() -> "malady sterilizer door");
	static final ExtraModelKey<BlockStateModel> CENTRAL_FAN = ExtraModelKey.create(() -> "malady central air fan");

	private DeviceClient() {
	}

	public static void register() {
		BlockRenderLayerMap.putBlock(Devices.WATER_PURIFIER, ChunkSectionLayer.TRANSLUCENT);
		BlockRenderLayerMap.putBlock(Devices.CENTRAL_AIR, ChunkSectionLayer.CUTOUT); // the guard of the fan
		ModelLoadingPlugin.register(context -> {
			context.addModel(FRIDGE_DOOR, SimpleUnbakedExtraModel.blockStateModel(Malady.id("block/medical_fridge_door")));
			context.addModel(STERILIZER_DOOR, SimpleUnbakedExtraModel.blockStateModel(Malady.id("block/sterilizer_door")));
			context.addModel(CENTRAL_FAN, SimpleUnbakedExtraModel.blockStateModel(Malady.id("block/central_air_fan")));
		});
		BlockEntityRendererRegistry.register(Devices.MEDICAL_FRIDGE_ENTITY, context -> new CabinetRenderer<>(context, FRIDGE_DOOR, 0.2f, 100, CabinetRenderer.SHELVES,
				(fridge, partialTick) -> fridge.door(partialTick)));
		BlockEntityRendererRegistry.register(Devices.STERILIZER_ENTITY, context -> new CabinetRenderer<>(context, STERILIZER_DOOR, 2.2f, 115, CabinetRenderer.TRAY,
				(sterilizer, partialTick) -> sterilizer.door(partialTick)));
		BlockEntityRendererRegistry.register(Devices.PATIENT_MONITOR_ENTITY, MonitorRenderer::new);
		BlockEntityRendererRegistry.register(Devices.CLIMATE_ENTITY, ThermostatRenderer::new);
		BlockEntityRendererRegistry.register(Devices.CENTRAL_AIR_ENTITY, CentralAirRenderer::new);
		ClientTickEvents.END_CLIENT_TICK.register(HiddenDuctRenderer::tick);
		DeviceSounds.player(DeviceLoops::keep);
		ClientTickEvents.END_CLIENT_TICK.register(DeviceLoops::tick);
		ItemTooltipCallback.EVENT.register(DeviceClient::addTooltip);
	}

	private static void addTooltip(ItemStack stack, Item.TooltipContext context, TooltipFlag flag, List<Component> lines) {
		if (stack.has(Kept.STERILE)) {
			lines.add(Math.min(1, lines.size()), Component.translatable("malady.sterile").withStyle(ChatFormatting.AQUA));
		}
		Minecraft client = Minecraft.getInstance();
		if (client.level == null) {
			return;
		}
		long left = Kept.left(stack, client.level.getGameTime());
		if (stack.is(MaladyItems.EMPTY_BLOOD_BAG)) {
			hint(lines, "malady.blood.empty");
		} else if (stack.is(MaladyItems.BLOOD_BAG)) {
			lines.add(left > 0 ? Component.translatable("malady.blood.keeps", time(left)).withStyle(ChatFormatting.GREEN)
					: Component.translatable("malady.blood.spoiled").withStyle(ChatFormatting.RED));
			hint(lines, "malady.blood.full");
		} else if (stack.is(MaladyItems.COLD_PACK)) {
			lines.add(left > 0 ? Component.translatable("malady.cold_pack.cold", time(left)).withStyle(ChatFormatting.AQUA)
					: Component.translatable("malady.cold_pack.warm").withStyle(ChatFormatting.GRAY));
			hint(lines, "malady.cold_pack.hint");
		} else if (stack.getItem() instanceof WaterVessel vessel) {
			Water water = stack.get(Water.COMPONENT);
			lines.add(water == null ? Component.translatable("malady.water.none").withStyle(ChatFormatting.GRAY)
					: Component.translatable(water.clean() ? "malady.water.clean" : "malady.water.dirty", water.drinks(), vessel.capacity())
							.withStyle(water.clean() ? ChatFormatting.AQUA : ChatFormatting.GOLD));
			hint(lines, stack.is(MaladyItems.CANTEEN) ? "malady.canteen.hint" : stack.is(MaladyItems.WATERSKIN) ? "malady.waterskin.hint" : "malady.clean_bucket.hint");
		} else if (stack.is(MaladyItems.WATER_FILTER)) {
			hint(lines, "malady.filter.hint");
		} else if (stack.is(net.minecraft.world.item.Items.WATER_BUCKET)) {
			hint(lines, "malady.bucket.hint");
		} else if (stack.is(Devices.CENTRAL_AIR.asItem())) {
			hint(lines, "malady.central.hint");
		} else if (stack.is(Devices.AIR_DUCT.asItem())) {
			hint(lines, "malady.duct.hint");
		} else if (stack.is(Devices.AIR_CONDITIONER.asItem())) {
			hint(lines, "malady.conditioner.hint");
		} else if (stack.is(Devices.AIR_VENT.asItem())) {
			hint(lines, "malady.vent.hint");
		}
	}

	private static void hint(List<Component> lines, String key) {
		lines.add(Component.translatable(key).withStyle(ChatFormatting.DARK_GRAY));
	}

	private static String time(long ticks) {
		return ticks / 1200 + ":" + String.format("%02d", ticks / 20 % 60);
	}
}
