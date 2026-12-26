package dev.malady.hearth;

import dev.malady.Malady;
import dev.malady.injury.Trauma;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.IntConsumer;

/** Work with the hands at a block: chopping, laying wood, drilling fire, masonry. It takes a moment, and everyone near sees it. */
public final class Work {
	public enum Kind {
		CHOP(18, 9, false), SPLIT(22, 12, false), LAY(16, 9, true), TAKE(16, 8, true), DRILL(100, 99, true), MASON(44, 43, true), FIT(18, 11, true), STRIKE(22, 17, true),
		/** At a mortar, see {@link dev.malady.herbs.Mortar}: a herb into it, its pestle, and the paste out of it. */
		PUT(14, 8, true), GRIND(86, 80, true), SCOOP(20, 11, true),
		/** A dead animal, see {@link dev.malady.hunting.Hunting}. */
		DRESS(70, 64, true),
		/** First aid for a pet, see {@link dev.malady.hunting.Pets}: in a hurry, and by hand, which ends when it is done. */
		TEND(70, 64, true), CARE(1800, 1799, true);

		/** How long it takes, and when it has its effect, in ticks. */
		public final int ticks;
		public final int effect;
		public final boolean kneels;

		Kind(int ticks, int effect, boolean kneels) {
			this.ticks = ticks;
			this.effect = effect;
			this.kneels = kneels;
		}
	}

	/** What a player is doing since when, in game time. */
	public record Doing(Kind kind, long since, BlockPos at) {
		static final StreamCodec<RegistryFriendlyByteBuf, Doing> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT.map(i -> Kind.values()[Math.floorMod(i, Kind.values().length)], Kind::ordinal),
				Doing::kind, ByteBufCodecs.VAR_LONG, Doing::since, BlockPos.STREAM_CODEC, Doing::at, Doing::new);
	}

	private record Session(Item tool, Vec3 from, Runnable effect, @Nullable IntConsumer meanwhile) {
	}

	private static final AttachmentType<Doing> DOING = AttachmentRegistry.create(Malady.id("work"), builder -> builder.syncWith(Doing.CODEC, AttachmentSyncPredicate.all()));
	private static final AttachmentType<Session> SESSION = AttachmentRegistry.create(Malady.id("work_session"));

	private Work() {
	}

	static void register() {
		// loads the class, and with it the attachments
	}

	/** On both sides; null if a player does nothing of this. */
	@Nullable
	public static Doing of(Player player) {
		return player.getAttached(DOING);
	}

	public static boolean start(ServerPlayer player, Kind kind, BlockPos at, Runnable effect) {
		return start(player, kind, at, effect, null);
	}

	/**
	 * Begins, unless the hands are busy.
	 *
	 * @param effect    once, when it is done; has to look again whether it still can be
	 * @param meanwhile every tick before that, with the ticks so far
	 */
	public static boolean start(ServerPlayer player, Kind kind, BlockPos at, Runnable effect, @Nullable IntConsumer meanwhile) {
		if (of(player) != null || !able(player)) {
			return false;
		}
		player.setAttached(SESSION, new Session(player.getMainHandItem().getItem(), player.position(), effect, meanwhile));
		player.setAttached(DOING, new Doing(kind, player.level().getGameTime(), at.immutable()));
		var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		if (speed != null && kind.kneels) {
			speed.addOrUpdateTransientModifier(new AttributeModifier(Malady.id("work"), -0.9, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
		}
		return true;
	}

	private static boolean able(ServerPlayer player) {
		return player.isAlive() && !Trauma.collapsed(player) && !player.isSpectator() && !player.isSleeping() && !player.isPassenger();
	}

	public static void stop(ServerPlayer player) {
		player.removeAttached(SESSION);
		player.removeAttached(DOING);
		var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		if (speed != null) {
			speed.removeModifier(Malady.id("work"));
		}
	}

	/** Called every tick for every player. */
	public static void tick(ServerPlayer player) {
		Doing doing = of(player);
		Session session = player.getAttached(SESSION);
		if (doing == null || session == null) {
			return;
		}
		int time = (int) (player.level().getGameTime() - doing.since);
		boolean away = doing.kind.kneels && !player.position().closerThan(session.from, 0.9) || !player.getEyePosition().closerThan(Vec3.atCenterOf(doing.at), 7);
		if (!able(player) || away || time < doing.kind.effect && !player.getMainHandItem().is(session.tool) || time >= doing.kind.ticks) {
			stop(player);
		} else if (time == doing.kind.effect) {
			session.effect.run();
		} else if (time < doing.kind.effect && session.meanwhile != null) {
			session.meanwhile.accept(time);
		}
	}
}
