package dev.nextech.gametest;

import dev.nextech.api.capability.CapabilityContainer;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import dev.nextech.api.NexTechApi;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.energy.EnergyCableType;
import dev.nextech.api.feature.DeviceFeatures;
import dev.nextech.api.feature.Feature;
import dev.nextech.api.feature.FeatureResult;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.laptop.AppContext;
import dev.nextech.api.laptop.AppPage;
import dev.nextech.api.laptop.LaptopApp;
import dev.nextech.api.plugin.NexTechPlugin;
import dev.nextech.api.plugin.NexTechRegistrar;
import dev.nextech.mod.api.HiddenCableItem;
import dev.nextech.mod.api.ItemCharger;
import dev.nextech.mod.api.ItemCharging;
import dev.nextech.mod.api.NexTechTab;
import dev.nextech.mod.device.DeviceHostBlock;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import dev.nextech.mod.laptop.LaptopApps;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** <b>Test only</b> (M14): {@code nextech-gametest:smart_door}, a device of "another mod" with every kind of feature. */
public final class TestFeatureContent implements ModInitializer, NexTechPlugin {
	/** Its type: a lock to set, a level, a bell, a button and a state with more values than one row of buttons. */
	public static final DeviceType DOOR_TYPE = DeviceType.builder(NamespacedId.of("nextech-gametest", "smart_door"))
			.feature(Feature.setting("lock", "open", "closed"))
			.feature(Feature.level("tank"))
			.feature(Feature.command("ring", "short", "long"))
			.feature(Feature.event("pressed"))
			.feature(Feature.state("light", "red", "orange", "yellow", "green", "blue"))
			.build();

	private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("nextech-gametest", "smart_door");
	private static final ResourceKey<Block> KEY = ResourceKey.create(Registries.BLOCK, ID);

	/** The block. */
	public static DoorBlock DOOR;
	/** Its block entity type. */
	public static BlockEntityType<DoorBlockEntity> DOOR_BLOCK_ENTITY;

	/** Its energy. */
	public static final DataComponentType<Long> ENERGY = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
			ResourceLocation.fromNamespaceAndPath("nextech-gametest", "energy"),
			DataComponentType.<Long>builder().persistent(Codec.LONG).networkSynchronized(ByteBufCodecs.VAR_LONG).build());
	/** A battery cell for the charging pad. */
	public static final Item CELL = item("cell");
	/** An item whose charger always fails. */
	public static final Item FAULTY = item("faulty_cell");

	/** A thick fluid of "another mod". */
	public static final dev.nextech.mod.api.StoredFluid DIESEL = dev.nextech.mod.api.StoredFluid.register(
			ResourceLocation.fromNamespaceAndPath("nextech-gametest", "diesel"), new dev.nextech.mod.api.StoredFluid.Settings(0xC9A227).viscosity(9000));

	/** A weak cable of "another mod"; {@code -Dnextech.test.nocable=true} plays a world whose mod was removed. */
	public static final EnergyCableType THIN = new EnergyCableType(NamespacedId.of("nextech-gametest", "thin_cable"), "Thin", 16, 0xFF55FF);
	/** Its item. */
	public static final Item THIN_CABLE = Boolean.getBoolean("nextech.test.nocable") ? null : thin();

	private static Item thin() {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("nextech-gametest", "thin_cable"));
		return Registry.register(BuiltInRegistries.ITEM, key, new HiddenCableItem(THIN, new Item.Properties().setId(key)));
	}

	private static Item item(String name) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("nextech-gametest", name));
		return Registry.register(BuiltInRegistries.ITEM, key, new Item(new Item.Properties().setId(key)));
	}

	@Override
	public void onInitialize() {
		ItemCharging.register(CELL, 2000, ENERGY);
		ItemCharging.register(FAULTY, new ItemCharger() {
			@Override
			public Charge read(ServerLevel level, ItemStack stack) {
				throw new IllegalStateException("test: a faulty charger");
			}

			@Override
			public void charge(ServerLevel level, ItemStack stack, long fe, @Nullable UUID owner) {
			}
		});
		ItemGroupEvents.modifyEntriesEvent(NexTechTab.KEY).register(entries -> entries.accept(CELL));
		DOOR = Registry.register(BuiltInRegistries.BLOCK, KEY, new DoorBlock(BlockBehaviour.Properties.of().setId(KEY)));
		DOOR_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, ID, FabricBlockEntityTypeBuilder.create(DoorBlockEntity::new, DOOR).build());
	}

	@Override
	public void register(NexTechRegistrar registrar) {
		registrar.deviceType(DOOR_TYPE);
		if (THIN_CABLE != null) {
			registrar.energyCable(THIN);
		}
		registrar.laptopApp(new DoorsApp());
		if ("features".equals(System.getenv("NEXTECH_CLIENT_ONLY"))) { // the pictures show the most apps there can be
			for (int i = 1; i < LaptopApps.MAX_ADDON_APPS; i++) {
				registrar.laptopApp(new FillerApp(i));
			}
		}
	}

	/** An app with a page to choose from, one with buttons and a field, and actions named like window requests. */
	static final class DoorsApp implements LaptopApp {
		static final NamespacedId ID = NamespacedId.of("nextech-gametest", "doors");
		static boolean faulty;
		static String sent = "";

		@Override
		public NamespacedId id() {
			return ID;
		}

		@Override
		public String title() {
			return "Doors";
		}

		@Override
		public String icon() {
			return "minecraft:oak_door";
		}

		@Override
		public String notifications() {
			return "doors left open";
		}

		@Override
		public AppPage page(AppContext context) {
			if (faulty) {
				throw new IllegalStateException("test: a faulty app");
			}
			AppPage.Builder page = AppPage.builder("Doors");
			if (context.state().isEmpty()) {
				page.heading("Your doors");
				context.devices().stream().filter(d -> d.typeId().equals(DOOR_TYPE.id())).forEach(d -> page.value("Door", d.location().x() + " " + d.location().z(),
						AppPage.Tone.TEXT, new AppPage.Button("Show", "show:" + d.id())));
				return page.build();
			}
			DeviceId id = DeviceId.parse(context.state());
			boolean may = context.mayChange(id);
			String lock = features(id).map(f -> f.state("lock")).orElse("away");
			return page.text("One door", AppPage.Tone.DIM, new AppPage.Button("Back", "back"))
					.value("Lock", lock, lock.equals("open") ? AppPage.Tone.WARN : AppPage.Tone.GOOD, new AppPage.Button("Unlock", "open", may && lock.equals("closed")),
							new AppPage.Button("Lock", "close", may && lock.equals("open")))
					.field("note", "Note", "", 8).submit(new AppPage.Button("Tell me", "tell")).build();
		}

		@Override
		public void press(AppContext context, String action, Map<String, String> fields) {
			switch (action) {
				case "back" -> context.state("");
				case "open", "close" -> {
					FeatureResult r = features(DeviceId.parse(context.state())).orElseThrow().set("lock", action.equals("open") ? "open" : "closed");
					context.message(r.text(), r.done());
				}
				case "tell" -> {
					sent = fields.get("note");
					context.message(NexTechApi.get().notifyLaptop(context.laptop(), ID, "Note from " + context.playerName(), sent, true) ? "Sent" : "Too soon", true);
				}
				default -> context.state(action.substring("show:".length()));
			}
		}

		private static Optional<DeviceFeatures> features(DeviceId id) {
			return NexTechApi.get().devices().flatMap(d -> d.capability(id, NexTechCapabilities.FEATURES));
		}
	}

	private record FillerApp(int number) implements LaptopApp {
		@Override
		public NamespacedId id() {
			return NamespacedId.of("nextech-gametest", "filler_" + number);
		}

		@Override
		public String title() {
			return "Long name " + number;
		}

		@Override
		public AppPage page(AppContext context) {
			return AppPage.builder(title()).build();
		}

		@Override
		public void press(AppContext context, String action, Map<String, String> fields) {
		}
	}

	/** The block. */
	public static final class DoorBlock extends DeviceHostBlock {
		static final MapCodec<DoorBlock> CODEC = simpleCodec(DoorBlock::new);

		DoorBlock(Properties properties) {
			super(properties);
		}

		@Override
		protected MapCodec<? extends DoorBlock> codec() {
			return CODEC;
		}

		@Override
		public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
			return new DoorBlockEntity(pos, state);
		}
	}

	/** The device, with fields a test sets directly. */
	public static final class DoorBlockEntity extends DeviceHostBlockEntity implements DeviceFeatures {
		String lock = "closed";
		String light = "red";
		int tank = 50;
		boolean jammed;
		boolean faulty;
		final List<String> rings = new ArrayList<>();

		DoorBlockEntity(BlockPos pos, BlockState state) {
			super(DOOR_BLOCK_ENTITY, pos, state);
		}

		@Override
		public DeviceType deviceType() {
			return DOOR_TYPE;
		}

		@Override
		protected void buildCapabilities(CapabilityContainer.Builder builder) {
			builder.add(NexTechCapabilities.FEATURES, this);
		}

		@Override
		public String state(String feature) {
			if (faulty) {
				throw new IllegalStateException("test: a faulty addon");
			}
			return feature.equals("lock") ? lock : light;
		}

		@Override
		public int level(String feature) {
			return tank;
		}

		@Override
		public FeatureResult set(String feature, String value) {
			if (faulty) {
				throw new IllegalStateException("test: a faulty addon");
			}
			if (feature.equals("ring")) {
				rings.add(value);
				return FeatureResult.done("rang " + value);
			}
			if (jammed) {
				return FeatureResult.refused("it is jammed");
			}
			lock = value;
			return FeatureResult.done("lock " + value);
		}
	}
}
