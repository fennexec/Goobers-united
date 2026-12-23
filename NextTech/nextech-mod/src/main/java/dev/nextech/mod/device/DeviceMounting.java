package dev.nextech.mod.device;

import dev.nextech.core.device.DeviceOrientation;
import dev.nextech.core.device.DeviceOrientation.Mount;
import dev.nextech.core.network.cable.CableFace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Floor, wall and ceiling mounting for NexTech devices (H3, docs/NETWORK_SYSTEM.md §17.14). One
 * instance per block kind declares the mounts it supports (its {@code face} property holds only
 * those) and its shapes; the block delegates placement, rotation, mirroring and shapes to it.
 *
 * <p>State: {@code face} (vanilla's attach face: floor, wall, ceiling; a subset per device) and
 * {@code facing} (horizontal: where the front points). Blocks saved before mounting existed have
 * neither and load with the defaults, floor and north, which is the identity orientation: ports and
 * every other face rule work as before.
 *
 * <p>Placement follows the clicked face only, never falling back to another mount: the top of a
 * block gives floor, the bottom ceiling, a side wall (facing away from it). Floor and ceiling need
 * centre support from the block below or above (as a lantern does); wall needs the clicked face to
 * be fully sturdy. Otherwise placement is refused and the item kept. Once placed, a device never
 * checks its support again. Commands, structures and other deliberate state setting may use any
 * mount the device's property allows.
 */
public final class DeviceMounting {
	/** Where the front points. */
	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	/** Floor, wall and ceiling. */
	public static final EnumProperty<AttachFace> ALL_MOUNTS = BlockStateProperties.ATTACH_FACE;
	/** Floor and wall only. */
	public static final EnumProperty<AttachFace> FLOOR_OR_WALL = EnumProperty.create("face", AttachFace.class, AttachFace.FLOOR, AttachFace.WALL);

	private final EnumProperty<AttachFace> mount;
	private final Map<AttachFace, Map<Direction, VoxelShape>> shapes = new EnumMap<>(AttachFace.class);

	/**
	 * @param mount the device's mount property ({@link #ALL_MOUNTS} or {@link #FLOOR_OR_WALL})
	 * @param floor the floor shape, in model pixels, facing north: {x1, y1, z1, x2, y2, z2} boxes
	 * @param wall  the wall shape, facing north (back against the block to the south)
	 */
	public DeviceMounting(EnumProperty<AttachFace> mount, double[][] floor, double[][] wall) {
		this.mount = mount;
		for (AttachFace face : mount.getPossibleValues()) {
			Map<Direction, VoxelShape> byFacing = new EnumMap<>(Direction.class);
			for (Direction facing : FACING.getPossibleValues()) {
				DeviceOrientation o = new DeviceOrientation(toMount(face), toFace(facing));
				byFacing.put(facing, shape(face == AttachFace.WALL ? wall : floor, o));
			}
			shapes.put(face, byFacing);
		}
	}

	/** @return the device's mount property */
	public EnumProperty<AttachFace> property() {
		return mount;
	}

	/** @return whether the device can be mounted this way */
	public boolean supports(AttachFace face) {
		return mount.getPossibleValues().contains(face);
	}

	/** Adds the mount and facing properties. */
	public void addProperties(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(mount, FACING);
	}

	/** @return the state with the default orientation (floor, north) */
	public BlockState defaults(BlockState state) {
		return state.setValue(mount, AttachFace.FLOOR).setValue(FACING, Direction.NORTH);
	}

	/**
	 * The state for a player's (or other placer's) placement, or {@code null} to refuse it (the
	 * item is kept). The placer is told why on the server.
	 *
	 * @param state   the block's default state (with any other properties already set)
	 * @param context the placement
	 * @return the state, or {@code null}
	 */
	public BlockState placement(BlockState state, BlockPlaceContext context) {
		Direction clicked = context.getClickedFace();
		AttachFace face = clicked == Direction.UP ? AttachFace.FLOOR : clicked == Direction.DOWN ? AttachFace.CEILING : AttachFace.WALL;
		String refusal = refusal(face, clicked, context.getLevel(), context.getClickedPos());
		if (refusal != null) {
			if (context.getPlayer() instanceof ServerPlayer player) {
				player.displayClientMessage(Component.literal(refusal), true);
			}
			return null;
		}
		Direction facing = face == AttachFace.WALL ? clicked : context.getHorizontalDirection().getOpposite();
		return state.setValue(mount, face).setValue(FACING, facing);
	}

	/**
	 * Why a mount cannot be used at a position, or {@code null} if it can.
	 *
	 * @param face    the mount
	 * @param clicked the clicked face (for a wall: the direction away from the wall)
	 * @param level   the level
	 * @param pos     where the device would go
	 * @return the reason, or {@code null}
	 */
	public String refusal(AttachFace face, Direction clicked, Level level, BlockPos pos) {
		if (!supports(face)) {
			return "This device cannot be mounted on a " + (face == AttachFace.CEILING ? "ceiling" : face == AttachFace.WALL ? "wall" : "floor");
		}
		boolean held = switch (face) {
			case FLOOR -> Block.canSupportCenter(level, pos.below(), Direction.UP);
			case CEILING -> Block.canSupportCenter(level, pos.above(), Direction.DOWN);
			case WALL -> {
				BlockPos support = pos.relative(clicked.getOpposite());
				yield level.getBlockState(support).isFaceSturdy(level, support, clicked, SupportType.FULL);
			}
		};
		if (held) {
			return null;
		}
		return switch (face) {
			case FLOOR -> "This device needs a solid surface below it";
			case CEILING -> "This device needs a solid surface above it";
			case WALL -> "This device needs a full solid wall face";
		};
	}

	/** Structures and commands turning the block: the front turns with it. */
	public BlockState rotate(BlockState state, Rotation rotation) {
		return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
	}

	/**
	 * Structures mirroring the block. A device is not made mirror-image (its ports would change
	 * handedness): as vanilla does for directional blocks, a mirror becomes the rotation that puts the
	 * front where the mirror puts it, and ports follow the resulting orientation.
	 */
	public BlockState mirror(BlockState state, Mirror mirror) {
		return state.rotate(mirror.getRotation(state.getValue(FACING)));
	}

	/** @return the outline and collision shape for the state */
	public VoxelShape shape(BlockState state) {
		return shapes.get(state.getValue(mount)).get(state.getValue(FACING));
	}

	/**
	 * The orientation of a block state: that of a mounted device, or {@link DeviceOrientation#DEFAULT}
	 * for anything else (other devices keep the world-face rule they always had).
	 *
	 * @param state a block state
	 * @return the orientation
	 */
	public static DeviceOrientation orientation(BlockState state) {
		if (!(state.getBlock() instanceof MountedDevice device)) {
			return DeviceOrientation.DEFAULT;
		}
		DeviceMounting m = device.mounting();
		if (m == null || !state.hasProperty(m.mount) || !state.hasProperty(FACING)) { // null: a NetworkBlock kind without mounting
			return DeviceOrientation.DEFAULT;
		}
		return new DeviceOrientation(toMount(state.getValue(m.mount)), toFace(state.getValue(FACING)));
	}

	/** @return the core mount for a vanilla attach face */
	public static Mount toMount(AttachFace face) {
		return switch (face) {
			case FLOOR -> Mount.FLOOR;
			case WALL -> Mount.WALL;
			case CEILING -> Mount.CEILING;
		};
	}

	/** @return the core face for a direction (same order) */
	public static CableFace toFace(Direction d) {
		return CableFace.values()[d.ordinal()];
	}

	/** @return the direction for a core face */
	public static Direction toDirection(CableFace f) {
		return Direction.values()[f.ordinal()];
	}

	/** Boxes given in the device's frame (pixels), turned into the world by the orientation. */
	static VoxelShape shape(double[][] boxes, DeviceOrientation o) {
		VoxelShape out = Shapes.empty();
		for (double[] b : boxes) {
			double[] p = transform(b[0], b[1], b[2], o);
			double[] q = transform(b[3], b[4], b[5], o);
			out = Shapes.or(out, Block.box(Math.min(p[0], q[0]), Math.min(p[1], q[1]), Math.min(p[2], q[2]),
					Math.max(p[0], q[0]), Math.max(p[1], q[1]), Math.max(p[2], q[2])));
		}
		return out.optimize();
	}

	/** A point of the device's frame (pixels, 0 to 16) in the world's frame. */
	static double[] transform(double x, double y, double z, DeviceOrientation o) {
		double[] v = {x - 8, y - 8, z - 8};
		double[] out = {8, 8, 8};
		List<CableFace> axes = List.of(CableFace.EAST, CableFace.UP, CableFace.SOUTH);
		for (int i = 0; i < 3; i++) {
			CableFace w = o.toWorld(axes.get(i));
			out[0] += v[i] * w.dx();
			out[1] += v[i] * w.dy();
			out[2] += v[i] * w.dz();
		}
		return out;
	}

	/** A block that uses {@link DeviceMounting}. */
	public interface MountedDevice {
		/** @return the block's mounting, or {@code null} if this kind of the block is not mounted (laptop, server) */
		DeviceMounting mounting();
	}
}
