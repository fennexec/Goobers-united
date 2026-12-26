package dev.nextech.mod.content.kit;

import dev.nextech.mod.api.machine.Fastening;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.config.NexTechConfig;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Players who work on a machine: they push a part in, then fasten it by hand. The game itself is played on the client; the server knows who works
 * where, shows it to everybody, and lets a part hold only while its player stands there and has worked at it for a while.
 */
public final class Assembly {
	/** Ticks both hands push a part in; the game begins after them. */
	public static final int PUSH = MachineKitBlockEntity.SLIDE_TICKS;
	/** Ticks it takes when the player lets it be done. */
	public static final int BY_ITSELF = 80;
	/** Nobody is faster than this. */
	private static final int FASTEST = PUSH + 12;
	private static final double REACH = 8;

	/**
	 * What a player is doing.
	 *
	 * @param machine the control block of the machine
	 * @param place   where the hands go
	 * @param kind    how the part is fastened; {@link Fastening#NONE} while something is only pushed in
	 * @param since   the game time it began
	 * @param itself  the game time from which it is done without the game, 0 if it is not
	 */
	public record Work(BlockPos machine, Vec3 place, Fastening kind, long since, long itself) {
		static final StreamCodec<ByteBuf, Work> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Work::machine, Vec3.STREAM_CODEC, Work::place,
				ByteBufCodecs.idMapper(i -> Fastening.values()[Math.floorMod(i, Fastening.values().length)], Fastening::ordinal), Work::kind,
				ByteBufCodecs.VAR_LONG, Work::since, ByteBufCodecs.VAR_LONG, Work::itself, Work::new);
	}

	/** What a client says of the work. */
	public enum Word {
		/** The player stops. */
		STOP,
		/** The game is won. */
		DONE,
		/** Let it be done without the game. */
		ITSELF
	}

	/**
	 * A client says something of its player's work.
	 *
	 * @param machine the machine it is about
	 * @param word    what
	 */
	public record Payload(BlockPos machine, Word word) implements CustomPacketPayload {
		/** Its type. */
		public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("nextech", "assembly"));
		static final StreamCodec<ByteBuf, Payload> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Payload::machine,
				ByteBufCodecs.idMapper(i -> Word.values()[Math.floorMod(i, Word.values().length)], Word::ordinal), Payload::word, Payload::new);

		@Override
		public Type<Payload> type() {
			return TYPE;
		}
	}

	/** On a player: what they do. Not saved. */
	public static final AttachmentType<Work> WORK = AttachmentRegistry.create(ResourceLocation.fromNamespaceAndPath("nextech", "assembly"),
			b -> b.syncWith(Work.CODEC, AttachmentSyncPredicate.all()));

	private Assembly() {
	}

	static void register() {
		PayloadTypeRegistry.playC2S().register(Payload.TYPE, Payload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(Payload.TYPE, (payload, context) -> hear(context.player(), payload));
		ServerTickEvents.END_WORLD_TICK.register(level -> {
			for (ServerPlayer player : level.players()) {
				Work work = player.getAttached(WORK);
				if (work != null) {
					tick(level, player, work);
				}
			}
		});
	}

	/** Whether a player fastens parts by hand: not the players of other mods' machines, and not where the server says so. */
	public static boolean byHand(Player player) {
		return player instanceof ServerPlayer && !(player instanceof FakePlayer) && NexTechConfig.get(NexTechConfig.ASSEMBLY_GAMES);
	}

	/**
	 * A player begins to work.
	 *
	 * @param player  who
	 * @param machine at what
	 * @param place   where the hands go
	 * @param kind    how the part is fastened, {@link Fastening#NONE} for only pushing it in
	 */
	public static void begin(Player player, MachineKitBlockEntity machine, Vec3 place, Fastening kind) {
		if (player instanceof ServerPlayer && !(player instanceof FakePlayer)) {
			player.setAttached(WORK, new Work(machine.getBlockPos(), place, kind, player.level().getGameTime(), 0));
		}
	}

	private static @org.jetbrains.annotations.Nullable MachineKitBlockEntity machine(ServerPlayer player, Work work) {
		boolean near = player.isAlive() && !player.isSpectator() && player.getEyePosition().distanceToSqr(work.place) < REACH * REACH;
		return near && player.level().isLoaded(work.machine) && player.level().getBlockEntity(work.machine) instanceof MachineKitBlockEntity machine && !machine.isRemoved() ? machine : null;
	}

	/** What a client said; it is believed only as far as it can be true. */
	public static void hear(ServerPlayer player, Payload payload) {
		Work work = player.getAttached(WORK);
		if (work == null || work.kind == Fastening.NONE || !work.machine.equals(payload.machine)) {
			return;
		}
		long now = player.level().getGameTime();
		switch (payload.word) {
			case STOP -> {
				player.removeAttached(WORK);
				MachineKitBlockEntity machine = machine(player, work);
				if (machine != null) {
					machine.leftLoose(player);
				}
			}
			case ITSELF -> {
				if (work.itself == 0) {
					player.setAttached(WORK, new Work(work.machine, work.place, work.kind, work.since, now));
				}
			}
			case DONE -> {
				if (work.itself == 0 && now - work.since >= FASTEST) {
					finish(player, work);
				}
			}
		}
	}

	private static void finish(ServerPlayer player, Work work) {
		player.removeAttached(WORK);
		MachineKitBlockEntity machine = machine(player, work);
		if (machine != null) {
			machine.fastened(player);
		}
	}

	private static void tick(ServerLevel level, ServerPlayer player, Work work) {
		long ticks = level.getGameTime() - work.since;
		if (work.kind == Fastening.NONE) {
			if (ticks >= PUSH + 2 || ticks < 0) {
				player.removeAttached(WORK);
			}
			return;
		}
		MachineKitBlockEntity machine = machine(player, work);
		if (machine == null || machine.loose().isEmpty()) {
			player.removeAttached(WORK); // gone, too far away, or somebody else was faster
		} else if (work.itself > 0 && level.getGameTime() - work.itself >= BY_ITSELF) {
			finish(player, work);
		} else if (ticks > PUSH && ticks % 14 == 0) { // the others hear it; the player hears their own hands
			level.playSound(player, work.place.x, work.place.y, work.place.z, SoundEvents.CHAIN_STEP, SoundSource.BLOCKS, 0.35f, 1.5f);
		}
	}
}
