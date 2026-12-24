package dev.malady.body;

import dev.malady.Malady;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;

import java.util.function.UnaryOperator;

/** Every player's {@link Body}: saved with the player, replaced by a healthy one on death, and known to all clients that see the player. */
public final class Bodies {
	/** Half a heart in this many ticks. Stands in for real recovery until needs and injuries exist (milestones 2 and 3). */
	public static final int INTERIM_HEAL_TICKS = 600;

	// Known to everyone near, so that players can examine and treat each other
	private static final AttachmentType<Body> BODY = AttachmentRegistry.create(Malady.id("body"), builder -> builder
			.persistent(Body.CODEC)
			.initializer(() -> Body.HEALTHY)
			.syncWith(Body.STREAM_CODEC, AttachmentSyncPredicate.all()));

	private Bodies() {
	}

	/** Loads this class in time, which registers the attachment. */
	public static void register() {
	}

	/** A player's body, on the server or a client. */
	public static Body get(Player player) {
		return player.getAttachedOrElse(BODY, Body.HEALTHY);
	}

	/** Changes a player's body. Each change is sent to clients, so make several in one call. */
	public static void update(ServerPlayer player, UnaryOperator<Body> change) {
		Body before = get(player);
		Body after = change.apply(before);
		if (!after.equals(before)) {
			player.setAttached(BODY, after);
		}
	}

	/** Called every tick for every player. */
	public static void tick(ServerPlayer player) {
		if (player.tickCount % INTERIM_HEAL_TICKS == 0 && player.isAlive() && player.isHurt()
				&& player.level().getDifficulty() != Difficulty.PEACEFUL // heals by itself
				&& player.level().getGameRules().getBoolean(GameRules.RULE_NATURAL_REGENERATION)) {
			player.heal(1);
		}
	}
}
