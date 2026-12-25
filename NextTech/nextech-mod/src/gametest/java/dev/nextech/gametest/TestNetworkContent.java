package dev.nextech.gametest;

import com.mojang.serialization.MapCodec;
import dev.nextech.api.capability.CapabilityContainer;
import dev.nextech.api.capability.CapabilityKey;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.InterfaceSpec;
import dev.nextech.api.network.Message;
import dev.nextech.api.network.MessageHandler;
import dev.nextech.api.network.MessageReceiver;
import dev.nextech.api.network.NetworkDevice;
import dev.nextech.api.network.NetworkEndpoint;
import dev.nextech.api.network.NetworkLimits;
import dev.nextech.api.network.NetworkRole;
import dev.nextech.api.network.NetworkSender;
import dev.nextech.api.plugin.NexTechPlugin;
import dev.nextech.api.plugin.NexTechRegistrar;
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
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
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
 *
 * <p>M5.2: {@code nextech-gametest:test_endpoint}, an endpoint that declares
 * {@link NexTechCapabilities#MESSAGE_RECEIVER} and {@link NexTechCapabilities#NETWORK_SENDER}. It records
 * the messages it receives and the endpoints it is given, by absolute position; a test can make the
 * endpoint at one position share a sender object with others ({@link #setSharedSender}) or declare too
 * many handlers ({@link #setInvalidHandlers}). It registers nothing by hand.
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

	// ------------------------------------------------------------------ test endpoint (M5.2)

	/** The channel the test endpoint listens on. */
	public static final NamespacedId PROBE = NamespacedId.of("nextech-gametest", "probe");
	private static final Map<BlockPos, List<Message>> RECEIVED = new ConcurrentHashMap<>();
	private static final Map<BlockPos, List<NetworkEndpoint>> ENDPOINTS = new ConcurrentHashMap<>();
	private static final Map<BlockPos, String> SHARED_GROUP = new ConcurrentHashMap<>();
	private static final Map<String, NetworkSender> SHARED_SENDERS = new ConcurrentHashMap<>();
	private static final Set<BlockPos> INVALID_HANDLERS = ConcurrentHashMap.newKeySet();

	/** Messages the test endpoint at an absolute position received. */
	public static List<Message> received(BlockPos pos) {
		return RECEIVED.computeIfAbsent(pos.immutable(), p -> new CopyOnWriteArrayList<>());
	}

	/** Endpoints given to the test endpoint at an absolute position, oldest first. */
	public static List<NetworkEndpoint> endpoints(BlockPos pos) {
		return ENDPOINTS.computeIfAbsent(pos.immutable(), p -> new CopyOnWriteArrayList<>());
	}

	/** The test endpoint at an absolute position bound from now on shares the sender object of {@code group} (null: its own). */
	public static void setSharedSender(BlockPos pos, @Nullable String group) {
		if (group == null) {
			SHARED_GROUP.remove(pos.immutable());
		} else {
			SHARED_GROUP.put(pos.immutable(), group);
		}
	}

	/** The test endpoint at an absolute position bound from now on declares more handlers than allowed (or not). */
	public static void setInvalidHandlers(BlockPos pos, boolean invalid) {
		if (invalid) {
			INVALID_HANDLERS.add(pos.immutable());
		} else {
			INVALID_HANDLERS.remove(pos.immutable());
		}
	}

	private static final Set<BlockPos> SERVICE_CLIENTS = ConcurrentHashMap.newKeySet();
	private static final Set<BlockPos> SERVICE_IMPOSTORS = ConcurrentHashMap.newKeySet();

	/** The test endpoint at an absolute position bound from now on also receives service requests (M11.2), or not. */
	public static void setServiceImpostor(BlockPos pos, boolean impostor) {
		if (impostor) {
			SERVICE_IMPOSTORS.add(pos.immutable());
		} else {
			SERVICE_IMPOSTORS.remove(pos.immutable());
		}
	}

	/** The test endpoint at an absolute position bound from now on also receives service replies (M11), or not. */
	public static void setServiceClient(BlockPos pos, boolean client) {
		if (client) {
			SERVICE_CLIENTS.add(pos.immutable());
		} else {
			SERVICE_CLIENTS.remove(pos.immutable());
		}
	}

	/** Forgets everything recorded for and set on the test endpoint at an absolute position. */
	public static void resetEndpoint(BlockPos pos) {
		RECEIVED.remove(pos);
		ENDPOINTS.remove(pos);
		SHARED_GROUP.remove(pos);
		INVALID_HANDLERS.remove(pos);
		SERVICE_CLIENTS.remove(pos);
		SERVICE_IMPOSTORS.remove(pos);
	}

	/** The test endpoint's device type. */
	public static final DeviceType TEST_ENDPOINT_TYPE = DeviceType.builder(NamespacedId.of("nextech-gametest", "test_endpoint"))
			.capability(NexTechCapabilities.NETWORK_DEVICE)
			.capability(NexTechCapabilities.MESSAGE_RECEIVER)
			.capability(NexTechCapabilities.NETWORK_SENDER)
			.build();

	private static final ResourceLocation ENDPOINT_ID = ResourceLocation.fromNamespaceAndPath("nextech-gametest", "test_endpoint");
	private static final ResourceKey<Block> ENDPOINT_BLOCK_KEY = ResourceKey.create(Registries.BLOCK, ENDPOINT_ID);

	/** The test endpoint block. */
	public static TestEndpointBlock TEST_ENDPOINT;
	/** Its block entity type. */
	public static BlockEntityType<TestEndpointBlockEntity> TEST_ENDPOINT_BLOCK_ENTITY;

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
		TEST_ENDPOINT = Registry.register(BuiltInRegistries.BLOCK, ENDPOINT_BLOCK_KEY,
				new TestEndpointBlock(BlockBehaviour.Properties.of().setId(ENDPOINT_BLOCK_KEY)));
		TEST_ENDPOINT_BLOCK_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, ENDPOINT_ID,
				FabricBlockEntityTypeBuilder.create(TestEndpointBlockEntity::new, TEST_ENDPOINT).build());
		CableCompatCommands.register(); // only with -Dnextech.compat=true (scripts/cable-compat-test.sh)
		OwnershipCrashCommands.register(); // only with -Dnextech.ownershipcrash=true (scripts/ownership-crash-test.sh)
		ClaimCrashCommands.register(); // only with -Dnextech.claimcrash=true (scripts/claims-crash-test.sh)
		BankWorldCommands.register(); // only with -Dnextech.claimcrash=true (scripts/bank-world-test.sh)
		LargeBaseCommands.register(); // the same flag (scripts/large-base-test.sh)
		FactoryLoadCommands.register(); // its own flag (scripts/factory-load-test.sh)
		BankMultiplayerCommands.register(); // operators only; scripts/bank-multiplayer-test.sh
	}

	@Override
	public void register(NexTechRegistrar registrar) {
		registrar.deviceType(TEST_ROUTER_TYPE);
		registrar.deviceType(TEST_ENDPOINT_TYPE);
	}

	/** The test endpoint block. */
	public static final class TestEndpointBlock extends DeviceHostBlock {
		static final MapCodec<TestEndpointBlock> CODEC = simpleCodec(TestEndpointBlock::new);

		TestEndpointBlock(Properties properties) {
			super(properties);
		}

		@Override
		protected MapCodec<? extends TestEndpointBlock> codec() {
			return CODEC;
		}

		@Override
		public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
			return new TestEndpointBlockEntity(pos, state);
		}
	}

	/** The test endpoint's host: a new receiver and sender each binding (one object per host). */
	public static final class TestEndpointBlockEntity extends DeviceHostBlockEntity {
		TestEndpointBlockEntity(BlockPos pos, BlockState state) {
			super(TEST_ENDPOINT_BLOCK_ENTITY, pos, state);
		}

		@Override
		public DeviceType deviceType() {
			return TEST_ENDPOINT_TYPE;
		}

		/**
		 * Overrides the public, overridable {@code capabilities()} to return a different container on every
		 * call (M5.2 plan rev 6 §5, binding-token test 2): installation, identity checks and endpoints use the
		 * host's binding token, so every endpoint GameTest also proves they never depend on this method.
		 */
		@Override
		public CapabilityContainer capabilities() {
			CapabilityContainer real = super.capabilities();
			return new CapabilityContainer() {
				@Override
				public <T> Optional<T> get(CapabilityKey<T> key) {
					return real.get(key);
				}

				@Override
				public Set<CapabilityKey<?>> keys() {
					return real.keys();
				}
			};
		}

		@Override
		protected void buildCapabilities(CapabilityContainer.Builder builder) {
			BlockPos pos = getBlockPos().immutable();
			builder.add(NexTechCapabilities.NETWORK_DEVICE, new NetworkDevice() {
				@Override
				public NetworkRole role() {
					return NetworkRole.ENDPOINT;
				}

				@Override
				public List<InterfaceSpec> interfaces() {
					return DEFAULT_INTERFACES;
				}
			});
			boolean invalid = INVALID_HANDLERS.contains(pos);
			builder.add(NexTechCapabilities.MESSAGE_RECEIVER, new MessageReceiver() {
				@Override
				public Map<NamespacedId, MessageHandler> handlers() {
					Map<NamespacedId, MessageHandler> map = new TreeMap<>();
					map.put(PROBE, message -> received(pos).add(message));
					if (SERVICE_IMPOSTORS.contains(pos)) {
						// M11.2: it receives service requests as if it were a server; the test answers by hand
						map.put(dev.nextech.mod.content.network.ServerBlockEntity.SERVICE, message -> received(pos).add(message));
					}
					if (SERVICE_CLIENTS.contains(pos)) {
						// M11: it can ask a server (it is no laptop, so it is refused) and records the replies
						map.put(dev.nextech.mod.content.network.ServerBlockEntity.SERVICE_REPLY, message -> received(pos).add(message));
					}
					if (invalid) {
						for (int i = 0; i < NetworkLimits.MAX_HANDLERS_PER_DEVICE; i++) {
							map.put(NamespacedId.of("nextech-gametest", "extra" + i), message -> {
							});
						}
					}
					return map;
				}
			});
			String group = SHARED_GROUP.get(pos);
			NetworkSender own = endpoint -> endpoints(pos).add(endpoint);
			builder.add(NexTechCapabilities.NETWORK_SENDER, group == null ? own : SHARED_SENDERS.computeIfAbsent(group, g -> endpoint -> {
			}));
		}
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
		protected void buildCapabilities(CapabilityContainer.Builder builder) {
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
