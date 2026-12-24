package dev.malady.hearth;

import com.mojang.serialization.MapCodec;
import net.fabricmc.fabric.api.blockview.v2.RenderDataBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

import java.util.BitSet;
import java.util.List;

/** A log that an axe has made holes in. It stands in the place of the log it was. */
public final class NotchedLog extends BaseEntityBlock {
	private static final MapCodec<NotchedLog> CODEC = simpleCodec(NotchedLog::new);

	NotchedLog(Properties properties) {
		super(properties);
	}

	/**
	 * What the model has to know.
	 *
	 * @param holes one bit for each of the 16 x 16 x 16 pixels, see {@link #cell}
	 */
	public record Look(BlockState log, BitSet holes) {
	}

	public static int cell(int x, int y, int z) {
		return y << 8 | z << 4 | x;
	}

	public static final class Entity extends BlockEntity implements RenderDataBlockEntity {
		private BlockState log = Blocks.OAK_LOG.defaultBlockState();
		private BitSet holes = new BitSet(4096);
		private int hits;

		public Entity(BlockPos pos, BlockState state) {
			super(Hearths.NOTCHED_LOG_ENTITY, pos, state);
		}

		public BlockState log() {
			return log;
		}

		public int hits() {
			return hits;
		}

		void set(BlockState log) {
			this.log = log;
			setChanged();
		}

		/** A hit from a side: chips a wedge out of the wood that is left there. Again at the same place, it goes deeper. */
		void chop(Direction side, Vec3 hit) {
			int[] at = {Mth.clamp((int) (hit.x * 16), 0, 15), Mth.clamp((int) (hit.y * 16), 0, 15), Mth.clamp((int) (hit.z * 16), 0, 15)};
			int axis = side.getAxis().ordinal();
			boolean fromHigh = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
			int depth = 0;
			while (depth < 12 && holes.get(at(at, axis, fromHigh, depth, 0, 0))) {
				depth++;
			}
			for (int d = 0; d < depth + 4; d++) {
				int wide = Math.max(0, 4 - Math.max(0, d - depth + 1));
				int high = Math.max(0, 2 - Math.max(0, d - depth) + (d < depth ? 1 : 0));
				for (int u = -wide; u <= wide; u++) {
					for (int v = -high; v <= high; v++) {
						if (Math.abs(u) < wide || Math.abs(v) < high || high == 0) { // round corners
							int cell = at(at, axis, fromHigh, d, u, v);
							if (cell >= 0) {
								holes.set(cell);
							}
						}
					}
				}
			}
			hit();
		}

		/** A cross into the top, where it will come apart. */
		void crack() {
			for (int i = 0; i < 16; i++) {
				int deep = 4 + (i * 7 % 3) + (i > 4 && i < 11 ? 3 : 0);
				for (int y = 16 - deep; y < 16; y++) {
					for (int k = 7; k < (y > 12 ? 9 : 8); k++) {
						holes.set(cell(i, y, k));
						holes.set(cell(k, y, i));
					}
				}
			}
			hit();
		}

		private void hit() {
			hits++;
			setChanged();
			level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), UPDATE_ALL);
		}

		/** The cell so deep below the hit, or -1 outside of the block; u is along the side and v upwards, or both along the top. */
		private static int at(int[] hit, int axis, boolean fromHigh, int depth, int u, int v) {
			int[] cell = hit.clone();
			cell[axis] = fromHigh ? 15 - depth : depth;
			cell[axis == 0 ? 2 : 0] += u;
			cell[axis == 1 ? 2 : 1] += v;
			for (int each : cell) {
				if (each < 0 || each > 15) {
					return -1;
				}
			}
			return cell(cell[0], cell[1], cell[2]);
		}

		@Override
		public Object getRenderData() {
			return new Look(log, (BitSet) holes.clone());
		}

		@Override
		protected void saveAdditional(ValueOutput output) {
			super.saveAdditional(output);
			output.store("log", BlockState.CODEC, log);
			output.putInt("hits", hits);
			output.store("holes", com.mojang.serialization.Codec.LONG_STREAM, java.util.Arrays.stream(holes.toLongArray()));
		}

		@Override
		protected void loadAdditional(ValueInput input) {
			super.loadAdditional(input);
			log = input.read("log", BlockState.CODEC).orElse(Blocks.OAK_LOG.defaultBlockState());
			hits = input.getIntOr("hits", 0);
			holes = input.read("holes", com.mojang.serialization.Codec.LONG_STREAM).map(cells -> BitSet.valueOf(cells.limit(64).toArray())).orElseGet(BitSet::new);
			Hearths.redraw(this);
		}

		@Override
		public Packet<ClientGamePacketListener> getUpdatePacket() {
			return ClientboundBlockEntityDataPacket.create(this);
		}

		@Override
		public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
			return saveCustomOnly(registries);
		}
	}

	private static BlockState log(BlockGetter level, BlockPos pos) {
		return level.getBlockEntity(pos) instanceof Entity notched ? notched.log : Blocks.OAK_LOG.defaultBlockState();
	}

	@Override
	protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
		return log(level, pos).getDestroyProgress(player, level, pos);
	}

	@Override
	protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
		return builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof Entity notched ? notched.log.getDrops(builder) : List.of();
	}

	@Override
	protected ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state, boolean data) {
		return new ItemStack(log(level, pos).getBlock());
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new Entity(pos, state);
	}

	@Override
	protected MapCodec<NotchedLog> codec() {
		return CODEC;
	}
}
