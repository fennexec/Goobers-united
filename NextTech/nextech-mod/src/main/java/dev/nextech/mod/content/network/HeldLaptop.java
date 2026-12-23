package dev.nextech.mod.content.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.sync.LaptopActionPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/**
 * A carried laptop while a player uses it in the hand (docs/COMPUTER_SYSTEM.md §2.14): the same laptop as a
 * placed one, but in no chunk. It stands wherever its player does, so wireless range, "nearby" lists and
 * sounds follow them, and has neither cables nor power. Created and ended by {@link HeldLaptops} only.
 */
final class HeldLaptop extends LaptopBlockEntity {
	private final ServerPlayer player;
	private final DeviceId id;
	private final UUID ticket;

	HeldLaptop(ServerPlayer player, DeviceId id, UUID ticket) {
		super(player.blockPosition(), NetworkContent.LAPTOP.defaultBlockState());
		this.player = player;
		this.id = id;
		this.ticket = ticket;
	}

	ServerPlayer player() {
		return player;
	}

	DeviceId id() {
		return id;
	}

	UUID ticket() {
		return ticket;
	}

	@Override
	public BlockPos getBlockPos() {
		return player == null ? super.getBlockPos() : player.blockPosition(); // null while the base class is built
	}

	@Override
	public BlockPos address() {
		return LaptopActionPayload.HELD;
	}

	@Override
	protected boolean inWorld() {
		return false;
	}

	@Override
	public void setChanged() {
		// no chunk to save: its state is in the device state file
	}

	@Override
	protected void syncToClients() {
		// no block to update
	}
}
