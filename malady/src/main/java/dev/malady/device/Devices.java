package dev.malady.device;

import dev.malady.Malady;
import dev.nextech.mod.api.NexTechTab;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** The electrical devices: blocks, items, block entities and sounds. Survival never requires them. */
public final class Devices {
	private static final List<Item> ITEMS = new ArrayList<>();

	public static final SoundEvent MONITOR_BEEP = sound("monitor_beep");
	public static final SoundEvent MONITOR_ALARM = sound("monitor_alarm");
	public static final SoundEvent HUM = sound("device_hum");
	public static final SoundEvent FAN = sound("device_fan");
	public static final SoundEvent STEAM = sound("sterilizer_steam");
	public static final SoundEvent STERILIZER_DONE = sound("sterilizer_done");

	public static final Block WATER_PURIFIER = block("water_purifier", 0, properties -> new WaterPurifierBlock(properties, Block.box(1, 0, 1, 15, 16, 15)));
	public static final Block STERILIZER = block("sterilizer", 7, properties -> new DeviceBlock(properties, Block.box(1, 0, 1, 15, 14, 15), false, Sterilizer::new));
	public static final Block MEDICAL_FRIDGE = block("medical_fridge", 8, properties -> new DeviceBlock(properties, Block.box(0, 0, 1, 16, 16, 16), false, MedicalFridge::new));
	public static final Block PATIENT_MONITOR = block("patient_monitor", 6, properties -> new DeviceBlock(properties,
			Shapes.or(Block.box(4, 0, 5, 12, 3, 11), Block.box(1, 3, 5, 15, 14, 10)), false, PatientMonitor::new));
	public static final Block ROOM_HEATER = block("room_heater", 9, properties -> new DeviceBlock(properties, Block.box(1, 0, 4, 15, 14, 12), false, Devices::climate));
	public static final Block AIR_CONDITIONER = block("air_conditioner", 0, properties -> new DeviceBlock(properties, Block.box(0, 7, 0, 16, 15, 6), true, Devices::climate));
	public static final Block CENTRAL_AIR = block("central_air", 5, properties -> new DeviceBlock(properties, Shapes.block(), false, CentralAir::new));
	public static final Block AIR_DUCT = block("air_duct", 0, AirDuct::new);
	public static final Block AIR_VENT = block("air_vent", 0, AirVent::new);

	public static final BlockEntityType<WaterPurifier> WATER_PURIFIER_ENTITY = entity("water_purifier", WaterPurifier::new, WATER_PURIFIER);
	public static final BlockEntityType<Sterilizer> STERILIZER_ENTITY = entity("sterilizer", Sterilizer::new, STERILIZER);
	public static final BlockEntityType<MedicalFridge> MEDICAL_FRIDGE_ENTITY = entity("medical_fridge", MedicalFridge::new, MEDICAL_FRIDGE);
	public static final BlockEntityType<PatientMonitor> PATIENT_MONITOR_ENTITY = entity("patient_monitor", PatientMonitor::new, PATIENT_MONITOR);
	public static final BlockEntityType<ClimateDevice> CLIMATE_ENTITY = entity("climate_device", Devices::climate, ROOM_HEATER, AIR_CONDITIONER);
	public static final BlockEntityType<CentralAir> CENTRAL_AIR_ENTITY = entity("central_air", CentralAir::new, CENTRAL_AIR);
	public static final BlockEntityType<AirVentEntity> AIR_VENT_ENTITY = entity("air_vent", AirVentEntity::new, AIR_VENT);

	private Devices() {
	}

	private static ClimateDevice climate(BlockPos pos, BlockState state) {
		return new ClimateDevice(Devices.CLIMATE_ENTITY, pos, state);
	}

	private static SoundEvent sound(String id) {
		return Registry.register(BuiltInRegistries.SOUND_EVENT, Malady.id(id), SoundEvent.createVariableRangeEvent(Malady.id(id)));
	}

	/** @param light while it is at work */
	private static Block block(String id, int light, Function<BlockBehaviour.Properties, Block> factory) {
		Block block = Registry.register(BuiltInRegistries.BLOCK, Malady.id(id), factory.apply(BlockBehaviour.Properties.of()
				.setId(ResourceKey.create(Registries.BLOCK, Malady.id(id))).strength(2.5f).sound(SoundType.METAL).requiresCorrectToolForDrops().noOcclusion()
				.lightLevel(state -> light > 0 && state.getValue(DeviceBlock.LIT) ? light : 0)));
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Malady.id(id));
		ITEMS.add(Registry.register(BuiltInRegistries.ITEM, key, block instanceof AirDuct ? new AirDuctItem(block, new Item.Properties().setId(key).useBlockDescriptionPrefix())
				: new BlockItem(block, new Item.Properties().setId(key).useBlockDescriptionPrefix())));
		return block;
	}

	private static <T extends BlockEntity> BlockEntityType<T> entity(String id, FabricBlockEntityTypeBuilder.Factory<T> factory, Block... blocks) {
		return Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Malady.id(id), FabricBlockEntityTypeBuilder.create(factory, blocks).build());
	}

	public static List<Item> items() {
		return List.copyOf(ITEMS);
	}

	/** Both in Malady's tab and with NexTech's machines. */
	public static void register() {
		HiddenDucts.register();
		ItemGroupEvents.modifyEntriesEvent(NexTechTab.KEY).register(entries -> ITEMS.forEach(entries::accept));
	}
}
