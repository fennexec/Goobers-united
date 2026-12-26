package dev.malady.body;

import dev.malady.Malady;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.util.function.UnaryOperator;

/** Every player's {@link Body}: saved with the player, replaced by a healthy one on death, known to its own client at once and to all others that see the player once a second. */
public final class Bodies {
	private static final AttachmentType<Body> BODY = AttachmentRegistry.create(Malady.id("body"), builder -> builder
			.persistent(Body.CODEC)
			.initializer(() -> Body.HEALTHY)
			.syncWith(Body.STREAM_CODEC, AttachmentSyncPredicate.targetOnly()));
	/** What everyone else near knows, so that players can examine and treat each other. Changed less often: twenty players in one place would each get the small changes of all others. */
	private static final AttachmentType<Body> SEEN = AttachmentRegistry.create(Malady.id("body_seen"), builder -> builder
			.syncWith(Body.STREAM_CODEC, AttachmentSyncPredicate.allButTarget()));

	private Bodies() {
	}

	/** Loads this class in time, which registers the attachment. */
	public static void register() {
	}

	/** A player's body, on the server or a client. */
	public static Body get(Player player) {
		return player.getAttachedOrElse(player.level().isClientSide() && !player.isLocalPlayer() ? SEEN : BODY, Body.HEALTHY);
	}

	/** Called every tick for every player, after all that changes a body: tells the others, if there is something to see. */
	public static void tick(ServerPlayer player) {
		if (player.tickCount % 20 == 0) {
			Body now = get(player);
			if (!now.looksLike(player.getAttachedOrElse(SEEN, Body.HEALTHY))) {
				player.setAttached(SEEN, now);
			}
		}
	}

	/** Changes a player's body. Each change is sent to clients, so make several in one call. */
	public static void update(ServerPlayer player, UnaryOperator<Body> change) {
		Body before = get(player);
		Body after = change.apply(before);
		if (!after.equals(before)) {
			player.setAttached(BODY, after);
		}
	}
}
