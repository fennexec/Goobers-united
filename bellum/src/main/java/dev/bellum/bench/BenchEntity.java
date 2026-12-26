package dev.bellum.bench;

import dev.bellum.gun.BellumItems;
import dev.bellum.gun.Grip;
import dev.bellum.gun.GunItem;
import dev.bellum.gun.GunState;
import dev.bellum.gun.Made;
import dev.bellum.gun.Magazine;
import dev.bellum.net.BenchC2S;
import dev.bellum.net.BenchS2C;
import dev.malady.api.Health;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The work that lies on a bench. It never ticks: the worker's own computer plays, and only tells how far it is. */
public final class BenchEntity extends BlockEntity {
	private static final double REACH = 5;
	private static final int PROGRESS = 1;

	/** Index of the act that is next, or -1 for an empty bench. */
	private int act = -1;
	private int[] done = new int[Act.values().length];
	private List<ItemStack> materials = new ArrayList<>();
	// Not saved
	private int worker = -1;
	private long since;
	/** Percent of this act. */
	private int progress;
	/** When the client heard of this act, for what moves by itself. */
	private int seenAct = -2;
	private long seenSince;

	public BenchEntity(BlockPos pos, BlockState state) {
		super(Benches.ENTITY, pos, state);
	}

	/** Null if nothing is being made. */
	@Nullable
	public Act act() {
		return Act.of(act);
	}

	public int progress() {
		return progress;
	}

	/** Null if nobody works here. */
	@Nullable
	public Player worker() {
		return worker >= 0 && level.getEntity(worker) instanceof Player player && near(player) ? player : null;
	}

	private boolean near(Player player) {
		return player.isAlive() && player.level() == level && player.distanceToSqr(worldPosition.getCenter()) < REACH * REACH;
	}

	/** Ticks since this act began, on the client. */
	public long ticks() {
		if (seenAct != act) {
			seenSince = seenAct == -2 ? Long.MIN_VALUE / 2 : level.getGameTime();
			seenAct = act;
		}
		return level.getGameTime() - seenSince;
	}

	private void changed() {
		setChanged();
		level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
	}

	// ------------------------------------------------------------------ work, on the server

	void stepUp(ServerPlayer player) {
		Player other = worker();
		if (other != null && other != player) {
			player.displayClientMessage(Component.translatable("bellum.bench.busy", other.getDisplayName()), true);
			return;
		}
		if (Health.collapsed(player)) {
			return;
		}
		worker = player.getId();
		since = level.getGameTime();
		progress = 0;
		changed();
		ServerPlayNetworking.send(player, new BenchS2C(worldPosition));
	}

	/** Something that the worker says. All that is not plausible is ignored. */
	public void hear(ServerPlayer player, BenchC2S said) {
		if (player.getId() != worker || !near(player)) {
			return;
		}
		switch (said.what()) {
			case LEAVE -> {
				worker = -1;
				progress = 0;
				changed();
			}
			case BEGIN -> {
				if (act < 0 && Material.all(player)) {
					materials = new ArrayList<>(Material.take(player));
					done = new int[Act.values().length];
					next(0);
				}
			}
			case PROGRESS -> {
				if (said.act() == act && act >= 0) {
					progress = Mth.clamp(said.value(), 0, 100);
					level.blockEvent(worldPosition, getBlockState().getBlock(), PROGRESS, progress);
				}
			}
			case DONE -> {
				if (said.act() == act && act >= 0 && level.getGameTime() - since >= Act.of(act).fastest() && !Health.collapsed(player)) {
					done[act] = Mth.clamp(said.value(), 0, best(player));
					if (Act.of(act + 1) != null) {
						next(act + 1);
					} else {
						finish(player);
					}
				}
			}
		}
	}

	/** Hurt and shaking hands make nothing precise. */
	private static int best(ServerPlayer player) {
		return (int) (100 / (1 + 0.25f * (Grip.unsteady(player) - 1)));
	}

	private void next(int act) {
		this.act = act;
		since = level.getGameTime();
		progress = 0;
		changed();
	}

	private int made(Act.Part part) {
		int sum = 0;
		int many = 0;
		for (Act each : Act.values()) {
			if (each.part() == part) {
				sum += done[each.ordinal()];
				many++;
			}
		}
		return Math.round((float) sum / many);
	}

	private void finish(ServerPlayer player) {
		ItemStack gun = new ItemStack(BellumItems.CORVUS);
		GunItem.state(gun, new GunState(Optional.empty(), Optional.of(Magazine.empty(BellumItems.CORVUS_ROUNDS)), false, false).withLuck(player.getRandom().nextInt())
				.withMade(new Made(made(Act.Part.BARREL), made(Act.Part.FIT))));
		materials.clear();
		act = -1;
		progress = 0;
		changed();
		if (player.getMainHandItem().isEmpty()) { // right into the hand that made it
			player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, gun);
		} else {
			player.getInventory().placeItemBackInInventory(gun);
		}
	}

	/** Unfinished work falls apart into what it was made of. */
	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		for (ItemStack stack : materials) {
			Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.9, pos.getZ() + 0.5, stack);
		}
		materials.clear();
	}

	// ------------------------------------------------------------------ saved and sent

	@Override
	public boolean triggerEvent(int id, int value) {
		if (id != PROGRESS) {
			return false;
		}
		progress = value;
		return true;
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putInt("act", act);
		output.putIntArray("done", done);
		output.store("materials", ItemStack.CODEC.listOf(), materials);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		act = input.getIntOr("act", -1);
		int[] was = input.getIntArray("done").orElse(new int[0]);
		done = java.util.Arrays.copyOf(was, Act.values().length);
		materials = new ArrayList<>(input.read("materials", ItemStack.CODEC.listOf()).orElse(List.of()));
		worker = input.getIntOr("worker", -1);
		progress = input.getIntOr("progress", 0);
	}

	@Override
	public CompoundTag getUpdateTag(HolderLookup.Provider lookup) {
		CompoundTag tag = new CompoundTag();
		tag.putInt("act", act);
		tag.putInt("worker", worker);
		tag.putInt("progress", progress);
		return tag;
	}

	@Override
	public Packet<ClientGamePacketListener> getUpdatePacket() {
		return ClientboundBlockEntityDataPacket.create(this);
	}
}
