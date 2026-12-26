package dev.nextech.mod.content.kit;

import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.Fastening;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachineSize;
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
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Players who work on a machine: they push a piece in, then fasten it by hand at each of its spots. The work itself is done on the client,
 * on the real machine; the server knows who works at which spot, shows it to everybody, and counts a spot only for a player who stands there
 * and has worked at it for a while.
 */
public final class Assembly {
	/** Ticks both hands push a piece in; the work begins after them. */
	public static final int PUSH = MachineKitBlockEntity.SLIDE_TICKS;
	/** In place of a spot: the player works at a workbench. */
	public static final int AT_BENCH = -2;
	/** Farthest a machine's middle may be from who works on it, on top of the machine's own size. */
	private static final double REACH = 7;

	/**
	 * What a player is doing.
	 *
	 * @param machine the control block of the machine
	 * @param place   where the hands go
	 * @param kind    what they do there; {@link Fastening#NONE} while something is only pushed in
	 * @param since   the game time it began
	 * @param spot    at which spot of the loose piece, -1 for none, {@link #AT_BENCH} at a workbench
	 */
	public record Work(BlockPos machine, Vec3 place, Fastening kind, long since, int spot) {
		static final StreamCodec<ByteBuf, Work> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Work::machine, Vec3.STREAM_CODEC, Work::place,
				ByteBufCodecs.idMapper(i -> Fastening.values()[Math.floorMod(i, Fastening.values().length)], Fastening::ordinal), Work::kind,
				ByteBufCodecs.VAR_LONG, Work::since, ByteBufCodecs.VAR_INT, Work::spot, Work::new);
	}

	/** What a client says of the work. */
	public enum Word {
		/** The player begins at a spot. */
		BEGIN,
		/** The work at the spot is done. */
		DONE,
		/** The player stops. */
		STOP
	}

	/**
	 * A client says something of its player's work.
	 *
	 * @param machine the machine it is about
	 * @param word    what
	 * @param spot    at which spot
	 * @param place   where that is, for others to see the hands there
	 */
	public record Payload(BlockPos machine, Word word, int spot, Vec3 place) implements CustomPacketPayload {
		/** Its type. */
		public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("nextech", "assembly"));
		static final StreamCodec<ByteBuf, Payload> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Payload::machine,
				ByteBufCodecs.idMapper(i -> Word.values()[Math.floorMod(i, Word.values().length)], Word::ordinal), Payload::word,
				ByteBufCodecs.VAR_INT, Payload::spot, Vec3.STREAM_CODEC, Payload::place, Payload::new);

		@Override
		public Type<Payload> type() {
			return TYPE;
		}
	}

	/**
	 * A client has chosen what to build in a box of frames.
	 *
	 * @param frame one of the frames
	 * @param kit   the machine
	 */
	public record Choice(BlockPos frame, ResourceLocation kit) implements CustomPacketPayload {
		/** Its type. */
		public static final Type<Choice> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("nextech", "build_choice"));
		static final StreamCodec<ByteBuf, Choice> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Choice::frame, ResourceLocation.STREAM_CODEC, Choice::kit, Choice::new);

		@Override
		public Type<Choice> type() {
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
		PayloadTypeRegistry.playC2S().register(Choice.TYPE, Choice.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(Payload.TYPE, (payload, context) -> hear(context.player(), payload));
		ServerPlayNetworking.registerGlobalReceiver(Choice.TYPE, (choice, context) -> FrameSite.choose(context.player(), choice));
		ServerTickEvents.END_WORLD_TICK.register(level -> {
			for (ServerPlayer player : level.players()) {
				Work work = player.getAttached(WORK);
				if (work != null) {
					tick(level, player, work);
				}
			}
		});
	}

	/** Whether a player fastens pieces by hand: not the players of other mods' machines, and not where the server says so. */
	public static boolean byHand(Player player) {
		return player instanceof ServerPlayer && !(player instanceof FakePlayer) && NexTechConfig.get(NexTechConfig.ASSEMBLY_GAMES);
	}

	/**
	 * A player pushes something in.
	 *
	 * @param player  who
	 * @param machine at what
	 * @param place   where the hands go
	 */
	public static void push(Player player, MachineKitBlockEntity machine, Vec3 place) {
		if (player instanceof ServerPlayer && !(player instanceof FakePlayer)) {
			player.setAttached(WORK, new Work(machine.getBlockPos(), place, Fastening.NONE, player.level().getGameTime(), -1));
		}
	}

	/** The machine at a place, if a player can work on it. */
	private static @Nullable MachineKitBlockEntity machine(ServerPlayer player, BlockPos at) {
		if (!player.isAlive() || player.isSpectator() || !player.getAbilities().mayBuild || !player.level().isLoaded(at)
				|| player.getEyePosition().distanceToSqr(Vec3.atCenterOf(at)) > 400 || !(player.level().getBlockEntity(at) instanceof MachineKitBlockEntity machine) || machine.isRemoved()) {
			return null;
		}
		MachineSize size = machine.kit().size();
		double reach = REACH + Math.max(size.height(), Math.max(size.width(), size.depth())) / 2.0;
		return player.getEyePosition().distanceToSqr(machine.middle()) <= reach * reach ? machine : null;
	}

	/** What a client said; it is believed only as far as it can be true. */
	public static void hear(ServerPlayer player, Payload payload) {
		Work work = player.getAttached(WORK);
		if (payload.word == Word.STOP) {
			if (work != null && work.spot >= 0) {
				player.removeAttached(WORK);
			}
			return;
		}
		MachineKitBlockEntity machine = machine(player, payload.machine);
		BuildPlan.Step step = machine == null ? null : machine.loose().orElse(null);
		if (step == null || payload.spot < 0 || payload.spot >= step.work() || machine.worked(payload.spot) || !byHand(player)) {
			return;
		}
		long now = player.level().getGameTime();
		if (payload.word == Word.BEGIN) {
			Vec3 middle = machine.middle();
			Vec3 way = payload.place.subtract(middle);
			boolean real = way.lengthSqr() < 64; // not a number is not less either
			player.setAttached(WORK, new Work(payload.machine, real ? payload.place : middle, step.fasten(), now, payload.spot));
		} else if (work != null && work.machine.equals(payload.machine) && work.spot == payload.spot && now - work.since >= step.fasten().least()) {
			player.removeAttached(WORK);
			player.level().playSound(player, work.place.x, work.place.y, work.place.z, sound(step.fasten()), SoundSource.BLOCKS, 0.5f, 1.2f);
			machine.work(player, payload.spot);
		}
	}

	/** @return what is heard of somebody who works in some way */
	public static SoundEvent sound(Fastening kind) {
		return switch (kind) {
			case HAMMER -> SoundEvents.ANVIL_PLACE;
			case WELD -> SoundEvents.FIRE_EXTINGUISH;
			case PIPES, WIRES -> SoundEvents.CRAFTER_CRAFT;
			case BOLTS, NONE -> SoundEvents.CHAIN_STEP;
		};
	}

	private static void tick(ServerLevel level, ServerPlayer player, Work work) {
		long ticks = level.getGameTime() - work.since;
		if (work.spot == AT_BENCH) {
			if (!(level.getBlockEntity(work.machine) instanceof dev.nextech.mod.content.workbench.WorkbenchBlockEntity bench) || !bench.workedBy(player)) {
				player.removeAttached(WORK);
			}
			return;
		}
		if (work.kind == Fastening.NONE) {
			if (ticks >= PUSH + 2 || ticks < 0) {
				player.removeAttached(WORK);
			}
			return;
		}
		MachineKitBlockEntity machine = machine(player, work.machine);
		if (machine == null || machine.loose().isEmpty() || machine.worked(work.spot)) {
			player.removeAttached(WORK); // gone, too far away, or somebody else was faster
		} else if (ticks % 14 == 7 && work.kind != Fastening.PIPES && work.kind != Fastening.WIRES) { // the others hear it; the player hears their own hands
			boolean hammer = work.kind == Fastening.HAMMER;
			level.playSound(player, work.place.x, work.place.y, work.place.z, sound(work.kind), SoundSource.BLOCKS, hammer ? 0.12f : 0.3f, work.kind == Fastening.WELD ? 2 : 1.5f);
		}
	}
}
