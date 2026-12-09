package dev.nextech.gametest;

import com.mojang.serialization.MapCodec;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.NetworkDevice;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.plugin.NexTechPlugin;
import dev.nextech.api.plugin.NexTechRegistrar;
import dev.nextech.core.capability.SimpleCapabilityContainer;
import dev.nextech.mod.device.DeviceHostBlock;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>Test only</b> (M5.1, D6): {@code nextech-gametest:test_router}, a device host that declares
 * {@link NexTechCapabilities#NETWORK_DEVICE} as a router. It exists only in the GameTest mod; NexTech
 * itself ships no router before its own milestone.
 *
 * <p>Its declaration is read each time admission asks (on every bind and by the re-check sweep).
 * A test can change it <em>for the router at one position only</em> ({@link #setInterfaces},
 * {@link #setThrowing}, {@link #setWithoutCapability}), so routers of other tests are never affected;
 * it restores the default with {@link #reset}. The default: one wired interface in LAN group 0.
 */
public final class TestNetworkContent implements ModInitializer, NexTechPlugin {
	/** The default declaration. */
	public static final List<InterfaceSpec> DEFAULT_INTERFACES = List.of(InterfaceSpec.wired());
	private static final Map<BlockPos, List<InterfaceSpec>> INTERFACES = new ConcurrentHashMap<>();
	private static final Set<BlockPos> THROWING = ConcurrentHashMap.newKeySet();
	private static final Set<BlockPos> WITHOUT_CAPABILITY = ConcurrentHashMap.newKeySet();

	/** Declares other interfaces for the router at an absolute position. */
	public static void setInterfaces(BlockPos pos, List<InterfaceSpec> interfaces) {
		INTERFACES.put(pos.immutable(), List.copyOf(interfaces));
	}

	/** Makes the declaration of the router at an absolute position throw (or not). */
	public static void setThrowing(BlockPos pos, boolean throwing) {
		if (throwing) {
			THROWING.add(pos.immutable());
		} else {
			THROWING.remove(pos.immutable());
		}
	}

	/** A router bound at an absolute position from now on exposes no capability (or does again). */
	public static void setWithoutCapability(BlockPos pos, boolean without) {
		if (without) {
			WITHOUT_CAPABILITY.add(pos.immutable());
		} else {
			WITHOUT_CAPABILITY.remove(pos.immutable());
		}
	}

	/** Restores the default for the router at an absolute position. */
	public static void reset(BlockPos pos) {
		INTERFACES.remove(pos);
		THROWING.remove(pos);
		WITHOUT_CAPABILITY.remove(pos);
	}

	/** The test router's device type. */
	public static final DeviceType TEST_ROUTER_TYPE = DeviceType.builder(NamespacedId.of("nextech-gametest", "test_router"))
			.capability(NexTechCapabilities.NETWORK_DEVICE)
			.build();

	private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("nextech-gametest", "test_router");
	private static final ResourceKey<Block> BLOCK_KEY = ResourceKey.create(Registries.BLOCK, ID);

	/** The test router block (registered by {@link #onInitialize}). */
	public static TestRouterBlock TEST_ROUTER;
	/** Its block entity type. */
	public static BlockEntityType<TestRouterBlockEntity> TEST_ROUTER_BLOCK_ENTITY;

	@Override
	public void onInitialize() {
		TEST_ROUTER = Registry.register(BuiltInRegistries.BLOCK, BLOCK_KEY, new TestRouterBlock(BlockBehaviour.Properties.of().setId(BLOCK_KEY)));
		TEST_ROUTER_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, ID,
				FabricBlockEntityTypeBuilder.create(TestRouterBlockEntity::new, TEST_ROUTER).build());
	}

	@Override
	public void register(NexTechRegistrar registrar) {
		registrar.deviceType(TEST_ROUTER_TYPE);
	}

	/** The test router block. */
	public static final class TestRouterBlock extends DeviceHostBlock {
		static final MapCodec<TestRouterBlock> CODEC = simpleCodec(TestRouterBlock::new);

		TestRouterBlock(Properties properties) {
			super(properties);
		}

		@Override
		protected MapCodec<? extends TestRouterBlock> codec() {
			return CODEC;
		}

		@Override
		public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
			return new TestRouterBlockEntity(pos, state);
		}
	}

	/** The test router's host. */
	public static final class TestRouterBlockEntity extends DeviceHostBlockEntity {
		TestRouterBlockEntity(BlockPos pos, BlockState state) {
			super(TEST_ROUTER_BLOCK_ENTITY, pos, state);
		}

		@Override
		public DeviceType deviceType() {
			return TEST_ROUTER_TYPE;
		}

		@Override
		protected void buildCapabilities(SimpleCapabilityContainer.Builder builder) {
			BlockPos pos = getBlockPos().immutable();
			if (WITHOUT_CAPABILITY.contains(pos)) {
				return;
			}
			builder.add(NexTechCapabilities.NETWORK_DEVICE, new NetworkDevice() {
				@Override
				public NetworkRole role() {
					if (THROWING.contains(pos)) {
						throw new IllegalStateException("test router declaration fails");
					}
					return NetworkRole.ROUTER;
				}

				@Override
				public List<InterfaceSpec> interfaces() {
					return INTERFACES.getOrDefault(pos, DEFAULT_INTERFACES);
				}
			});
		}
	}
}
