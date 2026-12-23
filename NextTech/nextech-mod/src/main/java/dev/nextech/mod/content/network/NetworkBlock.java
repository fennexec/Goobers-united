package dev.nextech.mod.content.network;

import dev.nextech.mod.device.DeviceMounting;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.item.context.BlockPlaceContext;
import com.mojang.serialization.MapCodec;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.device.DeviceHostBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * A router, switch or access point block. Use it to see its network status. The owner or an
 * operator configures an access point with a renamed Name Tag (open network with that name) or a
 * renamed Paper (key), and a terminal or laptop with a renamed Paper (the key it presents).
 */
public class NetworkBlock extends DeviceHostBlock implements DeviceMounting.MountedDevice {
	/**
	 * Router, switch and access point: fully supplied with energy last tick, so working (server
	 * mirror; shown as lit or dark status lights). Terminals and laptops do not have it.
	 */
	public static final net.minecraft.world.level.block.state.properties.BooleanProperty POWERED =
			net.minecraft.world.level.block.state.properties.BooleanProperty.create("powered");

	private static final DeviceMounting ROUTER_MOUNTING = new DeviceMounting(DeviceMounting.ALL_MOUNTS,
			new double[][] {{2, 0, 4, 14, 12, 12}}, new double[][] {{2, 2, 8, 14, 14, 16}});
	private static final DeviceMounting SWITCH_MOUNTING = new DeviceMounting(DeviceMounting.ALL_MOUNTS,
			new double[][] {{2, 0, 5, 14, 12, 11}}, new double[][] {{2, 2, 10, 14, 14, 16}});
	private static final DeviceMounting ACCESS_POINT_MOUNTING = new DeviceMounting(DeviceMounting.ALL_MOUNTS,
			new double[][] {{2, 0, 6, 14, 12, 10}}, new double[][] {{2, 2, 12, 14, 14, 16}});

	private final NetworkKind kind;

	@SuppressWarnings("this-escape") // vanilla's default-state pattern; subclasses add no state of their own here
	public NetworkBlock(NetworkKind kind, Properties properties) {
		super(properties);
		this.kind = kind;
		if (stateDefinition.getProperties().stream().anyMatch(p -> p == POWERED)) { // by identity: the terminal's redstone "powered" is equal by name
			registerDefaultState(stateDefinition.any().setValue(POWERED, false));
		}
		if (stateDefinition.getProperties().contains(DeviceMounting.ALL_MOUNTS)) { // router, switch, access point
			registerDefaultState(ROUTER_MOUNTING.defaults(defaultBlockState()));
		}
	}

	@Override
	protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> builder) {
		builder.add(POWERED, DeviceMounting.ALL_MOUNTS, DeviceMounting.FACING); // terminals, laptops and servers override this
	}

	/** @return what this block is */
	public NetworkKind kind() {
		return kind;
	}

	@Override
	protected MapCodec<? extends NetworkBlock> codec() {
		return switch (kind) {
			case ROUTER -> NetworkContent.ROUTER_CODEC;
			case SWITCH -> NetworkContent.SWITCH_CODEC;
			case ACCESS_POINT -> NetworkContent.ACCESS_POINT_CODEC;
			case TERMINAL, LAPTOP, SERVER -> throw new IllegalStateException(kind + " blocks override codec()");
		};
	}

	@Override
	public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new NetworkBlockEntity(pos, state);
	}

	@Override
	protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand,
			BlockHitResult hit) {
		if (stack.is(NexTechContent.NETWORK_CABLE) || stack.is(NexTechContent.NETWORK_ANALYZER)) {
			return InteractionResult.PASS; // the item acts (lay a cable next to the device, analyze), not the block
		}
		Component name = stack.get(DataComponents.CUSTOM_NAME);
		boolean tag = stack.is(Items.NAME_TAG);
		boolean paper = stack.is(Items.PAPER);
		boolean client = kind == NetworkKind.TERMINAL || kind == NetworkKind.LAPTOP;
		if (name == null || !(tag || paper) || (kind != NetworkKind.ACCESS_POINT && !client) || (client && !paper)) {
			return super.useItemOn(stack, state, level, pos, player, hand, hit);
		}
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (player instanceof ServerPlayer serverPlayer && level.getBlockEntity(pos) instanceof NetworkBlockEntity host) {
			serverPlayer.displayClientMessage(Component.literal(host.configure(serverPlayer, tag, name.getString())), true);
			return InteractionResult.SUCCESS_SERVER;
		}
		return InteractionResult.PASS;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (player instanceof ServerPlayer serverPlayer && level.getBlockEntity(pos) instanceof NetworkBlockEntity host) {
			host.showStatus(serverPlayer);
			return InteractionResult.SUCCESS_SERVER;
		}
		return InteractionResult.PASS;
	}

	/**
	 * The mounting of the router, switch or access point (H3); the terminal has its own, laptops and
	 * servers none ({@code null}: they keep their own placement, rotation and shape).
	 */
	@Override
	public DeviceMounting mounting() {
		return switch (kind) {
			case ROUTER -> ROUTER_MOUNTING;
			case SWITCH -> SWITCH_MOUNTING;
			case ACCESS_POINT -> ACCESS_POINT_MOUNTING;
			case TERMINAL, LAPTOP, SERVER -> null;
		};
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		DeviceMounting m = mounting();
		return m == null ? super.getStateForPlacement(context) : m.placement(defaultBlockState(), context);
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		DeviceMounting m = mounting();
		return m == null ? super.rotate(state, rotation) : m.rotate(state, rotation);
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		DeviceMounting m = mounting();
		return m == null ? super.mirror(state, mirror) : m.mirror(state, mirror);
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		DeviceMounting m = mounting();
		return m == null ? super.getShape(state, level, pos, context) : m.shape(state);
	}
}
